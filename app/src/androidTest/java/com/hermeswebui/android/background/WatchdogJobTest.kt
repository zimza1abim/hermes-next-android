package com.hermeswebui.android.background

import android.app.job.JobScheduler
import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test

/** The job that looks every quarter of an hour whether alerts still run is there only for who wants them. */
class WatchdogJobTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun jobs() = context.getSystemService(JobScheduler::class.java).allPendingJobs.count { it.service.className == HermesWatchdogJob::class.java.name }

    @After
    fun asTheAppWantsIt() = HermesWatchdogJob.sync(context)

    @Test
    fun itComesOnceAndGoesWithTheAlerts() {
        HermesWatchdogJob.sync(context, wanted = true)
        HermesWatchdogJob.sync(context, wanted = true)
        assertThat(jobs()).isEqualTo(1)
        HermesWatchdogJob.sync(context, wanted = false)
        assertThat(jobs()).isEqualTo(0)
    }
}
