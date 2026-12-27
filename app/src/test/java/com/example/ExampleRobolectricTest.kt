package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.chat_engine.ChatEngine
import com.example.core.chat_engine.ChatMessage
import com.example.core.chat_engine.ChatRole
import com.example.core.config.ApiMode
import com.example.core.config.CustomApiProtocol
import com.example.core.config.ProviderRouter
import com.example.core.config.SavedProviderProfile
import com.example.core.phone_control.PermissionManager
import com.example.core.phone_control.PhoneControlEngine
import com.example.core.phone_control.PlannedStepAction
import com.example.core.phone_control.VesperAccessibilityService
import com.example.core.sessions.SessionMessage
import com.example.core.sessions.SessionRecord
import com.example.core.sessions.SessionRepository
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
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
    // Start clean for isolation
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

    // Pin older session s1 -> moves to top
    repo.toggleSaved("s1")
    assertEquals(listOf("s1", "s2"), repo.sessions.value.map { it.id })
    assertTrue(repo.sessions.value.first { it.id == "s1" }.isSaved)

    // Rename s1 -> custom title persists even when saveSession runs again with auto title
    repo.renameSession("s1", "My Pinned Strategy")
    repo.saveSession(s1.copy(title = "Overwritten Auto", isSaved = false, isCustomTitle = false))
    val reloaded = SessionRepository(context).sessions.value.first { it.id == "s1" }
    assertEquals("My Pinned Strategy", reloaded.title)
    assertTrue(reloaded.isCustomTitle)
    assertTrue(reloaded.isSaved)

    // Bulk delete & undo restore
    val deleted = repo.deleteSessions(setOf("s1", "s2"))
    assertEquals(2, deleted.size)
    assertTrue(repo.sessions.value.isEmpty())

    repo.restoreSessions(deleted)
    assertEquals(listOf("s1", "s2"), repo.sessions.value.map { it.id })
  }

  @Test
  fun `phoneControlEngine parses planned json actions and loads 15 permissions`() {
    val tap = PhoneControlEngine.parsePlannedActionJson("""{"action":"tap","query":"Search","reason":"Open search"}""")
    assertTrue(tap is PlannedStepAction.Tap)
    assertEquals("Search", (tap as PlannedStepAction.Tap).query)

    val type = PhoneControlEngine.parsePlannedActionJson("""{"action":"type","text":"lo-fi music"}""")
    assertTrue(type is PlannedStepAction.Type)
    assertEquals("lo-fi music", (type as PlannedStepAction.Type).text)

    val scroll = PhoneControlEngine.parsePlannedActionJson("""{"action":"scroll","direction":"up"}""")
    assertTrue(scroll is PlannedStepAction.Scroll)
    assertEquals(VesperAccessibilityService.ScrollDirection.UP, (scroll as PlannedStepAction.Scroll).direction)

    val done = PhoneControlEngine.parsePlannedActionJson("""{"action":"done","summary":"Playing lo-fi music."}""")
    assertTrue(done is PlannedStepAction.Done)
    assertEquals("Playing lo-fi music.", (done as PlannedStepAction.Done).summary)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val summary = PermissionManager.loadSummary(context)
    assertEquals(15, summary.totalCount)
    assertEquals(7, summary.coreItems.size)
    assertEquals(8, summary.runtimeItems.size)
  }
}
