package com.vesper.assistant

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.vesper.assistant.core.chat_engine.ChatEngine
import com.vesper.assistant.core.chat_engine.ChatMessage
import com.vesper.assistant.core.chat_engine.ChatRole
import com.vesper.assistant.core.config.ApiMode
import com.vesper.assistant.core.config.CustomApiProtocol
import com.vesper.assistant.core.config.ProviderRouter
import com.vesper.assistant.core.config.SavedProviderProfile
import com.vesper.assistant.core.phone_control.PermissionManager
import com.vesper.assistant.core.phone_control.PhoneControlEngine
import com.vesper.assistant.core.phone_control.PlannedStepAction
import com.vesper.assistant.core.phone_control.VesperAccessibilityService
import com.vesper.assistant.core.sessions.SessionMessage
import com.vesper.assistant.core.sessions.SessionRecord
import com.vesper.assistant.core.sessions.SessionRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string and commercial package id from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertTrue("Expected non-blank app_name", appName.isNotBlank())
        assertEquals("com.vesper.assistant", context.packageName)
    }

    @Test
    fun `chatEngine automatically fails over from 429 to priority two`() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/p1/v1/chat/completions") { exchange ->
            val body = """{"error":{"message":"Quota exceeded"}}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(429, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/p2/v1/chat/completions") { exchange ->
            val sse = "data: {\"choices\":[{\"delta\":{\"content\":\"Failover \"}}]}\n\n" +
                "data: {\"choices\":[{\"delta\":{\"content\":\"succeeded.\"}}]}\n\n" +
                "data: [DONE]\n\n"
            val bytes = sse.toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()

        try {
            val router = ProviderRouter()
            val p1 = SavedProviderProfile(
                id = "p1",
                apiMode = ApiMode.CUSTOM,
                displayName = "Primary",
                baseUrl = "http://127.0.0.1:$port/p1/v1",
                modelId = "primary-model",
                protocol = CustomApiProtocol.OPENAI_COMPATIBLE,
                priorityRank = 1,
                hasApiKey = true
            )
            val p2 = SavedProviderProfile(
                id = "p2",
                apiMode = ApiMode.CUSTOM,
                displayName = "DeepSeek",
                baseUrl = "http://127.0.0.1:$port/p2/v1",
                modelId = "deepseek-chat",
                protocol = CustomApiProtocol.OPENAI_COMPATIBLE,
                priorityRank = 2,
                hasApiKey = true
            )
            var switchedLabel: String? = null
            val chunks = ChatEngine().streamWithFailover(
                router = router,
                candidates = listOf(p1, p2),
                resolveApiKey = { "test-key" },
                systemInstruction = "You are concise.",
                history = listOf(ChatMessage(role = ChatRole.USER, text = "Hello")),
                onProviderSwitched = { switched, isFailover ->
                    if (isFailover) switchedLabel = ProviderRouter.failoverLabel(switched)
                }
            ).toList()

            assertEquals("Failover succeeded.", chunks.joinToString(""))
            assertEquals("Switched to Priority 2 • DeepSeek", switchedLabel)
            assertTrue(router.isInCooldown("p1"))
            assertFalse(router.isInCooldown("p2"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `sessionRepository persists pin rename bulk delete and undo restore`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SessionRepository(context)
        val existingIds = repo.sessions.value.map { it.id }.toSet()
        if (existingIds.isNotEmpty()) repo.deleteSessions(existingIds)

        val s1 = SessionRecord(
            id = "s1",
            title = "First Auto",
            timestampMs = 1_000_000L,
            durationSeconds = 30L,
            voiceName = "Marcus",
            personaTitle = "Senior Advisor",
            messages = listOf(SessionMessage("user", "Hello"))
        )
        val s2 = SessionRecord(
            id = "s2",
            title = "Second Auto",
            timestampMs = 2_000_000L,
            durationSeconds = 40L,
            voiceName = "Elena",
            personaTitle = "Senior Advisor",
            messages = listOf(SessionMessage("user", "Hi"))
        )
        repo.saveSession(s1)
        repo.saveSession(s2)
        assertEquals(listOf("s2", "s1"), repo.sessions.value.map { it.id })

        repo.toggleSaved("s1")
        assertEquals(listOf("s1", "s2"), repo.sessions.value.map { it.id })
        assertTrue(repo.sessions.value.first { it.id == "s1" }.isSaved)

        repo.renameSession("s1", "My Pinned Strategy")
        repo.saveSession(s1.copy(title = "Overwritten Auto", isSaved = false, isCustomTitle = false))
        val reloaded = SessionRepository(context).sessions.value.first { it.id == "s1" }
        assertEquals("My Pinned Strategy", reloaded.title)
        assertTrue(reloaded.isCustomTitle)
        assertTrue(reloaded.isSaved)

        val deleted = repo.deleteSessions(setOf("s1", "s2"))
        assertEquals(2, deleted.size)
        assertTrue(repo.sessions.value.isEmpty())

        repo.restoreSessions(deleted)
        assertEquals(listOf("s1", "s2"), repo.sessions.value.map { it.id })
    }

    @Test
    fun `phoneControlEngine parses submit action screen hash and sparse detection`() {
        val tap = PhoneControlEngine.parsePlannedActionJson("""{"action":"tap","query":"Search","reason":"Open search"}""")
        assertTrue(tap is PlannedStepAction.Tap)
        assertEquals("Search", (tap as PlannedStepAction.Tap).query)

        val typeNoSubmit = PhoneControlEngine.parsePlannedActionJson("""{"action":"type","text":"lo-fi music"}""")
        assertTrue(typeNoSubmit is PlannedStepAction.Type)
        assertEquals("lo-fi music", (typeNoSubmit as PlannedStepAction.Type).text)
        assertFalse(typeNoSubmit.submit)

        val typeWithSubmit = PhoneControlEngine.parsePlannedActionJson("""{"action":"type","text":"vesper ai","submit":true}""")
        assertTrue(typeWithSubmit is PlannedStepAction.Type)
        assertEquals("vesper ai", (typeWithSubmit as PlannedStepAction.Type).text)
        assertTrue(typeWithSubmit.submit)

        val scroll = PhoneControlEngine.parsePlannedActionJson("""{"action":"scroll","direction":"up"}""")
        assertTrue(scroll is PlannedStepAction.Scroll)
        assertEquals(VesperAccessibilityService.ScrollDirection.UP, (scroll as PlannedStepAction.Scroll).direction)

        val done = PhoneControlEngine.parsePlannedActionJson("""{"action":"done","summary":"Playing lo-fi music."}""")
        assertTrue(done is PlannedStepAction.Done)
        assertEquals("Playing lo-fi music.", (done as PlannedStepAction.Done).summary)

        // Screen hash ignores pure coordinate jitter while catching label/package changes
        val screenA1 = """{"package":"com.youtube","nodes":[{"text":"Search","cls":"EditText","edit":true,"x":100,"y":120},{"text":"Trending","cls":"Button","click":true,"x":200,"y":300}]}"""
        val screenA2 = """{"package":"com.youtube","nodes":[{"text":"Search","cls":"EditText","edit":true,"x":104,"y":124},{"text":"Trending","cls":"Button","click":true,"x":202,"y":305}]}"""
        val screenB = """{"package":"com.youtube","nodes":[{"text":"Search","cls":"EditText","edit":true,"x":100,"y":120},{"text":"Subscriptions","cls":"Button","click":true,"x":200,"y":300}]}"""
        assertEquals(PhoneControlEngine.computeScreenHash(screenA1), PhoneControlEngine.computeScreenHash(screenA2))
        assertNotEquals(PhoneControlEngine.computeScreenHash(screenA1), PhoneControlEngine.computeScreenHash(screenB))

        // Sparse / unlabeled detection
        val sparseScreen = """{"package":"com.game","nodes":[{"cls":"View","click":true,"x":100,"y":200}]}"""
        assertTrue(PhoneControlEngine.isScreenSparseOrUnlabeled(sparseScreen))

        val unlabeledScreen = """{"package":"com.app","nodes":[
            {"cls":"ImageView","click":true,"x":10,"y":10},
            {"cls":"ImageView","click":true,"x":20,"y":10},
            {"cls":"ImageView","click":true,"x":30,"y":10},
            {"text":"OK","cls":"Button","click":true,"x":40,"y":10}
        ]}"""
        assertTrue(PhoneControlEngine.isScreenSparseOrUnlabeled(unlabeledScreen))

        val labeledScreen = """{"package":"com.app","nodes":[
            {"text":"Home","cls":"Button","click":true,"x":10,"y":10},
            {"text":"Search","cls":"Button","click":true,"x":20,"y":10},
            {"text":"Library","cls":"Button","click":true,"x":30,"y":10}
        ]}"""
        assertFalse(PhoneControlEngine.isScreenSparseOrUnlabeled(labeledScreen))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val summary = PermissionManager.loadSummary(context)
        assertEquals(15, summary.totalCount)
        assertEquals(7, summary.coreItems.size)
        assertEquals(8, summary.runtimeItems.size)
    }
}
