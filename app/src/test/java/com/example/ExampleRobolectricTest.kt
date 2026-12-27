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
}
