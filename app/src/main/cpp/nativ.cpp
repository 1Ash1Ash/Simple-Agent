// Dünne Brücke zu llama.cpp: laden, Stück für Stück antworten, freigeben.
#include <android/log.h>
#include <jni.h>

#include <algorithm>
#include <cstdio>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

namespace {

struct Modell {
    llama_model *m;
    llama_context *c;
    // Gelesene Vorspanne samt Zustand: Anleitung und Beispiele sind bei jedem Satz gleich.
    std::map<std::string, std::vector<uint8_t>> staende;
    // Die laufende Antwort.
    llama_sampler *s = nullptr;
    int uebrig = 0;
};

std::string text(JNIEnv *j, jbyteArray a) {
    std::string s(j->GetArrayLength(a), 0);
    j->GetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

void wirf(JNIEnv *j, const char *m) { j->ThrowNew(j->FindClass("java/lang/IllegalStateException"), m); }

constexpr const char *GESCHEITERT = "Das Modell ist beim Antworten gescheitert.";

bool fuettere(llama_context *c, std::vector<llama_token> &t) {
    const int n = (int) llama_n_batch(c);
    for (int i = 0; i < (int) t.size(); i += n)
        if (llama_decode(c, llama_batch_get_one(t.data() + i, std::min(n, (int) t.size() - i)))) return false;
    return true;
}

/**
 * Bringt das Modell in den Zustand nach dem Vorspann. Lesen dauert auf dem Handy viele Sekunden, darum bleibt der Zustand
 * im Speicher und in [datei]. Der Dateiname hängt an Modell und Text; passt der Inhalt nicht, wird neu gelesen.
 */
bool vorbereitet(Modell *x, const std::string &vorn, const std::string &datei, std::vector<llama_token> &t) {
    auto leer = [&] { llama_memory_clear(llama_get_memory(x->c), true); };
    leer();
    auto alt = x->staende.find(vorn);
    if (alt != x->staende.end()) {
        if (llama_state_seq_set_data(x->c, alt->second.data(), alt->second.size(), 0)) return true;
        leer();
    }
    bool da = false;
    if (!datei.empty()) {
        std::vector<llama_token> g(t.size() + 1);
        size_t n = 0;
        da = llama_state_seq_load_file(x->c, datei.c_str(), 0, g.data(), g.size(), &n) && n == t.size() && std::equal(t.begin(), t.end(), g.begin());
        if (!da) leer();
    }
    if (!da) {
        if (!fuettere(x->c, t)) return false;
        if (!datei.empty()) {
            // Erst fertig schreiben, dann umbenennen: Eine halbe Datei darf nie gelten.
            std::string neu = datei + ".neu";
            if (llama_state_seq_save_file(x->c, neu.c_str(), 0, t.data(), t.size())) rename(neu.c_str(), datei.c_str()); else remove(neu.c_str());
        }
    }
    std::vector<uint8_t> z(llama_state_seq_get_size(x->c, 0));
    z.resize(llama_state_seq_get_data(x->c, z.data(), z.size(), 0));
    x->staende[vorn] = std::move(z);
    return true;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_de_simpleagent_Llama_lade(JNIEnv *j, jclass, jbyteArray ordner, jbyteArray datei) {
    static std::once_flag einmal;
    std::string o = text(j, ordner);
    std::call_once(einmal, [&] {
        llama_log_set([](ggml_log_level l, const char *s, void *) {
            if (l >= GGML_LOG_LEVEL_WARN) __android_log_write(ANDROID_LOG_WARN, "llama", s);
        }, nullptr);
        ggml_backend_load_all_from_path(o.c_str());
        llama_backend_init();
    });
    auto mp = llama_model_default_params();
    llama_model *m = llama_model_load_from_file(text(j, datei).c_str(), mp);
    if (!m) { wirf(j, "Das Modell lässt sich nicht laden."); return 0; }
    auto cp = llama_context_default_params();
    cp.n_ctx = 4096;
    cp.n_batch = 512;
    // Nur die schnellen Kerne: mehr Threads bremsen auf Handys eher.
    cp.n_threads = cp.n_threads_batch = std::max(2u, std::min(4u, std::thread::hardware_concurrency() / 2));
    llama_context *c = llama_init_from_model(m, cp);
    if (!c) { llama_model_free(m); wirf(j, "Zu wenig Speicher für das Modell."); return 0; }
    return reinterpret_cast<jlong>(new Modell{m, c, {}});
}

/** Liest die Frage. Die Antwort holt Kotlin danach Stück für Stück mit weiter(). */
extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_Llama_beginne(JNIEnv *j, jclass, jlong p, jbyteArray vorspann, jbyteArray lager, jbyteArray frage, jbyteArray grammatik, jint hoechstens) {
    auto *x = reinterpret_cast<Modell *>(p);
    const llama_vocab *v = llama_model_get_vocab(x->m);
    if (x->s) { llama_sampler_free(x->s); x->s = nullptr; }
    std::string f = text(j, frage), g = text(j, grammatik), vorn = text(j, vorspann);
    auto zerlege = [&](const std::string &q) {
        std::vector<llama_token> t(q.size() + 8);
        t.resize(std::max(0, llama_tokenize(v, q.data(), (int) q.size(), t.data(), (int) t.size(), false, true)));
        return t;
    };
    auto tv = zerlege(vorn), t = zerlege(f);
    if (t.empty() || (int) (tv.size() + t.size()) + hoechstens > (int) llama_n_ctx(x->c)) { wirf(j, "Der Text ist zu lang."); return; }

    llama_sampler *s = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (!g.empty()) {
        llama_sampler *gs = llama_sampler_init_grammar(v, g.c_str(), "root");
        if (!gs) { llama_sampler_free(s); wirf(j, "Grammatik fehlerhaft."); return; }
        llama_sampler_chain_add(s, gs);
    }
    llama_sampler_chain_add(s, llama_sampler_init_greedy());
    if (!vorbereitet(x, vorn, text(j, lager), tv) || !fuettere(x->c, t)) { llama_sampler_free(s); wirf(j, GESCHEITERT); return; }
    x->s = s; x->uebrig = hoechstens;
}

/** Das nächste Stück der Antwort, null am Ende. */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_de_simpleagent_Llama_weiter(JNIEnv *j, jclass, jlong p) {
    auto *x = reinterpret_cast<Modell *>(p);
    const llama_vocab *v = llama_model_get_vocab(x->m);
    if (!x->s) return nullptr;
    auto ende = [&] { llama_sampler_free(x->s); x->s = nullptr; };
    if (x->uebrig-- <= 0) { ende(); return nullptr; }
    llama_token k = llama_sampler_sample(x->s, x->c, -1);
    if (llama_vocab_is_eog(v, k)) { ende(); return nullptr; }
    char b[256];
    int l = std::max(0, llama_token_to_piece(v, k, b, sizeof b, 0, false));
    // Nach dem letzten Stück muss nichts mehr gelesen werden.
    std::vector<llama_token> e{k};
    if (x->uebrig > 0 && !fuettere(x->c, e)) { ende(); wirf(j, GESCHEITERT); return nullptr; }
    jbyteArray r = j->NewByteArray(l);
    j->SetByteArrayRegion(r, 0, l, reinterpret_cast<const jbyte *>(b));
    return r;
}

/** Liest nur den Vorspann, damit die nächste Frage sofort dran ist. */
extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_Llama_vorwaermen(JNIEnv *j, jclass, jlong p, jbyteArray vorspann, jbyteArray lager) {
    auto *x = reinterpret_cast<Modell *>(p);
    std::string vorn = text(j, vorspann);
    if (x->staende.count(vorn)) return;
    std::vector<llama_token> t(vorn.size() + 8);
    t.resize(std::max(0, llama_tokenize(llama_model_get_vocab(x->m), vorn.data(), (int) vorn.size(), t.data(), (int) t.size(), false, true)));
    if (t.empty() || t.size() >= llama_n_ctx(x->c)) return;
    vorbereitet(x, vorn, text(j, lager), t);
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_Llama_frei(JNIEnv *, jclass, jlong p) {
    auto *x = reinterpret_cast<Modell *>(p);
    if (x->s) llama_sampler_free(x->s);
    llama_free(x->c);
    llama_model_free(x->m);
    delete x;
}
