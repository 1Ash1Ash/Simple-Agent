package de.simpleagent

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.*
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.*
import de.simpleagent.kern.*
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Fragt Claude. Geschickt werden nur der Satz, Datum und Uhrzeit und die Namen freigegebener eigener App-Befehle. */
class CloudHelfer(private val schluessel: String?, private val modell: CloudModell = CloudModell.OPUS, private val adresse: String? = null) : Helfer {
    override val weg = Weg.CLOUD
    override val zugriff = Zugriffe.CLOUD

    override fun hilf(satz: String, apps: List<EigeneApp>, stueck: (String) -> Unit): Hilfe {
        val client = verbindung(schluessel ?: throw Hinweis("Für die Cloud fehlt noch dein API-Schlüssel. Du trägst ihn in der App unter Einstellungen, KI ein."), adresse)
        try {
            val r = client.beta().messages().create(anfrage(satz, apps))
            when (r.stopReason().orElse(null)) {
                BetaStopReason.END_TURN -> {}
                BetaStopReason.REFUSAL -> throw Hinweis("Dabei kann mir die Cloud nicht helfen.")
                else -> throw Hinweis("Die Cloud-Antwort war unvollständig. Versuch es bitte noch einmal.")
            }
            val text = r.content().mapNotNull { it.text().orElse(null)?.text() }.lastOrNull().orEmpty()
            return Hilfe.ausJson(text) ?: throw Hinweis("Die Cloud-Antwort war nicht lesbar.")
        } catch (_: UnauthorizedException) { throw Hinweis("Der API-Schlüssel wird nicht angenommen.")
        } catch (_: PermissionDeniedException) { throw Hinweis("Der API-Schlüssel darf das nicht.")
        } catch (_: RateLimitException) { throw Hinweis("Die Cloud ist gerade am Limit. Versuch es gleich noch einmal.")
        } catch (f: AnthropicServiceException) { throw Hinweis("Die Cloud meldet Fehler ${f.statusCode()}.")
        } catch (_: AnthropicIoException) { throw Hinweis("Ich erreiche die Cloud nicht. Ist Internet da?")
        } catch (_: AnthropicException) { throw Hinweis("Die Cloud-Antwort war nicht lesbar.")
        } finally { zuletzt = System.nanoTime() }
    }

    /** Baut die Verbindung schon beim Rufen auf. Es geht noch kein Satz hinaus, gefragt wird nur nach dem Modellnamen. */
    fun bereite() {
        val k = schluessel ?: return
        if (System.nanoTime() - zuletzt < 240_000_000_000 && offen != null) return
        runCatching { verbindung(k, adresse).models().retrieve(modell.kennung) }
        zuletzt = System.nanoTime()
    }

    private companion object {
        private var offen: Pair<String, AnthropicClient>? = null
        @Volatile private var zuletzt = 0L
        /** Eine Verbindung für alle Fragen: Das Aufbauen kostet sonst jedes Mal Zeit. */
        @Synchronized private fun verbindung(schluessel: String, adresse: String?): AnthropicClient {
            val k = "$schluessel|$adresse"
            offen?.let { if (it.first == k) return it.second else it.second.close() }
            return AnthropicOkHttpClient.builder().apiKey(schluessel).timeout(Duration.ofSeconds(60)).maxRetries(1).apply { adresse?.let(::baseUrl) }.build().also { offen = k to it }
        }
    }

