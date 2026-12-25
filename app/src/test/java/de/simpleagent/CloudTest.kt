package de.simpleagent

import de.simpleagent.kern.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Prüft Anfrage und Auswertung gegen einen nachgestellten Server, ohne echten Schlüssel. */
class CloudTest {
    private var anfrage = JSONObject(); private var kopf = ""; private var pfad = ""; private lateinit var server: MockWebServer

    private fun mit(status: Int, antwort: String, modell: CloudModell = CloudModell.OPUS, pruefe: (CloudHelfer) -> Unit) = MockWebServer().use { s ->
        s.enqueue(MockResponse().setResponseCode(status).setHeader("content-type", "application/json").setBody(antwort)); s.start()
        server = s; pruefe(CloudHelfer("sk-test", modell, "http://127.0.0.1:${s.port}"))
    }
    private fun lies() = server.takeRequest().let { q -> pfad = q.path!!; kopf = q.getHeader("Authorization") + "|" + q.headers.values("anthropic-beta"); anfrage = JSONObject(q.body.readUtf8()) }
    private fun nachricht(text: String, stop: String = "end_turn") = JSONObject(mapOf("id" to "msg_1", "type" to "message", "role" to "assistant", "model" to "claude-opus-5-6",
        "stop_reason" to stop, "content" to listOf(mapOf("type" to "text", "text" to text)), "usage" to mapOf("input_tokens" to 1, "output_tokens" to 1))).toString()

    @Test fun haikuOhneErsatzmodell() = mit(200, nachricht("""{"antwort":"Gern.","befehle":[]}"""), CloudModell.HAIKU) { h ->
        assertEquals("Gern.", h.hilf("hallo", emptyList()).antwort); lies()
        assertEquals("claude-haiku-5-5", anfrage.getString("model")); assertTrue(!anfrage.has("fallbacks")); assertTrue(kopf, "server-side-fallback" !in kopf)
    }

    @Test fun gut() = mit(200, nachricht("""{"antwort":"Gern.","befehle":[{"aktion":"lampe","zeit":"","text":"","wert":"an"}]}""")) { h ->
        val app = EigeneApp("de.ich", "R", "Trinken", "ab", listOf(EigenerBefehl("wasser", "Wasser eintragen", listOf("x"))))
        assertEquals(Hilfe("Gern.", listOf(Befehl("lampe", wert = "an"))), h.hilf("mach mal hell und so", listOf(app)))
        lies()
        assertEquals("claude-opus-5-6", anfrage.getString("model")); assertEquals("default", anfrage.getString("fallbacks"))
        assertTrue(kopf, kopf.startsWith("Bearer sk-test|") && "server-side-fallback-2026-07-01" in kopf); assertTrue(pfad, pfad.startsWith("/v1/messages"))
        val f = anfrage.getJSONObject("output_config").getJSONObject("format"); assertEquals("json_schema", f.getString("type"))
        val enum = f.getJSONObject("schema").getJSONObject("properties").getJSONObject("befehle").getJSONObject("items").getJSONObject("properties").getJSONObject("aktion").getJSONArray("enum")
        assertTrue("\"de.ich/wasser\"" in enum.toString())
    }
    @Test fun abgebrochenWirdNichtAusgefuehrt() = mit(200, nachricht("""{"antwort":"","befehle":[]}""", "max_tokens")) { h -> assertThrows(Hinweis::class.java) { h.hilf("x", emptyList()) }; Unit }
    @Test fun falscherSchluessel() = mit(401, """{"type":"error","error":{"type":"authentication_error","message":"x"}}""") { h ->
        assertTrue((assertThrows(Hinweis::class.java) { h.hilf("x", emptyList()) } as Hinweis).text.contains("Schlüssel")) }
}
