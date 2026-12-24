package de.simpleagent

import com.sun.net.httpserver.HttpServer
import de.simpleagent.kern.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress

/** Prüft Anfrage und Auswertung gegen einen nachgestellten Server, ohne echten Schlüssel. */
class CloudTest {
    private var anfrage = JSONObject(); private var kopf = ""; private var pfad = ""

    private fun mit(status: Int, antwort: String, tu: (CloudHelfer) -> Unit) {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { x ->
            pfad = x.requestURI.toString(); kopf = x.requestHeaders.getFirst("x-api-key").orEmpty() + "|" + x.requestHeaders["anthropic-beta"]
            anfrage = JSONObject(x.requestBody.bufferedReader().readText())
            val b = antwort.toByteArray(); x.responseHeaders.add("content-type", "application/json"); x.sendResponseHeaders(status, b.size.toLong()); x.responseBody.use { it.write(b) }
        }
        s.start(); try { tu(CloudHelfer("sk-test", "http://127.0.0.1:${s.address.port}")) } finally { s.stop(0) }
    }
    private fun nachricht(text: String, stop: String = "end_turn") = JSONObject(mapOf("id" to "msg_1", "type" to "message", "role" to "assistant", "model" to "claude-opus-5-6",
        "stop_reason" to stop, "content" to listOf(mapOf("type" to "text", "text" to text)), "usage" to mapOf("input_tokens" to 1, "output_tokens" to 1))).toString()

    @Test fun gut() = mit(200, nachricht("""{"antwort":"Gern.","befehle":[{"aktion":"lampe","zeit":"","text":"","wert":"an"}]}""")) { h ->
        val app = EigeneApp("de.ich", "R", "Trinken", "ab", listOf(EigenerBefehl("wasser", "Wasser eintragen", listOf("x"))))
        assertEquals(Hilfe("Gern.", listOf(Befehl("lampe", wert = "an"))), h.hilf("mach mal hell und so", listOf(app)))
        assertEquals("claude-opus-5-6", anfrage.getString("model")); assertEquals("default", anfrage.getString("fallbacks"))
        assertTrue(kopf, kopf.startsWith("sk-test|") && "server-side-fallback-2026-07-01" in kopf); assertTrue(pfad, pfad.startsWith("/v1/messages"))
        val f = anfrage.getJSONObject("output_config").getJSONObject("format"); assertEquals("json_schema", f.getString("type"))
        val enum = f.getJSONObject("schema").getJSONObject("properties").getJSONObject("befehle").getJSONObject("items").getJSONObject("properties").getJSONObject("aktion").getJSONArray("enum")
        assertTrue("de.ich/wasser" in enum.toList())
    }
    @Test fun abgebrochenWirdNichtAusgefuehrt() = mit(200, nachricht("""{"antwort":"","befehle":[]}""", "max_tokens")) { h -> assertThrows(Hinweis::class.java) { h.hilf("x", emptyList()) } }
    @Test fun falscherSchluessel() = mit(401, """{"type":"error","error":{"type":"authentication_error","message":"x"}}""") { h ->
        assertTrue(assertThrows(Hinweis::class.java) { h.hilf("x", emptyList()) }.text.contains("Schlüssel")) }
}
