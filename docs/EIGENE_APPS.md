# Eigene Apps per Sprache steuern

Deine App meldet ihre Befehle im Manifest an. Simple-Agent findet sie von selbst und zeigt sie unter
**Zugriffe → Deine eigenen Apps** mit eigenem Schalter (Aus / Fragen / Erlaubt). Zu Beginn ist er aus.

Drei Teile, zum Beispiel für eine Trink-App:

**1. `res/values/befehle.xml`**: je Zeile `name | Beschreibung | Satz | weiterer Satz …`

```xml
<resources>
    <string-array name="simple_agent_befehle">
        <item>wasser | Wasser eintragen | trage * wasser ein | ich habe * wasser getrunken</item>
        <item>stand | Tagesstand vorlesen | wie viel habe ich getrunken</item>
    </string-array>
</resources>
```

`*` steht für freien Text, höchstens einmal pro Satz. Namen: nur `a-z`, `0-9`, `_`.

**2. `AndroidManifest.xml`**

```xml
<receiver
    android:name=".SprachBefehle"
    android:exported="true"
    android:permission="de.simpleagent.STEUERN">
    <intent-filter><action android:name="de.simpleagent.BEFEHL" /></intent-filter>
    <meta-data android:name="de.simpleagent.BEFEHL" android:resource="@array/simple_agent_befehle" />
</receiver>
```

Die Zeile `android:permission` ist Pflicht. Sie sorgt dafür, dass nur Simple-Agent deine App steuern kann.
Fehlt sie, wird die App nicht angezeigt.

**3. Der Empfänger**

```kotlin
class SprachBefehle : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        resultData = when (i.getStringExtra("befehl")) {
            "wasser" -> "${i.getStringExtra("text")} Wasser eingetragen."   // wird vorgelesen
            "stand" -> "Heute 1,5 Liter."
            else -> "Das kenne ich nicht."
        }
    }
}
```

`onReceive` hat rund 10 Sekunden Zeit. Für Längeres `goAsync()` oder einen WorkManager-Job starten und sofort antworten.

## Tipps

- Der Schalter gilt für Paketname **und** Signatur. Baust du mit einem anderen Schlüssel, musst du neu freigeben.
- Installiere Simple-Agent vor deiner App. Sonst kennt Android das Recht `de.simpleagent.STEUERN` noch nicht.
- Lässt du eine KI programmieren, gib ihr einfach diese Datei: „Binde meine App nach docs/EIGENE_APPS.md an.“
- Ist die Cloud-KI an, bekommt sie Namen und Beschreibung freigegebener Befehle und kann sie auch bei freien Sätzen vorschlagen.
