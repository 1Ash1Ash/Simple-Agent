"""Misst ein Modell gegen testsaetze.tsv. Braucht einen laufenden llama-server.
Aufruf: python3 modell_test.py http://127.0.0.1:8080 [qwen|gemma]"""
import json, sys, time, pathlib, urllib.request as u
A = pathlib.Path(__file__).parent.parent / "app/src/main/assets"
url, art = sys.argv[1], (sys.argv + ["qwen"])[2]
prompt, gram = (A/"prompt.txt").read_text().strip(), (A/"befehl.gbnf").read_text()
b = (A/"beispiele.txt").read_text().strip().split("\n")
def bau(satz):
    if art == "qwen":
        z = lambda r, t: f"<|im_start|>{r}\n{t}<|im_end|>\n"
        k = "<think>\n\n</think>\n\n"
        s = z("system", prompt) + "".join(z("user", b[i]) + z("assistant", k + b[i+1]) for i in range(0, len(b), 2))
        return s + z("user", satz) + "<|im_start|>assistant\n" + k
    z = lambda r, t: f"<start_of_turn>{r}\n{t}<end_of_turn>\n"
    s = "".join(z("user", (prompt + "\n\n" if i == 0 else "") + b[i]) + z("model", b[i+1]) for i in range(0, len(b), 2))
    return s + z("user", satz) + "<start_of_turn>model\n"
ok = akt = falsch_getan = n = 0; t0 = time.time()
for l in (pathlib.Path(__file__).parent/"testsaetze.tsv").read_text().strip("\n").split("\n"):
    satz, a, zeit, text, wert = (l.split("\t") + [""]*5)[:5]
    r = u.Request(url + "/completion", json.dumps(dict(prompt=bau(satz), grammar=gram, temperature=0, n_predict=120, cache_prompt=True)).encode(), {"Content-Type": "application/json"})
    c = json.load(u.urlopen(r))["content"]
    try: d = json.loads(c)
    except Exception: d = dict(aktion="?", zeit="", text="", wert="")
    d = {**dict(aktion="?", zeit="", text="", wert=""), **d}
    n += 1; ra = d["aktion"] == a; akt += ra
    g = ra and zeit in d["zeit"] and text in d["text"] and (not wert or wert == d["wert"]); ok += g
    falsch_getan += (not ra and d["aktion"] != "hilfe")
    if not g: print("  x", satz, "->", c)
print(f"{ok}/{n} ganz richtig, {akt}/{n} Aktion richtig, {falsch_getan} falsche Aktion, {(time.time()-t0)/n:.2f}s/Satz")
