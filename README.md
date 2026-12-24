# Simple-Agent

Deutscher Sprachassistent für Android mit Weckwort. Hört, versteht und spricht auf dem Handy selbst.
Jeder Zugriff wird einzeln freigegeben.

## Installieren

1. Unter [Releases](https://github.com/1Ash1Ash/Simple-Agent/releases/latest) `Simple-Agent.apk` laden und öffnen (Android 8 oder neuer, 64-Bit-ARM).
2. **Zugriffe**: freigeben, was der Assistent darf. Am Anfang ist alles aus.
3. **System**: „Über anderen Apps anzeigen“ erlauben, sonst kann er aus dem Hintergrund nichts öffnen.
4. **Start**: Zuhören einschalten und „Computer, Timer auf zehn Minuten“ sagen.

Neue Versionen installiert die App selbst: **System → Nach Updates suchen**.

## Wie ein Satz verarbeitet wird

1. Eigene Befehle, die du in der App angelegt hast
2. Feste Regeln für Standardsätze
3. Winziger Befehlserkenner (280 KB)
4. Nur wenn der nicht sicher ist, der Helfer deiner Wahl: Qwen3.5 2B auf dem Handy, Claude in der Cloud oder keiner

Was auch immer ein Modell vorschlägt, die Freigabe prüft an einer einzigen Stelle: `kern/Gehirn.kt`.

| Stufe | Bedeutung |
|---|---|
| Aus | passiert nie |
| Fragen | jedes Mal Rückfrage, Ja oder Nein per Stimme oder Knopf; keine Antwort heißt Nein |
| Erlaubt | läuft sofort |

## Weckwort

Entweder ein Wort eintippen oder unter **KI → Weckwort** ein eigenes [openWakeWord](https://github.com/dscripka/openWakeWord)-Modell (`.onnx`) auswählen.

## Stimme und Diktat für andere Apps

Unter **System**: Die Stimme lässt sich als Android-Sprachausgabe wählen, das Diktat als Tastatur.
Eine feste System-Spracherkennung gibt es auch, aber nicht jeder Hersteller zeigt die Auswahl dafür an.

## Eigene Apps anbinden

Siehe [docs/EIGENE_APPS.md](docs/EIGENE_APPS.md).

## Was das Handy verlässt

Nichts, außer du willst es: der erkannte Satz bei „Cloud-KI“, deine eingetragenen Web-Aufrufe,
und Downloads für Modell und Updates. Ton wird nie gespeichert oder verschickt.

## Grenzen

- Nach einem Neustart des Handys muss man das Zuhören einmal von Hand einschalten. Android verbietet den Mikrofon-Start im Hintergrund.
- Dauerndes Zuhören kostet Akku.
- Jeder in Hörweite kann den Assistenten benutzen, auch „Ja“ sagen. Heikles besser auf „Fragen“ oder „Aus“ lassen.

## Selbst bauen

```sh
tools/hole_modelle.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Auf GitHub baut jeder Push auf den Hauptzweig ein Release. Dafür braucht das Repo zwei Secrets:
`KEYSTORE_BASE64` und `KEYSTORE_PASSWORT`. **Den Schlüssel gut aufheben:** Ohne ihn lassen sich installierte Apps nicht mehr aktualisieren.

## Fremde Bestandteile

llama.cpp (MIT), sherpa-onnx (Apache 2.0), ONNX Runtime (MIT), espeak-ng (GPL 3), openWakeWord-Grundmodelle (Apache 2.0),
Stimme Thorsten (CC0), Silero VAD (MIT), Qwen3.5 (Apache 2.0),
Spracherkennung Kroko-ASR ([eigene Lizenz](https://huggingface.co/Banafo/Kroko-ASR)).
Wegen espeak-ng gilt für die fertige APK die GPL 3.
