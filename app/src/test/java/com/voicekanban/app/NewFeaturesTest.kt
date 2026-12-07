package com.voicekanban.app

import com.voicekanban.app.ai.Action
import com.voicekanban.app.ai.Dispatcher
import com.voicekanban.app.data.AppState
import com.voicekanban.app.data.CalendarReminder
import com.voicekanban.app.data.Presets
import com.voicekanban.app.data.ReminderRepeat
import com.voicekanban.app.data.SupportCategory
import com.voicekanban.app.data.SupportPriority
import com.voicekanban.app.data.SupportTicket
import com.voicekanban.app.data.SupportTicketStatus
import com.voicekanban.app.data.Workspace
import com.voicekanban.app.music.MusicDownloadManager
import com.voicekanban.app.music.WorkoutMusicEngine
import com.voicekanban.app.support.SupportTicketManager
import com.voicekanban.app.sync.DesktopSyncManager
import com.voicekanban.app.ui.components.rubberBandOffset
import com.voicekanban.app.ui.components.shouldTriggerSwipe
import com.voicekanban.app.ui.screens.ChangelogBlock
import com.voicekanban.app.ui.screens.parseChangelogMarkdown
import com.voicekanban.app.update.AppUpdater
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class NewFeaturesTest {

    // ------------------------------------------------------------ Calendar Reminders

    @Test
    fun calendarReminderDoesNotTouchKanbanBoard() {
        val board = Presets.sprint()
        val ws = Workspace(listOf(board), board.id)
        val initialCards = board.totalCards
        val at = LocalDate.of(2026, 12, 1).atTime(9, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

        val outcome = Dispatcher.apply(
            actions = listOf(Action.AddReminder("Dentist appointment", at, "Bring X-ray", ReminderRepeat.NONE)),
            start = ws,
            startReminders = emptyList(),
        )

        assertTrue(outcome.mutated)
        assertEquals(initialCards, outcome.workspace.activeBoard.totalCards)
        assertEquals(1, outcome.calendarReminders?.size)
        assertEquals("Dentist appointment", outcome.calendarReminders?.first()?.title)
    }

    @Test
    fun calendarReminderRecurrenceRules() {
        val zone = ZoneId.of("UTC")
        val jan31 = LocalDate.of(2026, 1, 31).atTime(LocalTime.of(10, 0)).atZone(zone).toInstant().toEpochMilli()

        val once = CalendarReminder("r1", "One-off", at = jan31, repeat = ReminderRepeat.NONE)
        assertTrue(once.occursOn(LocalDate.of(2026, 1, 31), zone))
        assertFalse(once.occursOn(LocalDate.of(2026, 2, 1), zone))

        val daily = once.copy(repeat = ReminderRepeat.DAILY)
        assertFalse(daily.occursOn(LocalDate.of(2026, 1, 30), zone))
        assertTrue(daily.occursOn(LocalDate.of(2026, 2, 15), zone))

        val weekly = once.copy(repeat = ReminderRepeat.WEEKLY)
        assertTrue(weekly.occursOn(LocalDate.of(2026, 2, 7), zone))
        assertFalse(weekly.occursOn(LocalDate.of(2026, 2, 8), zone))

        val monthly = once.copy(repeat = ReminderRepeat.MONTHLY)
        // Clamps 31st to Feb 28 in non-leap year 2026
        assertTrue(monthly.occursOn(LocalDate.of(2026, 2, 28), zone))
        assertTrue(monthly.occursOn(LocalDate.of(2026, 3, 31), zone))
        assertFalse(monthly.occursOn(LocalDate.of(2026, 3, 28), zone))
    }

    // ------------------------------------------------------------ GitHub Release Updater

    @Test
    fun semverComparisonWorksAcrossFormats() {
        assertTrue(AppUpdater.isNewerVersion("v3.3.0", "3.2.1"))
        assertTrue(AppUpdater.isNewerVersion("3.2.2", "3.2.1"))
        assertTrue(AppUpdater.isNewerVersion("4.0.0", "3.9.9"))
        assertTrue(AppUpdater.isNewerVersion("3.3.0", "3.3.0-beta.1"))
        assertFalse(AppUpdater.isNewerVersion("v3.3.0", "3.3.0"))
        assertFalse(AppUpdater.isNewerVersion("v3.2.1", "3.3.0"))
        assertFalse(AppUpdater.isNewerVersion("3.3.0-rc1", "3.3.0"))
    }

    @Test
    fun parsesGitHubReleasePayload() {
        val sample = """
        {
          "tag_name": "v3.4.0",
          "name": "Voxban 3.4.0",
          "draft": false,
          "body": "Added calendar reminders and workout music.",
          "html_url": "https://github.com/meyadstack/Voxban/releases/tag/v3.4.0",
          "published_at": "2026-11-24T00:00:00Z",
          "assets": [
            {
              "name": "Voxban-3.4.0.apk",
              "size": 35123456,
              "digest": "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "browser_download_url": "https://github.com/meyadstack/Voxban/releases/download/v3.4.0/Voxban-3.4.0.apk"
            }
          ]
        }
        """.trimIndent()

        val rel = AppUpdater.parseReleaseJson(sample)
        assertNotNull(rel)
        assertEquals("3.4.0", rel!!.version)
        assertEquals("Voxban-3.4.0.apk", rel.apkName)
        assertEquals(35123456L, rel.apkSize)
        assertEquals("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef", rel.sha256)

        val draft = sample.replace("\"draft\": false", "\"draft\": true")
        assertNull(AppUpdater.parseReleaseJson(draft))
    }

    // ------------------------------------------------------------ Workout Music Parser

    @Test
    fun parsesMusicSearchAndDuration() {
        val sampleSearch = """
        {
          "contents": {
            "sectionListRenderer": {
              "contents": [
                {
                  "musicShelfRenderer": {
                    "contents": [
                      {
                        "musicResponsiveListItemRenderer": {
                          "playlistItemData": { "videoId": "dQw4w9WgXcQ" },
                          "flexColumns": [
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Eye of the Tiger" } ] } } },
                            { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [ { "text": "Song" }, { "text": " • " }, { "text": "Survivor" }, { "text": " • " }, { "text": "4:05" } ] } } }
                          ],
                          "thumbnail": {
                            "musicThumbnailRenderer": {
                              "thumbnail": { "thumbnails": [ { "url": "https://i.ytimg.com/small.jpg", "width": 60 }, { "url": "https://i.ytimg.com/large.jpg", "width": 544 } ] }
                            }
                          }
                        }
                      }
                    ]
                  }
                }
              ]
            }
          }
        }
        """.trimIndent()

        val tracks = WorkoutMusicEngine.parseSearchTracks(Json.parseToJsonElement(sampleSearch).jsonObject)
        assertEquals(1, tracks.size)
        assertEquals("dQw4w9WgXcQ", tracks[0].videoId)
        assertEquals("Eye of the Tiger", tracks[0].title)
        assertEquals("Survivor", tracks[0].artist)
        assertEquals(245L, tracks[0].durationSec)
        assertEquals("https://i.ytimg.com/large.jpg", tracks[0].thumbnailUrl)
        assertEquals("4:05", WorkoutMusicEngine.formatDuration(245_000L))
    }

    // ------------------------------------------------------------ Support Ticket System

    @Test
    fun supportTicketFormatsEmailAndTargetsOwnerInbox() {
        assertEquals("abdullahmeyad7@gmail.com", SupportTicketManager.SUPPORT_EMAIL)
        val id = SupportTicketManager.generateTicketId(LocalDate.of(2026, 11, 24))
        assertTrue("Expected VB-2611-XXXX format, got $id", Regex("^VB-2611-[A-Z2-9]{4}$").matches(id))

        val ticket = SupportTicket(
            id = id,
            category = SupportCategory.BUG,
            priority = SupportPriority.URGENT,
            subject = "Audio pause issue",
            description = "Music paused when switching tabs.",
            contactEmail = "alex@example.com",
            includeDiagnostics = true,
            status = SupportTicketStatus.SENT,
            createdAt = 1_795_500_000_000L,
        )

        val subject = SupportTicketManager.formatEmailSubject(ticket)
        assertEquals("[Voxban Support #$id] [Bug report] Audio pause issue", subject)

        val followUpSubject = SupportTicketManager.formatEmailSubject(ticket, isFollowUp = true)
        assertTrue(followUpSubject.startsWith("Re: [Voxban Support #$id]"))

        val body = SupportTicketManager.formatEmailBody(
            ticket = ticket,
            userName = "Alex",
            diagnostics = "- App: Voxban 3.3.0 (build 9)",
            zone = ZoneId.of("UTC"),
        )
        assertTrue(body.contains("Ticket ID:  #$id"))
        assertTrue(body.contains("Category:   Bug report"))
        assertTrue(body.contains("Priority:   Urgent"))
        assertTrue(body.contains("Alex · alex@example.com"))
        assertTrue(body.contains("Music paused when switching tabs."))
        assertTrue(body.contains("App: Voxban 3.3.0"))

        val mailto = SupportTicketManager.buildMailtoUriString(ticket, "Alex")
        assertTrue(mailto.startsWith("mailto:abdullahmeyad7@gmail.com?subject="))
        assertTrue(mailto.contains("body="))

        val webGmail = SupportTicketManager.buildWebGmailUrl(ticket, "Alex")
        assertTrue(webGmail.startsWith("https://mail.google.com/mail/?view=cm&fs=1&to=abdullahmeyad7%40gmail.com"))

        // Verify AppState serialization round-trip preserves supportTickets
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val state = AppState(workspace = Workspace(listOf(Presets.empty()), "b"), supportTickets = listOf(ticket))
        val decoded = json.decodeFromString(AppState.serializer(), json.encodeToString(AppState.serializer(), state))
        assertEquals(1, decoded.supportTickets.size)
        assertEquals(ticket.id, decoded.supportTickets.first().id)
        assertEquals(SupportPriority.URGENT, decoded.supportTickets.first().priority)
    }

    // ------------------------------------------------------------ Desktop QR Pairing & Music Download Helpers

    @Test
    fun parsesWindowsDesktopQrUrlAndMusicDownloadHelpers() {
        val qrUrl = "https://github.com/meyadstack/Voxban/releases/latest?voxban_pair=1&host=192.168.1.42&port=43821&token=tok_abc123&code=482910&name=My+Windows+PC"
        val parsed = DesktopSyncManager.parseQrPayload(qrUrl)
        assertNotNull(parsed)
        assertEquals("192.168.1.42", parsed!!.host)
        assertEquals(43821, parsed.port)
        assertEquals("tok_abc123", parsed.token)
        assertEquals("482910", parsed.code)
        assertEquals("My Windows PC", parsed.pcName)

        val deepLink = DesktopSyncManager.parseQrPayload("voicekanban://pair?host=10.0.0.5&port=43821&token=xyz")
        assertNotNull(deepLink)
        assertEquals("10.0.0.5", deepLink!!.host)
        assertEquals("xyz", deepLink.token)

        assertNull(DesktopSyncManager.parseQrPayload("https://example.com/random"))

        assertEquals("m4a", MusicDownloadManager.extensionForMime("audio/mp4; codecs=\"mp4a.40.2\""))
        assertEquals("webm", MusicDownloadManager.extensionForMime("audio/webm; codecs=\"opus\""))
        assertEquals("Eye of the Tiger - Survivor", MusicDownloadManager.sanitizeFileName("Eye of the Tiger / : * ? - Survivor"))
        assertEquals("3.5 MB", MusicDownloadManager.formatFileSize(3_670_016L))
    }

    @Test
    fun parsesGithubReleaseMarkdownChangelogCleanly() {
        val raw = """
            ### What's New in Voxban 3.4.1
            - **Fixed Phone Pairing** - `Stage.color` now syncs smoothly.
            - **Markdown Changelog** - [Release notes](https://github.com/meyadstack/Voxban) render cleanly.

            | Shot 1 | Shot 2 |
            |:---:|:---:|
            | <img src="https://raw.githubusercontent.com/meyadstack/Voxban/v3.4.0/docs/screenshots/pair-pc.png" width="200" /> | <img src="https://raw.githubusercontent.com/meyadstack/Voxban/v3.4.0/docs/screenshots/windows-desktop.png" width="420" /> |

            ---
            1. Install the latest APK.
        """.trimIndent()

        val blocks = parseChangelogMarkdown(raw)
        assertTrue(blocks.any { it is ChangelogBlock.Heading && it.level == 3 && it.text.contains("3.4.1") })
        assertTrue(blocks.any { it is ChangelogBlock.Bullet && it.text.contains("Fixed Phone Pairing") })
        assertTrue(blocks.any { it is ChangelogBlock.Images && it.urls.size == 2 })
        assertTrue(blocks.any { it is ChangelogBlock.Divider })
        assertTrue(blocks.any { it is ChangelogBlock.Numbered && it.index == "1" })
        // Must NEVER emit raw table separator pipes or raw HTML tags as paragraphs
        assertFalse(blocks.any { it is ChangelogBlock.Paragraph && (it.text.contains(":---:") || it.text.contains("<img")) })
    }

    @Test
    fun swipeMotionPhysicsRespectsDistanceVelocityAndRubberBand() {
        // Inside maxTravel -> 1:1 tracking
        assertEquals(60f, rubberBandOffset(60f, 120f), 0.001f)
        assertEquals(-60f, rubberBandOffset(-60f, 120f), 0.001f)
        // Beyond maxTravel -> damped rubber-band (never hard stop, never linear explosion)
        val stretched = rubberBandOffset(220f, 120f)
        assertTrue("Expected rubber-banded value between 120 and 160, got $stretched", stretched > 120f && stretched < 160f)

        // Distance threshold triggers even at zero velocity
        assertTrue(shouldTriggerSwipe(offsetPx = 90f, velocityPxPerSec = 0f, thresholdPx = 82f, flingVelocityPx = 860f))
        assertTrue(shouldTriggerSwipe(offsetPx = -90f, velocityPxPerSec = 0f, thresholdPx = 82f, flingVelocityPx = 860f))
        // Fast flick triggers over shorter distance in the same direction
        assertTrue(shouldTriggerSwipe(offsetPx = 40f, velocityPxPerSec = 1100f, thresholdPx = 82f, flingVelocityPx = 860f))
        // Flick in opposite direction (user changed mind and pulled back) must NOT trigger
        assertFalse(shouldTriggerSwipe(offsetPx = 40f, velocityPxPerSec = -1100f, thresholdPx = 82f, flingVelocityPx = 860f))
        // Short slow drag must NOT trigger
        assertFalse(shouldTriggerSwipe(offsetPx = 30f, velocityPxPerSec = 120f, thresholdPx = 82f, flingVelocityPx = 860f))
    }

    @Test
    fun mandatoryUpdateGateEnforcesAvailableAndDownloadingStates() {
        val rel = com.voicekanban.app.update.ReleaseInfo(
            tagName = "v3.5.0",
            version = "3.5.0",
            title = "Voxban 3.5.0",
            notes = "Mandatory update",
            apkUrl = "https://example.com/Voxban.apk",
            apkName = "Voxban-3.5.0.apk",
            apkSize = 40_000_000L,
        )
        assertTrue(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.Available(rel)))
        assertTrue(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.Downloading(rel, 100L, 1000L)))
        assertTrue(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.Error("Network drop", rel)))
        assertFalse(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.Idle))
        assertFalse(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.UpToDate(1234L)))
        assertFalse(AppUpdater.isUpdateRequired(com.voicekanban.app.update.UpdateState.Error("Offline", null)))
    }

    // ------------------------------------------------------------ Gemma 4, Chat JSON Sanitizer, Free Voices & Vault 1-Time QR

    @Test
    fun gemma4IsSelectableAndToolSetCoversAllModules() {
        assertTrue(com.voicekanban.app.data.Engine.ON_DEVICE in com.voicekanban.app.data.Engine.selectable)
        assertEquals(2, com.voicekanban.app.ai.Gemma4Catalog.models.size)

        val tools = com.voicekanban.app.ai.VoxbanToolSet()
        tools.add_card("Buy milk", "To Do", "high", "2026-11-28T17:00", "2% organic", "")
        tools.create_note("Trip ideas", "- [ ] Book train", "sky")
        tools.add_password("Netflix", "alex@mail.com", "", "https://netflix.com", "", true)
        tools.add_transaction("expense", 350.0, "Food", "Dinner", "")
        tools.set_budget("Food", 5000.0)
        tools.add_reminder("Call dentist", "2026-11-29T10:00", "Bring card", "none")

        assertEquals(6, tools.collected.size)
        val board = Presets.empty()
        val outcome = Dispatcher.apply(
            actions = tools.collected,
            start = Workspace(listOf(board), board.id),
            currency = "$",
        )
        assertTrue(outcome.mutated)
        assertEquals(1, outcome.workspace.activeBoard.totalCards)
        assertEquals(1, outcome.notes?.size)
        assertEquals(1, outcome.vault?.size)
        assertEquals(1, outcome.transactions?.size)
        assertEquals(1, outcome.budgets?.size)
        assertEquals(1, outcome.calendarReminders?.size)
    }

    @Test
    fun chatParserNeverLeaksJsonSchemaOrDoubleEncodedJson() {
        val schemaEcho = """{"type":"object","properties":{"reply":{"type":"string"},"actions":{"type":"array"}}}"""
        val (r1, a1) = com.voicekanban.app.ai.Assistant.parseLlmResponse(schemaEcho)
        assertTrue("Expected schema stripped, got: $r1", r1.isBlank())
        assertTrue(a1.isEmpty())

        val nested = """{"reply":"{\"reply\":\"All set!\",\"actions\":[]}","actions":[]}"""
        val (r2, _) = com.voicekanban.app.ai.Assistant.parseLlmResponse(nested)
        assertEquals("All set!", r2)

        val truncated = """{"reply": "Logged your lunch expense of $15.", "actions": [{"action":"add_transaction","amount":15,"type":"expense","category":"Food"}"""
        val (r3, a3) = com.voicekanban.app.ai.Assistant.parseLlmResponse(truncated)
        assertEquals("Logged your lunch expense of $15.", r3)
        assertEquals(1, a3.size)

        val prosePlusFence = "<thought>plan</thought>\nHere you go:\n```json\n{\"reply\":\"Added Buy coffee to To Do.\",\"actions\":[{\"action\":\"add\",\"text\":\"Buy coffee\"}]}\n```"
        val (r4, a4) = com.voicekanban.app.ai.Assistant.parseLlmResponse(prosePlusFence)
        assertEquals("Added Buy coffee to To Do.", r4)
        assertEquals(1, a4.size)
    }

    @Test
    fun filtersOutPaidElevenLabsVoices() {
        val j = Json { ignoreUnknownKeys = true }
        val freeLib = j.parseToJsonElement("""{"voice_id":"1","name":"Free Voice","free_users_allowed":true,"category":"generated"}""").jsonObject
        val paidLib = j.parseToJsonElement("""{"voice_id":"2","name":"Paid Voice","free_users_allowed":false}""").jsonObject
        val paidShared = j.parseToJsonElement("""{"voice_id":"3","name":"Shared Paid","sharing":{"free_users_allowed":false}}""").jsonObject
        val proVoice = j.parseToJsonElement("""{"voice_id":"4","name":"Pro Voice","category":"professional"}""").jsonObject
        val tierPaid = j.parseToJsonElement("""{"voice_id":"5","name":"Creator Only","available_for_tiers":["creator","pro"]}""").jsonObject
        val premade = j.parseToJsonElement("""{"voice_id":"6","name":"Rachel","category":"premade"}""").jsonObject

        assertTrue(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(freeLib))
        assertTrue(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(premade))
        assertFalse(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(paidLib))
        assertFalse(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(paidShared))
        assertFalse(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(proVoice))
        assertFalse(com.voicekanban.app.voice.VoiceOutput.isFreeElevenLabsVoice(tierPaid))
    }

    @Test
    fun noteImagesBackwardCompatibleDeserialization() {
        val j = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val legacyJson = """{"id":"n1","title":"Old Note","body":"Hello","color":4293590919,"pinned":true}"""
        val decoded = j.decodeFromString(com.voicekanban.app.data.Note.serializer(), legacyJson)
        assertTrue(decoded.images.isEmpty())
        assertTrue(decoded.pinned)

        val withImg = decoded.copy(images = listOf("data:image/jpeg;base64,AAAA"))
        val roundTrip = j.decodeFromString(com.voicekanban.app.data.Note.serializer(), j.encodeToString(com.voicekanban.app.data.Note.serializer(), withImg))
        assertEquals(1, roundTrip.images.size)
        assertEquals("data:image/jpeg;base64,AAAA", roundTrip.images.first())
    }

    // ------------------------------------------------------------ Money Graph, Expense Report, AI Advisor, Workout History & Data Safety

    @Test
    fun monthlyExpenseReportAndSixMonthTrendCalculateAccurately() {
        val zone = ZoneId.of("UTC")
        fun ms(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

        val txs = listOf(
            com.voicekanban.app.data.Transaction("t1", 3000.0, com.voicekanban.app.data.TxType.INCOME, "Salary", "Nov pay", at = ms(2026, 11, 1)),
            com.voicekanban.app.data.Transaction("t2", 800.0, com.voicekanban.app.data.TxType.EXPENSE, "Food", "Dining", at = ms(2026, 11, 8)),
            com.voicekanban.app.data.Transaction("t3", 200.0, com.voicekanban.app.data.TxType.EXPENSE, "Transport", "Metro", at = ms(2026, 11, 14)),
            com.voicekanban.app.data.Transaction("t4", 3200.0, com.voicekanban.app.data.TxType.INCOME, "Salary", "Dec pay", at = ms(2026, 12, 1)),
            com.voicekanban.app.data.Transaction("t5", 650.0, com.voicekanban.app.data.TxType.EXPENSE, "Food", "Team dinner", at = ms(2026, 12, 3)),
            com.voicekanban.app.data.Transaction("t6", 550.0, com.voicekanban.app.data.TxType.EXPENSE, "Rent", "Studio", at = ms(2026, 12, 5)),
        )
        val budgets = listOf(com.voicekanban.app.data.Budget("Food", 500.0))

        val report = com.voicekanban.app.data.MoneyAnalytics.buildMonthlyReport(
            transactions = txs,
            budgets = budgets,
            month = java.time.YearMonth.of(2026, 12),
            today = LocalDate.of(2026, 12, 10),
            zone = zone,
        )
        assertEquals(3200.0, report.income, 0.01)
        assertEquals(1200.0, report.spent, 0.01)
        assertEquals(2000.0, report.remaining, 0.01)
        assertEquals(10, report.daysElapsed)
        assertEquals(120.0, report.dailyAverage, 0.01)
        assertEquals(LocalDate.of(2026, 12, 3), report.peakDay)
        assertEquals(650.0, report.peakDayAmount, 0.01)
        assertEquals(1000.0, report.prevMonthSpent, 0.01)
        assertEquals(20.0, report.changeVsPrevPct!!, 0.1)
        assertEquals(1, report.overBudgetCategories.size)
        assertEquals("Food", report.overBudgetCategories.first().category)
        assertEquals("-$250", com.voicekanban.app.data.formatSignedMoney(-250.0, "$"))
        assertEquals("$250", com.voicekanban.app.data.formatSignedMoney(250.0, "$"))

        val trend = com.voicekanban.app.data.MoneyAnalytics.sixMonthTrend(txs, java.time.YearMonth.of(2026, 12), zone)
        assertEquals(6, trend.size)
        assertEquals(1000.0, trend[4].spent, 0.01)
        assertEquals(1200.0, trend[5].spent, 0.01)

        val share = com.voicekanban.app.data.MoneyAnalytics.formatReportShareText(report, "$")
        assertTrue(share.contains("Total Spent"))
        assertTrue(share.contains("Remaining Balance"))
        assertTrue(share.contains("Food"))
    }

    @Test
    fun aiExpenseAdviceParsesJsonAndFallsBackCleanly() {
        val zone = ZoneId.of("UTC")
        val at = LocalDate.of(2026, 11, 15).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val txs = listOf(
            com.voicekanban.app.data.Transaction("i1", 2500.0, com.voicekanban.app.data.TxType.INCOME, "Salary", "", at = at),
            com.voicekanban.app.data.Transaction("e1", 900.0, com.voicekanban.app.data.TxType.EXPENSE, "Food", "Takeout", at = at),
            com.voicekanban.app.data.Transaction("e2", 400.0, com.voicekanban.app.data.TxType.EXPENSE, "Shopping", "Clothes", at = at),
        )
        val report = com.voicekanban.app.data.MoneyAnalytics.buildMonthlyReport(
            txs,
            listOf(com.voicekanban.app.data.Budget("Food", 600.0)),
            java.time.YearMonth.of(2026, 11),
            LocalDate.of(2026, 12, 7),
            zone,
        )

        val rawAi = """
            <thought>Analyze nov spend</thought>
            ```json
            {
              "headline": "Food pushed spending over budget in November",
              "healthScore": 68,
              "summary": "You saved 48% of income overall, but Food exceeded your limit by $300.",
              "estimatedMonthlySavings": 240,
              "topFindings": ["Food hit $900 vs $600 budget"],
              "budgetRecommendations": [
                {"category": "Food", "currentSpent": 900, "suggestedBudget": 700, "reason": "Gradual step down is easier to keep."}
              ],
              "savingTips": [
                {"title": "Batch cook twice a week", "detail": "Replaces 4 takeout orders per month.", "potentialSaving": "Save ~$160/mo"}
              ]
            }
            ```
        """.trimIndent()

        val parsed = com.voicekanban.app.data.MoneyAnalytics.parseAiAdvice(rawAi, report, "$", "Gemini")
        assertFalse(parsed.isOfflineFallback)
        assertEquals(68, parsed.healthScore)
        assertEquals(240.0, parsed.estimatedMonthlySavings, 0.01)
        assertEquals("Food", parsed.budgetRecommendations.first().category)
        assertEquals(700.0, parsed.budgetRecommendations.first().suggestedBudget, 0.01)
        assertEquals(1, parsed.savingTips.size)

        val local = com.voicekanban.app.data.MoneyAnalytics.localSmartAdvice(report, "$", "Smart offline analysis")
        assertTrue(local.isOfflineFallback)
        assertTrue(local.topFindings.isNotEmpty())
        assertTrue(local.budgetRecommendations.isNotEmpty())
        assertTrue(local.savingTips.isNotEmpty())
    }

    @Test
    fun workoutAnalyticsComputesFullHistoryDetails() {
        val older = com.voicekanban.app.data.WorkoutSession(
            id = "w1", typeId = "running", name = "Running", emoji = "🏃",
            startedAt = 1_795_000_000_000L, durationSec = 1200L, distanceM = 3000.0, steps = 3200, calories = 220.0,
        )
        val latest = com.voicekanban.app.data.WorkoutSession(
            id = "w2", typeId = "running", name = "Running", emoji = "🏃",
            startedAt = 1_795_100_000_000L, durationSec = 1800L, distanceM = 5000.0, steps = 5000, calories = 360.0,
        )
        val details = com.voicekanban.app.data.WorkoutAnalytics.inspect(
            session = latest,
            allWorkouts = listOf(latest, older),
            types = com.voicekanban.app.data.DEFAULT_WORKOUT_TYPES,
        )
        assertEquals(latest.startedAt + 1_800_000L, details.endedAt)
        assertTrue(details.goalReached) // 30 min >= 25 min default running goal
        assertEquals(5.0, details.distanceKm, 0.01)
        assertEquals(10.0, details.avgSpeedKmh!!, 0.05) // 5 km in 0.5 h = 10 km/h
        assertEquals("6:00 /km", details.formattedPace)
        assertEquals(12.0, details.caloriesPerMin, 0.05)
        assertEquals(1.0, details.avgStrideMeters!!, 0.01)
        assertEquals("Hard", details.intensityLabel)
        assertEquals(2, details.sameTypeOrdinal)
        assertEquals(2, details.sameTypeCount)
        assertTrue(details.isLongestForType)
        assertTrue(details.isFarthestForType)
        assertTrue(details.isHighestCaloriesForType)
    }

    @Test
    fun existingV360UserDataLoadsWithoutDataLoss() {
        val j = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true; coerceInputValues = true }
        val v360Json = """
            {
              "workspace": {
                "boards": [{"id":"b1","title":"Personal","stages":[{"id":"todo","title":"To Do","color":4284704497,"cards":[{"id":"c1","text":"Existing task"}]}]}],
                "activeBoardId": "b1"
              },
              "notes": [{"id":"n1","title":"My Note","body":"Keep me","color":4293590919}],
              "transactions": [{"id":"t1","amount":125.5,"type":"EXPENSE","category":"Food","note":"Lunch","at":1795000000000}],
              "budgets": [{"category":"Food","limit":600.0}],
              "workouts": [{"id":"w1","typeId":"walking","name":"Walking","emoji":"🚶","startedAt":1795000000000,"durationSec":1800,"distanceM":2500.0,"steps":3100,"calories":140.0}]
            }
        """.trimIndent()
        val state = j.decodeFromString(AppState.serializer(), v360Json)
        assertEquals("Existing task", state.workspace.activeBoard.stages.first().cards.first().text)
        assertEquals("My Note", state.notes.first().title)
        assertEquals(125.5, state.transactions.first().amount, 0.001)
        assertEquals(600.0, state.budgets.first().limit, 0.001)
        assertEquals(1800L, state.workouts.first().durationSec)
        assertEquals(3100, state.workouts.first().steps)
    }

    @Test
    fun googlePasswordsCsvImportExportRoundTripAndZeroLossMerge() {
        val sampleGoogleCsv = "\uFEFFname,url,username,password,note\r\n" +
            "GitHub,https://github.com/login,dev@example.com,\"p@ss,with\"\"quotes\",2FA recovery\r\n" +
            ",https://www.netflix.com/login,viewer@example.com,Stream123!,\"Line 1\nLine 2\"\r\n" +
            ",android://abc123@com.spotify.music/,musicfan,BeatDrop99,\r\n" +
            "EmptyPass,https://ignored.example.com,nobody,,should skip\r\n"

        val parsed = com.voicekanban.app.security.GooglePasswordCsv.parse(sampleGoogleCsv)
        assertEquals(3, parsed.entries.size)
        assertEquals(1, parsed.skippedEmpty)

        val gh = parsed.entries[0]
        assertEquals("GitHub", gh.title)
        assertEquals("https://github.com/login", gh.url)
        assertEquals("dev@example.com", gh.username)
        assertEquals("p@ss,with\"quotes", gh.password)
        assertEquals("2FA recovery", gh.notes)

        val nf = parsed.entries[1]
        assertEquals("netflix.com", nf.title)
        assertEquals("Line 1\nLine 2", nf.notes)

        val sp = parsed.entries[2]
        assertEquals("com.spotify.music", sp.title)

        // Legacy 4-column Chrome export without note column
        val legacy4Col = "name,url,username,password\nExample,https://example.com,user,Secret#1\n"
        val legacyParsed = com.voicekanban.app.security.GooglePasswordCsv.parse(legacy4Col)
        assertEquals(1, legacyParsed.entries.size)
        assertEquals("Secret#1", legacyParsed.entries.first().password)

        // Zero-loss merge: skips exact duplicate, keeps new entries and changed-password entries without overwriting existing
        val existing = listOf(
            com.voicekanban.app.data.PasswordEntry("p-keep", "GitHub", "dev@example.com", "p@ss,with\"quotes", "https://github.com"),
            com.voicekanban.app.data.PasswordEntry("p-mine", "My Bank", "me@bank.com", "OldBankPass", "bank.example.com"),
        )
        val plan = com.voicekanban.app.security.GooglePasswordCsv.planMerge(existing, parsed.entries)
        assertEquals(1, plan.duplicateCount) // GitHub exact duplicate skipped
        assertEquals(2, plan.toAdd.size) // Netflix + Spotify added

        // Export -> Google Password Manager CSV format + round-trip verification
        val exported = com.voicekanban.app.security.GooglePasswordCsv.export(existing + plan.toAdd)
        assertTrue(exported.startsWith("name,url,username,password,note\r\n"))
        assertTrue(exported.contains("https://bank.example.com")) // Bare domain normalized with https://
        val reimported = com.voicekanban.app.security.GooglePasswordCsv.parse(exported)
        assertEquals(4, reimported.entries.size)
        assertEquals("p@ss,with\"quotes", reimported.entries[0].password)
        assertEquals("Line 1\nLine 2", reimported.entries[2].notes)
    }

    @Test
    fun googleHealthMapsExerciseTypesAndMergesWithoutDataLoss() {
        val runType = com.voicekanban.app.fitness.GoogleHealthManager.mapToHealthExerciseType("running", "Morning Run")
        assertEquals(androidx.health.connect.client.records.ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, runType)

        val walkMapped = com.voicekanban.app.fitness.GoogleHealthManager.mapFromHealthExerciseType(
            androidx.health.connect.client.records.ExerciseSessionRecord.EXERCISE_TYPE_WALKING,
        )
        assertEquals("walking", walkMapped.first)
        assertEquals("Walking", walkMapped.second)

        val hiitMapped = com.voicekanban.app.fitness.GoogleHealthManager.mapFromHealthExerciseType(
            androidx.health.connect.client.records.ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING,
        )
        assertEquals("hiit", hiitMapped.first)

        // Zero-loss merge: keeps all existing sessions, skips exact ID & near-duplicate within 90s, adds new sessions
        val existing = listOf(
            com.voicekanban.app.data.WorkoutSession("w-local-1", "running", "Running", "🏃", 1_795_000_000_000L, 1800L, 5000.0, 4800, 340.0),
            com.voicekanban.app.data.WorkoutSession("hc-already", "walking", "Walking", "🚶", 1_794_900_000_000L, 1200L, 1600.0, 2100, 95.0),
        )
        val imported = listOf(
            // Exact ID duplicate -> skipped
            com.voicekanban.app.data.WorkoutSession("hc-already", "walking", "Walking", "🚶", 1_794_900_000_000L, 1200L, 1600.0, 2100, 95.0),
            // Near-duplicate within 30s of local Running session -> skipped
            com.voicekanban.app.data.WorkoutSession("hc-dup-run", "running", "Running", "🏃", 1_795_000_030_000L, 1800L, 5000.0, 4800, 340.0),
            // Brand new cycling session from smartwatch -> added
            com.voicekanban.app.data.WorkoutSession("hc-new-cycle", "cycling", "Cycling", "🚴", 1_795_100_000_000L, 2400L, 12500.0, 0, 420.0),
        )
        val merged = com.voicekanban.app.fitness.GoogleHealthManager.mergeImportedWorkouts(existing, imported)
        assertEquals(3, merged.size)
        assertEquals("hc-new-cycle", merged[0].id) // newest first
        assertTrue(merged.any { it.id == "w-local-1" })
        assertTrue(merged.any { it.id == "hc-already" })
    }

    @Test
    fun liveMusicSearchAndStreamExtractionWhenEnabled() {
        if (System.getenv("VOXBAN_LIVE_NET_TEST") != "true") return
        kotlinx.coroutines.runBlocking {
            val results = WorkoutMusicEngine.searchSongs("high energy workout music")
            assertTrue("Expected search results, got ${results.size}", results.isNotEmpty())
            val first = results.first()
            println("LIVE_MUSIC_FIRST: ${first.videoId} | ${first.title} | ${first.artist} | ${first.durationSec}s")
            val radio = WorkoutMusicEngine.fetchRadioQueue(first.videoId)
            println("LIVE_MUSIC_RADIO: ${radio.size} tracks")
            val stream = WorkoutMusicEngine.extractAudioStream(first.videoId)
            println("LIVE_MUSIC_STREAM: client=${stream.clientName} itag=${stream.itag} mime=${stream.mimeType} urlPresent=${stream.audioUrl.isNotBlank()} sabr=${stream.sabrBootstrap != null} len=${stream.contentLengthBytes}")
            assertTrue("Expected either direct audioUrl or sabrBootstrap", stream.audioUrl.isNotBlank() || stream.sabrBootstrap != null)
        }
    }
}
