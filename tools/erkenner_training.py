"""Trainiert den winzigen Befehlserkenner (Zeichen- und Wort-Schnipsel + lineares Modell).
Ergebnis: app/src/main/assets/erkenner.bin. Die Testsätze in testsaetze.tsv kommen im Training nicht vor.
Aufruf: pip install scikit-learn numpy && python3 tools/erkenner_training.py"""
import itertools, pathlib, random, struct
import numpy as np
from scipy.sparse import csr_matrix
from sklearn.linear_model import LogisticRegression

HIER = pathlib.Path(__file__).parent
BITS = 14; N = 1 << BITS
random.seed(1)
DAUER = "zehn minuten|fünf minuten|eine minute|zwei stunden|eine halbe stunde|dreißig sekunden|eine viertelstunde|drei minuten|anderthalb stunden|45 minuten|eine stunde|zwanzig minuten|acht minuten|eine stunde und zehn minuten|zwölf minuten".split("|")
UHR = "sieben uhr|halb acht|viertel vor neun|acht uhr dreißig|sechs|fünf uhr|7:15|zehn nach sechs|neun uhr|viertel nach fünf|elf|halb sieben|13 uhr|20 uhr|fünf uhr zehn|sechs uhr fünfundvierzig".split("|")
TAG = "morgen|heute|übermorgen|am montag|am dienstag|am mittwoch|am donnerstag|am freitag|am samstag|am sonntag|am dritten märz|am 12. mai|heute abend|morgen früh|nächste woche montag|nächsten dienstag".split("|")
TITEL = "zahnarzt|friseur|essen mit anna|meeting|sport|geburtstag von papa|müll rausbringen|arzttermin|kino mit tom|elternabend|auto zur werkstatt|telefonat mit dem chef|treffen mit jonas|training|konzert".split("|")
APP = "spotify|whatsapp|youtube|instagram|den browser|die kamera|chrome|gmail|den kalender|die einstellungen|den taschenrechner|telegram|signal|netflix|die galerie|maps|die notizen|den play store|tiktok|die banking app|discord|die fotos|amazon|ebay|paypal|die wetter app".split("|")
ORT = "nach hause|nach hamburg|zum bahnhof|zur arbeit|zum flughafen|zur hauptstraße 12|nach köln|zum nächsten supermarkt|zur tankstelle|zu ikea|zur apotheke|zum arzt|nach münchen|zur schule|zum stadion".split("|")
ZAHL = "zwanzig|dreißig|50|siebzig|hundert|zehn|80|vierzig|fünfundzwanzig|100".split("|")
B = {
"timer": (dict(d=DAUER, x="nudeln|eier|pizza|wäsche|tee|kuchen".split("|")), """timer {d}|timer auf {d}|stell einen timer auf {d}|stelle einen timer für {d}|stell mir einen timer auf {d}|starte einen timer von {d}|mach einen timer {d}|timer für {d}|setz einen timer auf {d}|timer {d} für die {x}|stell einen timer für die {x} auf {d}|sag mir in {d} bescheid|gib mir in {d} bescheid|sag in {d} bescheid|erinnere mich in {d}|erinner mich in {d} an die {x}|erinnere mich in {d} an den {x}|zähl {d} runter|zähle {d} herunter|countdown {d}|countdown von {d}|stopp mir {d}|kurzzeitwecker {d}|weck mich in {d}|klingel in {d}|ich brauche einen timer für {d}|{d} timer|{d} countdown|lass {d} laufen|eieruhr auf {d}|melde dich in {d}|in {d} klingeln|kannst du einen timer auf {d} stellen"""),
"wecker": (dict(u=UHR, t="morgen|morgen früh|heute|heute abend".split("|")), """weck mich um {u}|wecke mich um {u}|weck mich {t} um {u}|wecke mich {t} um {u}|stell den wecker auf {u}|stell einen wecker auf {u}|stelle einen wecker für {u}|stell mir einen wecker {t} um {u}|wecker auf {u}|wecker um {u}|wecker {t} um {u}|wecker für {u}|wecker {u}|ich muss um {u} aufstehen|ich muss {t} um {u} aufstehen|ich will um {u} aufstehen|ich möchte {t} um {u} geweckt werden|ich muss {t} um {u} raus|ich muss {t} um {u} wach sein|kannst du mich um {u} wecken|kannst du mich {t} um {u} wecken|bitte um {u} wecken|{t} um {u} wecken|alarm auf {u}|stell den alarm auf {u}|mach mich um {u} wach|lass mich um {u} aufwachen"""),
"termin_neu": (dict(t=TAG, u=UHR, x=TITEL), """trag {t} um {u} {x} ein|trage {t} um {u} {x} ein|trag für {t} um {u} {x} ein|trag mir {t} {x} ein|neuer termin {t} um {u} {x}|neuer termin {x} {t} um {u}|termin {t} um {u} {x}|mach einen termin {t} um {u} {x}|erstelle einen termin {t} um {u} {x}|leg einen termin an {t} um {u} {x}|{t} um {u} {x} in den kalender|{t} um {u} {x} eintragen|{x} {t} um {u} eintragen|schreib {x} {t} um {u} in den kalender|schreib mir {t} um {u} {x} in den kalender|ich habe {t} um {u} {x} trag das ein|{t} habe ich {x} trag das ein|{t} ist {x} schreib das auf|notier {t} um {u} {x}|notiere {t} {x}|erinnere mich {t} um {u} an {x}|erinnere mich {t} an {x}|kalendereintrag {t} um {u} {x}|speicher den termin {x} {t} um {u}|plane {t} um {u} {x} ein|setz {x} {t} um {u} in den kalender"""),
"termine_lesen": (dict(t=TAG), """was steht {t} an|was steht {t} im kalender|welche termine habe ich {t}|welche termine hab ich {t}|was für termine habe ich {t}|habe ich {t} termine|hab ich {t} einen termin|habe ich {t} etwas vor|hab ich {t} was vor|was habe ich {t} vor|was hab ich {t} geplant|was ist {t} geplant|lies meine termine {t} vor|lies mir die termine für {t} vor|lies den kalender {t} vor|zeig mir meine termine {t}|meine termine {t}|termine {t}|was mache ich {t} alles|was liegt {t} an|wie sieht mein {t} aus|wie sieht mein kalender {t} aus|bin ich {t} verplant|bin ich {t} frei|habe ich {t} zeit|wann ist mein nächster termin|was kommt {t} auf mich zu|sag mir meine termine {t}|muss ich {t} irgendwo hin"""),
"app_oeffnen": (dict(a=APP), """öffne {a}|öffne mal {a}|öffne bitte {a}|starte {a}|start {a}|mach {a} auf|mach mal {a} auf|mach mir {a} auf|geh auf {a}|geh in {a}|zeig mir {a}|zeig {a}|ich möchte {a} öffnen|ich will {a}|ich brauche {a}|ich möchte zu {a}|ich will in {a}|ich möchte in {a}|wechsel zu {a}|ruf {a} auf|kannst du {a} öffnen|kannst du {a} starten|{a} öffnen|{a} starten|{a} aufmachen|bring mich in {a}|spring zu {a}"""),
"lampe:an": (dict(l="taschenlampe|lampe|licht|handylicht|das licht|die taschenlampe|die lampe".split("|")), """{l} an|{l} ein|{l} bitte an|mach {l} an|mach mal {l} an|schalte {l} ein|schalt {l} an|mach {l} am handy an|{l} anmachen|{l} einschalten|ich brauche {l}|ich brauche licht|es ist dunkel|es ist zu dunkel|mach hell|mach es hell|mach mal heller hier ich sehe nichts|ich kann nichts sehen|ich sehe nichts|ich sehe hier nichts|leuchte mal|leuchte mir|hier ist es stockdunkel|gib mir licht"""),
"lampe:aus": (dict(l="taschenlampe|lampe|licht|handylicht|das licht|die taschenlampe|die lampe".split("|")), """{l} aus|{l} bitte aus|{l} wieder aus|mach {l} aus|mach {l} wieder aus|schalte {l} aus|schalt {l} ab|{l} ausmachen|{l} ausschalten|{l} kann aus|{l} kann wieder aus|es ist zu hell|mach dunkel|hör auf zu leuchten|ich brauche {l} nicht mehr|kein licht mehr"""),
"lautstaerke:lauter": (dict(e="|etwas |ein bisschen |viel |noch ".split("|")), """{e}lauter|mach {e}lauter|mach es {e}lauter|mach das {e}lauter|mach die musik {e}lauter|dreh {e}lauter|dreh auf|stell {e}lauter|kannst du {e}lauter machen|bitte {e}lauter|lautstärke hoch|lautstärke rauf|lautstärke erhöhen|ton lauter|erhöhe die lautstärke|ich höre nichts|ich höre dich kaum|ich höre das nicht|das ist zu leise|zu leise|es ist viel zu leise|ich kann nichts hören"""),
"lautstaerke:leiser": (dict(e="|etwas |ein bisschen |viel |noch ".split("|")), """{e}leiser|mach {e}leiser|mach es {e}leiser|mach das {e}leiser|mach die musik {e}leiser|dreh {e}leiser|dreh runter|stell {e}leiser|kannst du {e}leiser machen|bitte {e}leiser|lautstärke runter|lautstärke verringern|ton leiser|verringere die lautstärke|das ist zu laut|zu laut|es ist viel zu laut|nicht so laut"""),
"lautstaerke:stumm": (dict(h="das handy|den ton|die lautstärke|es|alles|das telefon|die musik".split("|")), """stumm|mach {h} stumm|stell {h} stumm|schalte {h} stumm|schalt {h} stumm|{h} stumm|{h} stummschalten|auf stumm|stell auf stumm|schalte auf stumm|ton aus|mach den ton aus|ton ganz aus|lautstärke auf null|kein ton mehr|lautlos|mach lautlos|stell das handy auf lautlos"""),
"lautstaerke:%": (dict(z=ZAHL), """lautstärke {z}|lautstärke {z} prozent|lautstärke auf {z}|lautstärke auf {z} prozent|stell die lautstärke auf {z} prozent|stelle die lautstärke auf {z}|mach die lautstärke auf {z} prozent|ton auf {z} prozent|setz die lautstärke auf {z} prozent|dreh die lautstärke auf {z} prozent|{z} prozent lautstärke|auf {z} prozent lautstärke stellen|musik auf {z} prozent"""),
"musik:start": (dict(), """musik|musik an|musik ein|musik starten|musik abspielen|spiel musik|spiele musik|spiel musik ab|spiel etwas musik|spiel ein bisschen musik|mach musik an|mach mal musik an|mach die musik an|starte die musik|starte musik|spiel was|spiel weiter|musik weiter|lass die musik weiterlaufen|musik fortsetzen|ich will musik hören|ich möchte musik hören|play|wiedergabe starten|setz die musik fort|schalte musik ein"""),
"musik:pause": (dict(), """musik aus|musik stopp|musik pause|musik anhalten|musik pausieren|stopp musik|stoppe die musik|stopp mal die musik|pausiere die musik|halt die musik an|halte die musik an|mach die musik aus|mach musik aus|mach mal die musik aus|pause|pausieren|halt das lied an|stopp das lied|lied anhalten|wiedergabe stoppen|wiedergabe anhalten|schalte die musik aus|beende die musik|hör auf musik zu spielen|keine musik mehr"""),
"musik:weiter": (dict(), """nächstes lied|nächster song|nächster titel|das nächste lied|spiel das nächste lied|nächstes lied bitte|überspring das lied|überspringe das lied|lied überspringen|überspring den song|überspringen|skip|mach das nächste lied|ein lied weiter|geh ein lied weiter|spring zum nächsten lied|anderes lied|spiel ein anderes lied|ich mag das lied nicht|das lied ist doof weiter|dieses lied nicht|nächstes stück|einen titel weiter"""),
"musik:zurück": (dict(), """voriges lied|vorheriges lied|letztes lied|das letzte lied|das vorherige lied|spiel das vorherige lied|spiel das letzte lied nochmal|lied zurück|ein lied zurück|geh ein lied zurück|vorheriger song|vorheriger titel|einen titel zurück|spiel das lied von eben|das lied von vorhin nochmal|nochmal das lied davor|zurück zum letzten lied|spring zum vorherigen lied|nochmal das vorige lied"""),
"navigation": (dict(o=ORT), """navigiere {o}|navigiere mich {o}|navigier {o}|navigation {o}|route {o}|starte die navigation {o}|bring mich {o}|fahr mich {o}|führ mich {o}|wie komme ich {o}|wie komm ich {o}|wie fahre ich {o}|weg {o}|zeig mir den weg {o}|ich will {o}|ich möchte {o}|ich will {o} fahren|ich möchte {o} fahren|ich muss {o}|ich muss {o} fahren|berechne die route {o}|zeig mir die route {o}|leite mich {o}|lotse mich {o}"""),
}
HILFE = """wie alt ist {p}|wer ist {p}|was ist {p}|wer war {p}|was bedeutet {p}|erklär mir {p}|erkläre {p}|erzähl mir etwas über {p}|warum gibt es {p}|wie funktioniert {p}|wann wurde {p} erfunden|wer hat {p} erfunden|wo liegt {p}|wie groß ist {p}|wie viel kostet {p}|wie schreibt man {p}|was weißt du über {p}|suche nach {p}|such im internet nach {p}|google {p}|kauf mir {p}|bestelle {p}|bestell {p}|verkaufe {p}|lösche {p}|lösch alle {p}|schreib einen text über {p}|schreib ein gedicht über {p}|übersetze {p} ins englische|was heißt {p} auf spanisch|empfiehl mir {p}|finde {p}|was hältst du von {p}|ist {p} gefährlich|vergleiche {p} mit {q}|unterschied zwischen {p} und {q}|wie macht man {p}|rezept für {p}|ruf {m} an|rufe {m} an|anruf an {m}|telefonier mit {m}|schreib {m} dass ich später komme|schreibe {m} eine nachricht|schick {m} eine nachricht|sag {m} dass ich komme|schreib eine mail an {m}|schick eine email an {m}|sende {m} ein foto|lies meine nachrichten vor|lies meine mails vor|antworte {m}|was hat {m} geschrieben|wann hat {m} geburtstag"""
P = "die erde|der mond|albert einstein|die taschenlampe|der wecker|musik|ein timer|der kalender|die hauptstadt von frankreich|der eiffelturm|schwerkraft|ein schwarzes loch|die relativitätstheorie|kaffee|ein auto|neue schuhe|einen pizzateig|eine pizza|die fotos|meine bilder|alle kontakte|deutschland|das wetter|die navigation|goethe|das licht|der lautsprecher|eine app|blumen|bitcoin|ein hund|fußball|die zeit|angela merkel|der zweite weltkrieg|guten tag|spaghetti|youtube|whatsapp|lautstärke|ein termin".split("|")
M = "mama|papa|anna|tom|meinen chef|meine schwester|lisa|den arzt|oma|jonas|frau schmidt".split("|")
FREI = """erzähl einen witz|erzähl mir eine geschichte|wie wird das wetter|wie wird das wetter morgen in berlin|regnet es heute|wie warm ist es|brauche ich einen regenschirm|wie spät ist es|wieviel uhr ist es|welcher tag ist heute|was ist zwei plus zwei|rechne 15 mal 12|wieviel sind 20 prozent von 80|was kann ich heute kochen|was soll ich anziehen|wie geht es dir|wer bist du|was kannst du|danke|hallo|guten morgen|gute nacht|ich bin müde|mir ist langweilig|ich habe hunger|mach mir ein sandwich|wer hat gestern gewonnen|wie steht es im spiel|was läuft heute im fernsehen|gibt es neuigkeiten|was gibt es neues|lies mir die nachrichten vor|schalte das wlan aus|mach bluetooth an|flugmodus an|mach ein foto|mach einen screenshot|nimm ein video auf|schalte das handy aus|starte das handy neu|wie voll ist der akku|sperr das handy|mach die heizung an|mach die heizung wärmer|stell die waschmaschine an|öffne die haustür|mach das fenster zu|mach die tür auf|schließ alle apps|installiere spotify|lösche whatsapp|deinstalliere die app|lösche den termin morgen|lösch den wecker|lösche alle termine|verschiebe den termin auf freitag|sag den termin ab|wecker aus|wecker löschen|stopp den timer|timer abbrechen|wie lange läuft der timer noch|wann klingelt der wecker|überweise fünfzig euro an tom|bezahl die rechnung|buche einen flug nach rom|buch mir ein hotel in wien|reserviere einen tisch für zwei|wie viele einwohner hat hamburg|wie weit ist es nach köln|wie lange dauert die fahrt nach berlin|wo bin ich|wo ist mein handy|wie heißt dieses lied|wer singt das lied|welches lied ist das|wie ist der text von dem lied|spiel schach mit mir|spiel ein spiel mit mir|spiel ein quiz|was ist lauter ein flugzeug oder ein zug|wie hell ist die sonne|wie laut ist ein konzert|warum ist es nachts dunkel|warum ist der himmel blau|hilf mir bei den hausaufgaben|fass den artikel zusammen|schreib eine bewerbung|schreib mir eine einkaufsliste|setz milch auf die einkaufsliste|merk dir dass ich allergisch bin|sing ein lied|sag was nettes|ich gehe jetzt schlafen|ich fahre morgen in den urlaub|das war gestern ein schöner abend|ich habe um acht gegessen|wir waren im kino|das ist mir egal|vergiss es|ich weiß nicht|kannst du mir helfen|kannst du das wiederholen|wie bitte|mach das nochmal|mach weiter|öffne den brief und lies ihn vor|starte den motor|was machst du heute|was machen wir morgen|ruf ein taxi|ruf die polizei|bestell mir ein taxi zum flughafen""".split("|")
UNDS = [("mach das licht an", "öffne spotify"), ("stell einen timer auf zehn minuten", "spiel musik"), ("weck mich um sieben", "mach die musik aus"), ("mach lauter", "nächstes lied"), ("öffne die kamera", "mach das licht an"), ("trag morgen um acht sport ein", "weck mich um sieben"), ("navigiere nach hause", "mach musik an"), ("mach die lampe aus", "stell den wecker auf sechs"), ("mach die musik leiser", "ruf mama an"), ("was steht morgen an", "wie wird das wetter")]

