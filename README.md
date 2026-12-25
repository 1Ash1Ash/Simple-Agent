# Simple-Agent

Deutscher Sprachassistent für Android mit Weckwort. Hört, versteht und spricht auf dem Handy selbst.
Jeder Zugriff wird einzeln freigegeben.

## Installieren

1. Unter [Releases](https://github.com/1Ash1Ash/Simple-Agent/releases/latest) `Simple-Agent.apk` laden und öffnen (Android 8 oder neuer, 64-Bit-ARM).
2. **Zugriffe**: freigeben, was der Assistent darf. Am Anfang ist alles aus.
3. **System**: „Über anderen Apps anzeigen“ erlauben, sonst kann er aus dem Hintergrund nichts öffnen.
4. **Start**: Zuhören einschalten und „Computer, Timer auf zehn Minuten“ sagen.

Neue Versionen installiert die App selbst: **System → Nach Updates suchen**. Einmal am Tag sieht sie beim Öffnen auch von allein nach (abschaltbar).
Vorab-Versionen gibt es über den Schalter **Beta-Versionen** daneben. Ohne ihn kommen nur fertige Versionen.

## Was er kann

| | Beispiele |
|---|---|
| Ohne Freigabe, ohne Internet | „Wie spät ist es?“, „Wie viele Tage bis Weihnachten?“, „Wie voll ist mein Akku?“, „Was ist 20 Prozent von 80?“ |
| Wecker und Timer | „Timer auf zehn Minuten“, „Weck mich morgen um halb sieben“, „Timer stoppen“, „Zeig meine Wecker“ |
| Kalender | „Was steht morgen an?“, „Trag Freitag um 15 Uhr Zahnarzt ein“ |
| Apps und Gerät | „Öffne Spotify“, „Öffne WLAN“, „Taschenlampe an“, „Lauter“, „Nächstes Lied“, „Navigiere nach Köln“ |
| Musik | „Spiel Bohemian Rhapsody von Queen“, „Spiel meine Lieblingssongs“ (Spotify), „Spiel Playlist Sommer“ (Link unter **Befehle** eintragen), „Weiter“ |
| Anrufen und schreiben | „Ruf Mama an“, „Schreib Mama, dass ich später komme“, „Schreib Tom per WhatsApp, dass das Essen fertig ist“. Immer mit Rückfrage; in WhatsApp tippst du selbst auf Senden |
| Benachrichtigungen | „Lies meine Nachrichten vor“, nur von Apps, die du unter **System** einschaltest |
| Listen und Gedächtnis | „Setz Milch und Eier auf die Einkaufsliste“, „Merk dir, mein Fahrrad steht im Keller“, „Wo steht mein Fahrrad?“ |
| Wetter (Internet) | „Regnet es morgen?“, „Wetter in Hamburg am Samstag“ |

Mehreres in einem Satz geht auch: „Mach das Licht an und öffne Spotify“. Fehlt etwas, fragt er nach („Wie lange soll der Timer laufen?“).

Mehrere Fragen hintereinander gehen auch: Jede rutscht in die Liste, die nächste wird sofort aufgenommen. Der Verlauf zeigt, wer geantwortet hat
(feste Regel, schnelles Modell, Handy oder Cloud), und bleibt nach einem Neustart erhalten.

**Text** liest dir Texte vor und schreibt auf, was du diktierst. **System → Sicherung** nimmt alle Daten der App mit auf ein anderes Handy.

**Befehle → Routinen** führt einen Satz zu einer Uhrzeit von allein aus, zum Beispiel jeden Morgen das Wetter.

## Rufen

- Weckwort „Computer“, wenn das Zuhören an ist
- **Einmal sprechen** in der App, das Widget auf dem Startbildschirm, die Kachel in den Schnelleinstellungen oder langer Druck auf das App-Symbol
- Als „Digitaler Assistent“ des Handys (**System → Assistent wählen**) mit der Assistenten-Geste

## Wie ein Satz verarbeitet wird

1. Eigene Befehle, die du in der App angelegt hast
2. Feste Regeln für Standardsätze
3. Winziger Befehlserkenner (280 KB)
4. Nur wenn der nicht sicher ist, der Helfer deiner Wahl: Qwen3.5 auf dem Handy (0,8B oder 2B), Claude in der Cloud oder keiner

Was auch immer ein Modell vorschlägt, die Freigabe prüft an einer einzigen Stelle: `kern/Gehirn.kt`.

| Stufe | Bedeutung |
|---|---|
| Aus | passiert nie |
| Fragen | jedes Mal Rückfrage, per Stimme oder Knopf (am sichersten „Einverstanden“ oder „Nein, bitte nicht“); keine Antwort heißt Nein |
| Erlaubt | läuft sofort |

## Weckwort

Voreingestellt ist „Computer“, jedes andere Wort geht auch und gilt sofort. Dafür, und für ein einzelnes „Nein“, ist ein kleines selbst trainiertes Modell eingebaut
(`tools/weckwort_training`). Du kannst ein anderes Wort eintippen oder unter **KI → Weckwort** eine Datei auswählen:

- openWakeWord und LiveKit: `.onnx` oder `.tflite`
- microWakeWord: `.tflite`, am besten zusammen mit der `.json`

Picovoice (`.ppn`) und Snowboy (`.pmdl`, `.umdl`) gehen nicht, diese Formate sind verschlossen.

Mit **System → Bei ausgeschaltetem Bildschirm zuhören** bestimmst du, ob das Mikrofon auch dann an bleibt.

Klingt „Computer“ undeutlich, etwa bei Lärm, erscheint „Meintest du mich?“. Dann zählen nur Befehle, die ohne KI eindeutig sind.

Ein verbundenes Headset wird automatisch benutzt (**System → Mikrofon**). Über Bluetooth nur, solange keine Musik läuft, sonst klänge sie wie am Telefon.

## Gesprochene Antworten

Unter **KI** stellst du ein, was gesprochen wird: alles, weniger oder nur Nötiges. Statt der übrigen Antworten kommt ein kurzer Ton, der sich abschalten lässt.
Fehler, Rückfragen und Auskünfte werden immer gesprochen.

## Stimme und Diktat für andere Apps

Unter **System**: Die Stimme lässt sich als Android-Sprachausgabe wählen, das Diktat als Tastatur.
Eine feste System-Spracherkennung gibt es auch, aber nicht jeder Hersteller zeigt die Auswahl dafür an.

## Eigene Apps anbinden

Siehe [docs/EIGENE_APPS.md](docs/EIGENE_APPS.md).

## Was das Handy verlässt

Nichts, außer du willst es: der erkannte Satz bei „Cloud-KI“, deine eingetragenen Web-Aufrufe,
der Ortsname bei einer Wetterfrage (OpenStreetMap, danach die Koordinaten an Bright Sky), und Downloads für Modell und Updates.
Ist „Cloud-KI“ erlaubt und eingeschaltet, baut schon das Weckwort die Verbindung zu Anthropic auf, noch ohne deinen Satz.
Die tägliche Suche nach Updates fragt GitHub. Ton wird nie gespeichert oder verschickt.

## Grenzen

- Nach einem Neustart des Handys muss man das Zuhören einmal von Hand einschalten. Android verbietet den Mikrofon-Start im Hintergrund. War es vorher an, erinnert dich eine Benachrichtigung.
- Dauerndes Zuhören kostet Akku.
- Jeder in Hörweite kann den Assistenten benutzen, auch „Ja“ sagen. Heikles besser auf „Fragen“ oder „Aus“ lassen.

## Selbst bauen

```sh
tools/hole_modelle.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Auf GitHub baut jeder Push auf den Hauptzweig ein Release. Steht in der Datei `KANAL` das Wort `beta`, wird es eine Vorab-Version, bei `stabil` eine fertige. Dafür braucht das Repo zwei Secrets:
`KEYSTORE_BASE64` und `KEYSTORE_PASSWORT`. **Den Schlüssel gut aufheben:** Ohne ihn lassen sich installierte Apps nicht mehr aktualisieren.

## Fremde Bestandteile

llama.cpp (MIT), sherpa-onnx (Apache 2.0), ONNX Runtime (MIT), espeak-ng (GPL 3), openWakeWord-Grundmodelle (Apache 2.0),
Stimme Thorsten (CC0), Stimmen Supertonic 3 (MIT und OpenRAIL-M), Diktat Parakeet TDT 0.6B v3 von NVIDIA (CC BY 4.0), Commons Compress (Apache 2.0), Schriften Rajdhani und Share Tech Mono (SIL OFL 1.1), Silero VAD (MIT), Qwen3.5 (Apache 2.0), LiteRT (Apache 2.0), pymicro-features (Apache 2.0),
Spracherkennung Kroko-ASR ([eigene Lizenz](https://huggingface.co/Banafo/Kroko-ASR)).
Wetter: Deutscher Wetterdienst über Bright Sky. Ortssuche: © OpenStreetMap-Mitwirkende (ODbL).
Wegen espeak-ng gilt für die fertige APK die GPL 3.