    private fun anfrage(satz: String, apps: List<EigeneApp>): MessageCreateParams {
        val eigene = apps.flatMap { a -> a.befehle.map { Gehirn.kennung(a, it) to "${a.name}: ${it.beschreibung}" } }
        val text = mapOf("type" to "string")
        val befehl = mapOf(
            "type" to "object", "additionalProperties" to false, "required" to listOf("aktion", "zeit", "text", "wert"),
            "properties" to mapOf("aktion" to mapOf("type" to "string", "enum" to Befehl.AKTIONEN + eigene.map { it.first }), "zeit" to text, "text" to text, "wert" to text),
        )
        val schema = BetaJsonOutputFormat.Schema.builder()
            .putAdditionalProperty("type", JsonValue.from("object"))
            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
            .putAdditionalProperty("required", JsonValue.from(listOf("antwort", "befehle")))
            .putAdditionalProperty("properties", JsonValue.from(mapOf("antwort" to text, "befehle" to mapOf("type" to "array", "items" to befehl))))
            .build()
        val system = """
            Du bist der Helfer eines deutschen Sprachassistenten auf einem Android-Handy. Du bekommst einen gesprochenen Satz, der Hörfehler enthalten kann.
            antwort wird vorgelesen: höchstens drei kurze Sätze, keine Formatierung, leer wenn die Befehle für sich sprechen. Behaupte nie, etwas sei schon erledigt; das meldet das Handy selbst.
            befehle führt das Handy der Reihe nach aus, höchstens ${Gehirn.MAX_SCHRITTE}. Nutze sie nur, wenn der Nutzer eine Handlung will. Fragt er bloß, was du kannst oder wie etwas geht, antworte nur und lass befehle leer, auch keine Beispiele.
            Du steuerst nur dieses Handy. Heizung, Fernseher, Fenster, WLAN und andere Geräte gehen nicht: Sag das, statt etwas Ähnliches zu tun. Passt nichts sicher, lass befehle leer.

            timer: zeit = Dauer wie "10 minuten", text = Name oder leer
            wecker: zeit = Uhrzeit wie "7:30", nur für die nächsten 24 Stunden
            termin_neu: zeit = Datum und Uhrzeit wie "24.12.2026 15:00", text = Titel
            termine_lesen: zeit = Datum wie "24.12.2026"
            app_oeffnen: text = App-Name
            lampe: wert = an oder aus
            lautstaerke: wert = lauter, leiser, stumm oder Zahl von 0 bis 100
            musik: wert = start, pause, fortsetzen (angehaltene Musik), weiter (nächstes Lied) oder zurück; für ein bestimmtes Lied wert = start und text = Titel und Interpret
            navigation: text = Ziel
            wetter: text = Ort oder leer für den eingestellten Ort, zeit = Tag wie "morgen"
            wecker_aus, timer_aus: nächsten Wecker oder laufenden Timer beenden
            wecker_zeigen, timer_zeigen: Liste in der Uhr-App öffnen
            anrufen: text = Name aus den Kontakten oder Nummer
            nachricht: SMS. wert = Name des Empfängers, für WhatsApp mit "|whatsapp" dahinter, text = die fertige Nachricht aus Sicht des Nutzers
            nachrichten_lesen: Benachrichtigungen vorlesen
            liste_dazu, liste_weg: text = Einträge mit Komma getrennt, wert = Name der Liste, üblich ist "Einkaufsliste"
            liste_lesen, liste_leeren: wert = Name der Liste
            merken: text = was das Handy sich merken soll; erinnern: text = Stichwort; vergessen: text = Stichwort
        """.trimIndent() + eigene.joinToString("") { "\n${it.first}: ${it.second}. text = freie Angabe" } +
            "\n\nNicht benutzte Felder bleiben leer. Du siehst weder Kalender noch andere Daten des Handys. Geht etwas nicht, sag das in antwort."
        val jetzt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("EEEE, d.M.yyyy, HH:mm", Locale.GERMAN))
        return MessageCreateParams.builder()
            .model(modell.kennung).maxTokens(4000L).system(system)
            // Lehnt der Sicherheitsfilter fälschlich ab, übernimmt automatisch ein anderes Claude-Modell. Haiku kennt das nicht.
            .apply { if (modell != CloudModell.HAIKU) addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01).fallbacksDefault() }
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).format(BetaJsonOutputFormat.builder().schema(schema).build()).build())
            .addUserMessage("Jetzt: $jetzt\nSatz: $satz").build()
    }
}
