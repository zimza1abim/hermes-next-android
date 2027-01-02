# Roadmap

What was done, newest work last. Add a row when behavior changes.

## Wishlist

Nothing open.

## Done

| ID | Date | Area | Change |
| --- | --- | --- | --- |
| UX-004 | 2026-12-30 | Native chats | Redesigned every native screen: a monochrome interface where the bots carry the color, the chat list as a drawer beside a sliding conversation card, glass controls over the conversation, joined message bubbles, day stamps, drawn faces for bots without a picture, and matching Settings, welcome guide, quick panel and call screens in light and dark. The original pink stays available as the **Rose** theme (menu > Theme color, or Settings > Appearance). |
| VOICE-002 | 2026-12-30 | Voice | Fixed native calls: a second call no longer stays "speaking" without captions; a Hermes answer during a reconnect no longer kills the call; failures stay on screen with their reason and a retry; a wrong key, model or quota is named; opening voice settings no longer drops the call's audio route; wired and USB headsets are used and followed mid-call; approvals reach a folded call; the timer survives leaving the screen. Unit and instrumentation tests cover the pure parts; a live call on a device is still unverified. |
| ROOM-002 | 2026-12-30 | Group chats | Groups of every profile are listed (`groups.list_all`, else profile by profile) in a section of their own, can be pinned, and show when they have something new. Bots appear with their own picture and name; `@name` opens a picker and is sent as the handle the server reads. The room shows who is answering, an approval shows the command it is for, and a discussion that hit its round limit can be continued. |
| UX-005 | 2026-12-30 | Native chats | The bots across the top stand closer and are rearranged with a long press and drag; the open conversation's edge is at the left of the list. |
| CHAT-001 | 2026-12-30 | Native chats | An answer that was being written while the connection dropped is completed from the server's event stream instead of going on with a hole, a chat opened while it is being answered shows the answer from its beginning, and approvals and questions that wait survive a reconnect. |
| ROOM-003 | 2026-12-30 | Group chats | Groups can be made (two to six bots) and renamed on the phone. |
| CHAT-002 | 2026-12-30 | Native chats | What is sent while an answer is being written goes into that answer ("지금 전달") or waits for its end ("답변 뒤에"), and a waiting question can still be put into it. Stop works on current servers again: it names the run, without which they refused it. |
| BOT-001 | 2026-12-30 | Native chats | A page for every bot: name, picture, model and thinking, skills, channels, plugins, MCP, scheduled jobs, projects, personality, memory, usage and tools. Keys and sign-ins stay in the web version. |
| KANBAN-001 | 2026-12-30 | Native chats | The server's kanban boards: columns, cards, moving, assigning, priority, comments and runs, for everybody or one bot. |
| ART-001 | 2026-12-30 | Native chats | What the bots made in the recent chats, as pictures, files and links, to open, save or find the chat of. |
| UX-009 | 2026-12-30 | Native chats | A long press on a bot opens its menu (settings, new chat, call); carried on, it still reorders. **Home** puts the open chat's edge away and shows the whole list. |
| UX-008 | 2026-12-30 | Native chats | Every answer in a one-to-one chat stands under its bot's picture and name, as in groups; bot names are larger. |
| BUG-068 | 2026-12-30 | Group chats | The field is empty after sending also when the keyboard was still composing the last word. |
| BUG-067 | 2026-12-30 | Settings | Leaving Settings that was opened from the native chats returns to them instead of showing the web page; **Web version** in Settings opens the page on purpose. |
| NOTIF-004 | 2026-12-30 | Notifications | An alert shows the picture and name of the bot it is from, as a conversation; a tap opens that bot's chat also after the app was closed. |
| NOTIF-003 | 2026-12-30 | Notifications | Group chats notify in the background, with the picture and name of the bot that wrote; the list shows that bot in front too. |
| BUG-066 | 2026-12-30 | Notifications | An answer that finished right after the app was left, or after the app was opened again from its icon, was never told; opening a chat left its alerts in the tray; a fresh install never asked for the notification permission from the native chats. |
| BUG-069 | 2026-12-30 | Notifications | A bot's answer in a group rang twice: once for the group and once more as a finished chat of the bot's own hidden session. Only the group tells it now; a bot's approvals and questions in a group still reach the tray. |
| BUG-070 | 2026-12-30 | Tooling | The checks of every change pass again: Android Lint, the runtime guard for injected scripts and the release tooling tests had been failing. The setup guide, reply and approval notices and other text that was English on a Korean phone is translated. |
| REL-045 | 2026-12-30 | Release preparation | Version 1.2.0 (version code 10200). GitHub releases are built and published by one workflow, signed with the key of the installed app; another key stops the run. Builds made on a PC look for updates in this repository, not upstream. |
| BUG-071 | 2026-12-30 | Navigation | Opening the app any other way than by its icon, such as from an installer after an update, showed the server's web page first. Every plain opening shows the chats now, and an update's notification goes on in Settings. |
| UX-010 | 2026-12-30 | Settings | Removed what led to the other project: its launcher icon, setup command, welcome card and server label, and the **Web version** button in Settings. Issue links and update texts name Hermes Next. |
| BATT-001 | 2026-12-30 | Battery and memory | The background monitor asks only when the server says something changed, pings a third as often, waits longer while the server is away, and gives picture memory back when the app is hidden. |
| UX-006 | 2026-12-30 | Native chats | Calmer, continuous motion between the list, a chat and the menu, with the system's predictive back; mentions as pills with the bot's picture, name and color; boxes behind inline code no longer touch from line to line. |
| UX-007 | 2026-12-30 | Launcher | The app is called **Hermes Next** (test builds **Hermes Next DEBUG**); application IDs are unchanged. The portrait on the icon is a tenth smaller, on faintly tinted glass. |
| BUG-072 | 2026-12-30 | Updates | A new version was looked for only when Settings opened, so whoever stays in the chats never heard of it. The chats look too, every few hours. |
| BUG-073 | 2026-12-30 | Updates | A screen Android brought back after ending the process downloaded the same update again. |
| UX-011 | 2026-12-30 | Settings | Everything in Settings, the server checks, the sign-in dialogs and the update notices is in Korean too. |
| SHARE-001 | 2026-12-30 | Native chats | What another app shares (a text, photos, files) no longer opens the web page: the chats ask which bot it is for, and it waits in the field of a new chat with it. |
| BUG-074 | 2026-12-30 | Native chats | The keyboard stays up after a message is sent, in a chat and in a group; the field is empty also while a word was still being composed. |
| QA-002 | 2026-12-30 | Tests | Device tests that expected how the app was before (one settings store per test, no call service, the page as home) follow how it is now. |
| UX-012 | 2026-12-30 | Appearance | Light or dark can be picked for the app, in the theme page and in Settings, or left to the phone. |
| UX-013 | 2026-12-30 | Native chats | The rows that opened the web page are gone from the chats' menu and from a chat, and so is the switch that made it the home. |
| UX-014 | 2026-12-30 | Native chats | Everything moves in one of three ways (`Motion.kt`): screens, cards, pages, sheets and lists, small parts, and what is under the finger. Before, each screen had timings of its own. |
| BUG-075 | 2026-12-30 | Native chats | Home made the list jump under the conversation's edge in one frame. The list now takes the room as the edge leaves it, and no bot lights up on the way past it. |
| BUG-076 | 2026-12-30 | Performance | A page that took long to build turned up in the middle of its way. A late frame now holds the movement up instead of skipping it. |
| BUG-077 | 2026-12-30 | Voice call | Calls opened with "had dinner?" whatever the chat was about: the app told the bot the hour and to greet, and to keep the chat to itself. It now picks up the phone, and a call from an existing chat is given that chat (`CallContext`). |
| UX-015 | 2026-12-30 | Voice call | After a call the chat shows a card and, under it, the point, what was asked for and what is left (`CallRecord`). Four Gemini live models can be picked instead of two, and 4 Live has 65 Korean voices. |
| BUG-078 | 2026-12-30 | Native chats | An answer that waited for a tool looked frozen: a cursor and nothing else. The chat now says what the bot thinks and which tool it uses on what, and afterwards all it did (`BotWork`). |
| UX-016 | 2026-12-30 | Native chats | A file a bot hands over is a card that downloads it, whatever its kind; it used to be a path in the text. |
| BUG-079 | 2026-12-31 | Native chats | A message with a link showed all the server had read there for the bot, and after a break it could be called unsent. Both read the message as it was typed (`FileRefs`). |
| BUG-080 | 2026-12-31 | Native chats | What Hermes itself puts in a chat (a finished background job, a changed model) stood there as the user's own words; it is a quiet line now, and what is meant for the model alone is left out. |
| BUG-081 | 2026-12-31 | Native chats | Common marks (`*italics*`, `~~struck~~`, task boxes, tables without outer bars, HTML breaks) showed as signs, and an address with brackets was cut. |
| UX-017 | 2026-12-31 | Native chats | What a bot did for an answer can still be looked up after the chat was closed, and a question asked on another device shows with its answer. |
| UX-018 | 2026-12-31 | Groups, board, alerts | Files bots hand over in a group or on the board are cards too, fetched as the bot that sent them; nothing a bot of another machine names is asked of this server. Alerts tell a file by its name. |
| UX-019 | 2026-12-31 | Native chats | Formulas are drawn (`MathTex`, `MathLayout`), as the server tells bots they are; before, their source was shown. |
| UX-020 | 2026-12-31 | Native chats | Notes, links named at the end, callouts and lists or code inside a quote are drawn; a thought or a search tool's marks that slip into an answer are left out. |
| UX-021 | 2026-12-31 | Groups | Files put into a group from the Desktop can be downloaded. |
| UX-022 | 2026-12-31 | Native chats | Diagrams bots write as text (Mermaid, SVG) are drawn, by the program the official app uses (`Diagrams`); what cannot be drawn stays code. |
| BUG-082 | 2026-12-31 | Native chats | Two quick taps on a button inside an answer selected its label instead; buttons there are no longer part of the text that can be selected. |
| BUG-083 | 2026-12-31 | Native chats, groups | A question could wait without end after a chat failed to open, and a group stood still after the network changed while its list was on the way. Both are asked again (`forgetCalls`, `opening`). |
| BUG-084 | 2026-12-31 | Servers | After another server was picked, the chats screen could go on with the one before until it was left; it now changes at once (`ServerMark`). |
| BUG-085 | 2026-12-31 | Safety | The sign-in is not sent along when a server redirects elsewhere, an update is only fetched from this app's own releases, and text picked in another app is put in the field instead of being sent. |
| BUG-086 | 2026-12-31 | Native chats | A long answer was drawn anew with every word that arrived, and diagrams stayed in memory with the app out of sight. |
| UX-023 | 2026-12-31 | Approvals | All of a command can be read before it is allowed, in chats, groups and calls. |
| UX-024 | 2026-12-31 | Native chats, settings | Old answers can be copied, all photos taken out again, unread and running chats are said aloud by a screen reader, the picked font is used everywhere, and each bot keeps its own tone for calls. |
| UX-025 | 2026-12-31 | Voice call | Speaker, captions and voice settings are in a menu by name, no longer only under long presses; captions keep clear of the buttons in a low window. |
| UX-026 | 2026-12-31 | Native chats | The chat list is read again by pulling it down; pages follow the back gesture; the quick panel, the welcome guide and a picture's zoom move instead of jumping. |
| UX-027 | 2026-12-31 | Native chats | Every list that could not be read offers another try and says when it is being read again; hundreds of models open without a pause. |
| UX-028 | 2026-12-31 | Appearance | Labels, theme dots and the page's refresh sign follow the dark theme; the system bars are right from the first frame; fields say what they are for. |
| BUG-087 | 2026-12-31 | Groups | With more than a hundred groups, those after the first hundred raised no alerts (`RoomWatch.page`). |
| BUG-088 | 2027-01-01 | Navigation | Home, pressed in a bot's chats beside an open conversation, stopped between two pages, short by just the conversation's edge. What is left of the way is asked for anew with every frame (`glideTo`), since the pages grow on it. |
| UX-029 | 2027-01-01 | Settings, voice settings | Fields, questions, choices and switches are those of the chats (`InkField`, `SettingsDialog`, `Choice`, `ToggleRow`). Settings comes in over the page like any other page. A new chat and empty pages scroll where they do not fit. |
| UX-030 | 2027-01-01 | Performance | Calls, floating controls, mentions and the row of bots are worked out once and not with every frame or word, and a picture picked for a bot is made small without large copies. |
| BUG-089 | 2027-01-01 | Safety | The client certificate is offered to the server's own host only, no longer to every host under it. |
| UX-031 | 2027-01-01 | Native chats | A conversation is pushed to the right to get to the list, no longer to the left, and two fifths of it stay in sight there (`ChatDeck`). |
| BUG-090 | 2027-01-01 | Native chats | The keyboard stayed up over the list when a chat was left with the button at the top left. It goes with the chat (`ChatDeck`). |
| UX-032 | 2027-01-01 | Native chats | About a quarter of the open conversation stays beside the list instead of two fifths. |
| UX-033 | 2027-01-01 | Approvals | A command can be allowed for the whole chat or, after a second question, for good, where the server offers that; the card says why it asks. |
| BUG-091 | 2027-01-01 | Approvals | "Once" was shown, and a longer allowance sent, when the server offered no single one; in groups, alerts and calls it could even be one without an end. That one is now only given by name. |
| UX-034 | 2027-01-01 | Native chats | The button that starts a call shows sound waves; the microphone looked like dictation. |
| UX-035 | 2027-01-01 | Native chats | A glass dock leads to the chats, the routines and the menu, with the call beside it. It takes the place of the row with the server's picture, the plugins and Home; the chats' own place in it leads home. |
| UX-036 | 2027-01-01 | Routines | Scheduled jobs are called routines and have a page of their own: made and changed here instead of in the web version, with their results, the reason of a failure and alerts that can be turned off for each. |
| BUG-092 | 2027-01-01 | Routines | A job run by hand was said to have failed when the server took longer than a request waits. |
| UX-037 | 2027-01-01 | Read later | Links can be kept to be read: shared to the app or added there, each a file in a folder on the Hermes machine, with a summary by a bot. It stands under Discover in the dock. |
| BUG-093 | 2027-01-01 | Alerts | What a scheduled job brought raised no alert: its run is not among the live chats the app watches. Its bot's inbox is read instead (`RoutineWatch`). |
| BUG-094 | 2027-01-01 | Native chats | A scheduled job's chat began with the server's instructions to the model as if the user had said them. |
| BUG-095 | 2027-01-01 | Groups | A connection that was refused once stayed away until the app was started anew; what needs it now tries again. |
| BUG-096 | 2027-01-01 | Approvals, questions | Hermes 1.1.2 asks with events the app did not know, so a command that waited for permission had no buttons, in the chat or in an alert. Both ways are understood now, also for what was asked before the chat was opened. |
| BUG-097 | 2027-01-01 | Alerts | With the app away, only the server's own bot raised alerts for finished tasks, approvals and questions. Every bot's chats are followed now. |
| UX-038 | 2027-01-01 | Native chats | Chats that stand still until they are answered are on a card on top of the list, and what is asked says how long somebody waits for it. |
| BUG-098 | 2027-01-01 | Sharing | What was shared before the app had been connected to its server once was lost on the way to the chats. |
| BUG-099 | 2027-01-01 | Native chats | Something new above the first row of a list came in out of sight. |
| UX-039 | 2027-01-01 | Discover | A bot looks a question up: it shows a plan first, starts after a yes, and answers with a conclusion, a text and the pages it read. It shares its place in the dock with read later. |
| UX-040 | 2027-01-01 | Models | A bot's model page shows what is left at each provider that tells, and the models that take over, which can be added, moved and taken out. A chat says so when its bot's own provider has a tenth or less left. |
| UX-041 | 2027-01-01 | Group chats | Photos and files can be sent to a group, up to eight with a message. |
| BUG-100 | 2027-01-01 | Alerts | An answer of another bot that was over between two looks at its chats raised no alert. |
| BUG-101 | 2027-01-01 | Alerts | A routine that ended could be told twice, and was told with its alerts off or when it had nothing to say: the chat of its run raised an alert of its own. |
| UX-042 | 2027-01-01 | Bots | A picture for a bot is fitted before it is used: larger, smaller and moved inside the circle. |
| BUG-102 | 2027-01-01 | Native chats | After a start the groups came in above the first row, out of sight, until the list was moved. |
| BUG-103 | 2027-01-01 | Native chats | A chat begun on another device did not show while the list stayed open. |
| UX-043 | 2027-01-01 | Appearance | A second app icon, blue and of cut paper, can be picked on the theme page. The usual one stays the default. |
| BUG-104 | 2027-01-01 | Alerts | An answer that ended while the phone had no connection, while the server was started anew or after Android had ended the app raised no alert, unless the server could still replay its end. It is asked for now, also in chats that began and ended in the gap. |
| UX-044 | 2027-01-01 | Native chats | The call stands in the dock, in the menu's place. The menu is at the top right of each page with a dock and has a page of its own; back leads to where it was opened. |
| UX-045 | 2027-01-01 | Native chats | The list begins with the blue mark and the name, and a tap there leads home: the whole list from its top, without the open conversation. Search is with the other buttons at the top right, in one piece of glass. The button that picked a bot is gone; the row of bots does the same. |
| UX-046 | 2027-01-01 | Group chats | A new group is under the plus beside a new chat. It was only in the bot picker, and at the groups while there were few of them. |
| UX-047 | 2027-01-01 | Models | Wherever a model is picked the providers are listed by name, each with its models under it once it is tapped. A search shows what it finds at once. |
| BUG-105 | 2027-01-01 | Group chats | The keyboard, a field that grew or a longer message covered the last words of a group, and after a long message or several at once it stopped following. It stays at its end now until the user scrolls up (`Following`), and what the user writes leads there from anywhere. |
| BUG-106 | 2027-01-01 | Models | The notice that little is left at a bot's provider came back with every start and every look at a group, for days where the allowance is a weekly one. It is said once, goes by itself, and is said again only when nothing is left or after the allowance was filled up. |
| UX-048 | 2027-01-02 | Native chats | The conversation that stands at the side of the list goes away with another push to the right, on it or on the whole list. A pull to the left brings it back as before. |
| BUG-107 | 2027-01-02 | Quick panel | A new chat begun just as the connection came back turned into the chat before it: the answer to opening that one again still counted. |
| BUG-108 | 2027-01-02 | Connection | A reconnect waited for every page that was being read. Its ticket goes first now, in the same one queue (`OneByOne`). |
| BUG-109 | 2027-01-02 | Discover, read later | On a server from before `session_authority` a bot could not be asked or stopped: it refuses parameters it does not know and has another name for a chat while it is open (`AssistantProtocol.asTaken`). |
| UX-049 | 2027-01-02 | Native chats, quick panel | Files of any kind can be picked with the plus, up to four with a question and 8 MB together, and are shown by their names. They could only be shared from another app. |
| UX-050 | 2027-01-02 | Native chats | The search also finds chats the list no longer has, by what was said in them (`ChatSearch`). |
| UX-051 | 2027-01-02 | Discover | ego lite can be picked as a place to look, beside Aside, for bots that have its skill. |
| UX-052 | 2027-01-02 | Native chats | An answer can be handed to another app, as plain text with the addresses of its links. |
