// Dünne Brücke zu llama.cpp: laden, einmal antworten, freigeben.
#include <android/log.h>
#include <jni.h>

#include <algorithm>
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
    // Zuletzt gelesener Vorspann samt Zustand: Anleitung und Beispiele sind bei jedem Satz gleich.
    std::string vorn;
    std::vector<uint8_t> stand;
};

std::string text(JNIEnv *j, jbyteArray a) {
    std::string s(j->GetArrayLength(a), 0);
    j->GetByteArrayRegion(a, 0, (jsize) s.size(), reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

void wirf(JNIEnv *j, const char *m) { j->ThrowNew(j->FindClass("java/lang/IllegalStateException"), m); }

bool fuettere(llama_context *c, std::vector<llama_token> &t) {
    const int n = (int) llama_n_batch(c);
    for (int i = 0; i < (int) t.size(); i += n)
        if (llama_decode(c, llama_batch_get_one(t.data() + i, std::min(n, (int) t.size() - i)))) return false;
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
    return reinterpret_cast<jlong>(new Modell{m, c, {}, {}});
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_de_simpleagent_Llama_antworte(JNIEnv *j, jclass, jlong p, jbyteArray vorspann, jbyteArray frage, jbyteArray grammatik, jint hoechstens) {
    auto *x = reinterpret_cast<Modell *>(p);
    const llama_vocab *v = llama_model_get_vocab(x->m);
    std::string f = text(j, frage), g = text(j, grammatik), vorn = text(j, vorspann), aus;
    auto zerlege = [&](const std::string &q) {
        std::vector<llama_token> t(q.size() + 8);
        t.resize(std::max(0, llama_tokenize(v, q.data(), (int) q.size(), t.data(), (int) t.size(), false, true)));
        return t;
    };
    auto tv = zerlege(vorn), t = zerlege(f);
    if (t.empty() || (int) (tv.size() + t.size()) + hoechstens > (int) llama_n_ctx(x->c)) { wirf(j, "Der Text ist zu lang."); return nullptr; }

    llama_memory_clear(llama_get_memory(x->c), true);
    bool ok = true;
    if (vorn != x->vorn || x->stand.empty() || !llama_state_seq_set_data(x->c, x->stand.data(), x->stand.size(), 0)) {
        llama_memory_clear(llama_get_memory(x->c), true);
        ok = fuettere(x->c, tv);
        if (ok) {
            x->stand.resize(llama_state_seq_get_size(x->c, 0));
            x->stand.resize(llama_state_seq_get_data(x->c, x->stand.data(), x->stand.size(), 0));
            x->vorn = vorn;
        }
    }
    llama_sampler *s = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (!g.empty()) {
        llama_sampler *gs = llama_sampler_init_grammar(v, g.c_str(), "root");
        if (!gs) { llama_sampler_free(s); wirf(j, "Grammatik fehlerhaft."); return nullptr; }
        llama_sampler_chain_add(s, gs);
    }
    llama_sampler_chain_add(s, llama_sampler_init_greedy());

    ok = ok && fuettere(x->c, t);
    for (int i = 0; ok && i < hoechstens; i++) {
        llama_token k = llama_sampler_sample(s, x->c, -1);
        if (llama_vocab_is_eog(v, k)) break;
        char b[256];
        int l = llama_token_to_piece(v, k, b, sizeof b, 0, false);
        if (l > 0) aus.append(b, l);
        std::vector<llama_token> e{k};
        ok = fuettere(x->c, e);
    }
    llama_sampler_free(s);
    if (!ok) { wirf(j, "Das Modell ist beim Antworten gescheitert."); return nullptr; }
    jbyteArray r = j->NewByteArray((jsize) aus.size());
    j->SetByteArrayRegion(r, 0, (jsize) aus.size(), reinterpret_cast<const jbyte *>(aus.data()));
    return r;
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_Llama_frei(JNIEnv *, jclass, jlong p) {
    auto *x = reinterpret_cast<Modell *>(p);
    llama_free(x->c);
    llama_model_free(x->m);
    delete x;
}