def fuell(v, sl, n):
    ks = [k for k in sl if "{" + k + "}" in v]
    if not ks: return [v]
    alle = list(itertools.product(*[sl[k] for k in ks])) if np.prod([len(sl[k]) for k in ks]) < 5000 else [tuple(random.choice(sl[k]) for k in ks) for _ in range(n)]
    return [v.format(**dict(zip(ks, a))) for a in random.sample(alle, min(n, len(alle)))]

def fnv(b):
    h = 0x811C9DC5
    for c in b: h = ((h ^ c) * 0x01000193) & 0xFFFFFFFF
    return h

def merkmale(t):
    w = t.split(); m = {"w" + x for x in w} | {"b" + a + " " + b for a, b in zip(w, w[1:])} | {"a" + " ".join(w[:2]), "e" + w[-1]}
    for x in w:
        y = "<" + x + ">"
        for n in (3, 4): m |= {"c" + y[i:i+n] for i in range(len(y) - n + 1)}
    return sorted({fnv(x.encode()) & (N - 1) for x in m})

def matrix(S):
    z, s, d = [], [], []
    for i, t in enumerate(S):
        f = merkmale(t); z += [i] * len(f); s += f; d += [1 / len(f) ** .5] * len(f)
    return csr_matrix((d, (z, s)), shape=(len(S), N), dtype=np.float32)

