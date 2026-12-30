package com.hermeswebui.android.assistant

import com.google.common.truth.Truth.assertThat
import com.hermeswebui.android.R
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class Batch8ContractsAndControlsTest {

    @Test
    fun `A6 HermesAdminProtocol cronJobs parses both next_run_at, last_run_at, and scheduleExpr`() {
        val jobs = HermesAdminProtocol.cronJobs(
            JSONArray(
                """[
                    {
                      "id": "job-1",
                      "name": "Morning digest",
                      "schedule": {"kind": "cron", "expr": "0 9 * * *"},
                      "schedule_display": "every day 09:00",
                      "next_run_at": "2026-12-04T09:00:00+09:00",
                      "last_run_at": "2026-12-03T09:00:00+09:00",
                      "last_status": "ok",
                      "enabled": true
                    }
                ]""",
            ),
        )
        assertThat(jobs).hasSize(1)
        val job = jobs!!.single()
        assertThat(job.nextRun).isEqualTo("2026-12-04T09:00:00+09:00")
        assertThat(job.lastRun).isEqualTo("2026-12-03T09:00:00+09:00")
        assertThat(job.lastStatus).isEqualTo("ok")
        assertThat(job.schedule).isEqualTo("every day 09:00")
        assertThat(job.scheduleExpr).isEqualTo("0 9 * * *")
    }

    @Test
    fun `A6 HermesAdminProtocol cronRuns, paths, trigger, and schedule update body match HTTP contract`() {
        assertThat(HermesAdminProtocol.cronActionPath("job 1", "trigger", "nova"))
            .isEqualTo("/api/cron/jobs/job%201/trigger?profile=nova")
        assertThat(HermesAdminProtocol.cronActionPath("job-1", "trigger", null))
            .isEqualTo("/api/cron/jobs/job-1/trigger")
        assertThat(HermesAdminProtocol.cronRunsPath("job 1", "nova", 20))
            .isEqualTo("/api/cron/jobs/job%201/runs?limit=20&profile=nova")
        assertThat(HermesAdminProtocol.cronJobPath("job 1", "nova"))
            .isEqualTo("/api/cron/jobs/job%201?profile=nova")
        assertThat(HermesAdminProtocol.cronJobPath("job-1", null))
            .isEqualTo("/api/cron/jobs/job-1")

        val body = HermesAdminProtocol.cronScheduleUpdateBody("  every 30m  ")
        assertThat(body.getJSONObject("updates").getString("schedule")).isEqualTo("every 30m")

        val runs = HermesAdminProtocol.cronRuns(
            JSONObject(
                """
                {
                  "runs": [
                    {
                      "id": "run-1",
                      "title": "Morning digest",
                      "preview": "Sent summary",
                      "started_at": 1733000000.0,
                      "is_active": true
                    },
                    {
                      "id": "run-2",
                      "title": "FAILED · timeout",
                      "preview": null,
                      "started_at": 1732990000.0,
                      "is_active": false
                    },
                    {
                      "id": "run-3",
                      "title": "CANCELLED · Stop",
                      "started_at": 1732980000.0,
                      "is_active": false
                    }
                  ],
                  "limit": 20
                }
                """.trimIndent(),
            ),
        )
        assertThat(runs).hasSize(3)
        assertThat(runs!![0].active).isTrue()
        assertThat(runs[0].preview).isEqualTo("Sent summary")
        assertThat(cronRunStatusRes(runs[0])).isEqualTo(R.string.menu_cron_run_status_running)
        assertThat(cronRunStatusRes(runs[1])).isEqualTo(R.string.menu_cron_run_status_failed)
        assertThat(cronRunStatusRes(runs[2])).isEqualTo(R.string.menu_cron_run_status_cancelled)
        assertThat(formatEpochRunTime(runs[0].startedAt)).isNotNull()
        assertThat(formatEpochRunTime(null)).isNull()
    }

    @Test
    fun `A7 and F2-1 RoomProtocol parseState extracts members, working flag, approvals, and retries`() {
        val payload = JSONObject(
            """
            {
              "change_events": true,
              "room": {
                "room_id": "room-1",
                "members": [
                  {"member_id": "m1", "profile": "nova", "display_name": "Nova"},
                  {"member_id": "m2", "profile": "atlas", "handle": "Atlas"}
                ]
              },
              "driver_status": {
                "working": true,
                "blocked": true,
                "pending_actions": [
                  {
                    "kind": "approval",
                    "member_id": "m1",
                    "task_id": "t-1",
                    "execution_generation": 3,
                    "request_id": "req-9",
                    "command": "rm -rf /tmp/demo",
                    "choices": ["once", "deny"]
                  },
                  {
                    "kind": "retry",
                    "member_id": "m2",
                    "task_id": "t-2",
                    "execution_generation": 1,
                    "summary": "Timeout while waiting"
                  }
                ]
              }
            }
            """.trimIndent(),
        )

        val state = RoomProtocol.parseState(payload)
        assertThat(state.changeEvents).isTrue()
        assertThat(state.working).isTrue()
        assertThat(state.blocked).isTrue()
        assertThat(state.members).containsExactly(
            RoomMember("m1", "nova", "Nova"),
            RoomMember("m2", "atlas", "Atlas", handle = "Atlas"),
        ).inOrder()
        assertThat(state.approvals).containsExactly(
            RoomApprovalAction("m1", "t-1", 3, "req-9", "rm -rf /tmp/demo", null, null, listOf("once", "deny")),
        )
        assertThat(state.retries).containsExactly(
            RoomRetryAction("m2", "t-2", 1, "Timeout while waiting"),
        )
    }

    @Test
    fun `F2-1 RoomProtocol encodes groups stop, continue, retry, and approve RPCs`() {
        val stopJson = JSONObject(RoomProtocol.stop(1, "r1", "cancel-1"))
        assertThat(stopJson.getString("method")).isEqualTo("groups.stop")
        assertThat(stopJson.getJSONObject("params").getString("room_id")).isEqualTo("r1")
        assertThat(stopJson.getJSONObject("params").getString("cancel_id")).isEqualTo("cancel-1")

        val contJson = JSONObject(RoomProtocol.continueDiscussion(2, "r1", "disc-7"))
        assertThat(contJson.getString("method")).isEqualTo("groups.continue")
        assertThat(contJson.getJSONObject("params").getString("discussion_event_id")).isEqualTo("disc-7")

        val retryJson = JSONObject(RoomProtocol.retryTask(3, "r1", "t-2", "m2", 4))
        assertThat(retryJson.getString("method")).isEqualTo("groups.retry")
        assertThat(retryJson.getJSONObject("params").getString("task_id")).isEqualTo("t-2")
        assertThat(retryJson.getJSONObject("params").getString("member_id")).isEqualTo("m2")
        assertThat(retryJson.getJSONObject("params").getInt("execution_generation")).isEqualTo(4)

        val approveJson = JSONObject(RoomProtocol.approveTask(4, "r1", "m1", "t-1", 3, "once", "req-9"))
        assertThat(approveJson.getString("method")).isEqualTo("groups.approve")
        val ap = approveJson.getJSONObject("params")
        assertThat(ap.getString("room_id")).isEqualTo("r1")
        assertThat(ap.getString("member_id")).isEqualTo("m1")
        assertThat(ap.getString("task_id")).isEqualTo("t-1")
        assertThat(ap.getInt("execution_generation")).isEqualTo(3)
        assertThat(ap.getString("choice")).isEqualTo("once")
        assertThat(ap.getString("request_id")).isEqualTo("req-9")
    }

    @Test
    fun `F2-1 RoomProtocol logPage tracks paused discussion event id and clears on new message`() {
        val pausedPage = RoomProtocol.logPage(
            JSONObject(
                """
                {
                  "cursor": 2,
                  "has_more": false,
                  "events": [
                    {"seq": 1, "kind": "message.user", "event_id": "e1", "payload": {"text": "hi"}},
                    {"seq": 2, "kind": "room.activity", "event_id": "a1", "payload": {"status": "paused", "discussion_event_id": "disc-1"}}
                  ]
                }
                """.trimIndent(),
            ),
            emptyList(),
        )
        assertThat(pausedPage?.pausedDiscussionEventId).isEqualTo("disc-1")

        val resumedPage = RoomProtocol.logPage(
            JSONObject(
                """
                {
                  "cursor": 3,
                  "has_more": false,
                  "events": [
                    {"seq": 3, "kind": "message.member", "event_id": "e3", "actor": {"kind": "member", "id": "m1"}, "payload": {"text": "continuing"}}
                  ]
                }
                """.trimIndent(),
            ),
            listOf(RoomMember("m1", "nova", "Nova")),
        )
        assertThat(resumedPage?.pausedDiscussionEventId).isNull()
    }
}