if __name__ == "__main__":
    test = [l.split("\t") for l in (HIER / "testsaetze.tsv").read_text().strip("\n").split("\n")]
    verboten = {t[0] for t in test}
    X, Y = [], []
    for k, (sl, vs) in B.items():
        vs = vs.split("|") if k.startswith("musik") else vs.split("|")
        for v in vs:
            for t in fuell(v, sl, max(12, 700 // len(vs))): X.append(" ".join(t.split())); Y.append(k)
    for v in HILFE.split("|"):
        for t in fuell(v, dict(p=P, q=P, m=M), 22): X.append(t); Y.append("hilfe")
    for t in FREI: X += [t] * 4; Y += ["hilfe"] * 4
    for a, b in UNDS:
        for t in (a + " und " + b, a + " und dann " + b, b + " und " + a): X += [t] * 3; Y += ["hilfe"] * 3
    p = [(x, y) for x, y in zip(X, Y) if x not in verboten]; X, Y = zip(*p)
    print(len(X), "Trainingssätze,", len(p) - len(X), "ausgeschlossen")
    m = LogisticRegression(C=30, max_iter=400, class_weight="balanced").fit(matrix(X), Y)
    kl = list(m.classes_); W = m.coef_; sk = np.abs(W).max() / 127; Q = np.round(W / sk).astype(np.int8)
    def rate(t):
        f = merkmale(t); z = (Q[:, f].sum(1) * sk) / len(f) ** .5 + m.intercept_; e = np.exp(z - z.max()); e /= e.sum(); return kl[e.argmax()], e.max()
    for grenze in (0, .5, .6, .7, .8):
        r = g = f = 0
        for t in test:
            k, s = rate(t[0]); soll = t[1] + (":" + ("%" if t[4].isdigit() else t[4]) if t[4] else "")
            if s < grenze: k = "hilfe"
            if k == soll: r += 1
            elif k == "hilfe": g += 1
            else: f += 1; grenze in (0, .6) and print("   falsch:", t[0], "->", k, round(s, 2))
        print(f"Grenze {grenze}: {r} richtig, {g} weitergegeben, {f} falsch von {len(test)}")
    with open(HIER.parent / "app/src/main/assets/erkenner.bin", "wb") as d:
        d.write(struct.pack(">iif", len(kl), BITS, sk))
        for i, k in enumerate(kl): b = k.encode(); d.write(struct.pack(">Hf", len(b), m.intercept_[i])[:2] + b + struct.pack(">f", m.intercept_[i]))
        d.write(Q.tobytes())
