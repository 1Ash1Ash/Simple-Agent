// Weckwort-Modelle im Format von openWakeWord (.onnx).
// Benutzt die ONNX Runtime, die sherpa-onnx schon mitbringt, über deren C-Schnittstelle.
#include <dlfcn.h>
#include <jni.h>

#include <algorithm>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "onnxruntime_c_api.h"

namespace {

const OrtApi *api = nullptr;
OrtEnv *env = nullptr;

void pruefe(OrtStatus *s) {
    if (!s) return;
    std::string m = api->GetErrorMessage(s);
    api->ReleaseStatus(s);
    throw std::runtime_error(m);
}

void start() {
    if (api) return;
    void *h = dlopen("libonnxruntime.so", RTLD_NOW);
    if (!h) throw std::runtime_error("ONNX Runtime fehlt");
    auto basis = reinterpret_cast<const OrtApiBase *(*)()>(dlsym(h, "OrtGetApiBase"));
    const OrtApi *a = basis ? basis()->GetApi(ORT_API_VERSION) : nullptr;
    if (!a) throw std::runtime_error("ONNX Runtime passt nicht");
    api = a;
    pruefe(api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "weckwort", &env));
}

struct Netz {
    OrtSession *s = nullptr;
    std::string ein, aus;

    explicit Netz(const std::string &pfad) {
        OrtSessionOptions *o = nullptr;
        pruefe(api->CreateSessionOptions(&o));
        api->ReleaseStatus(api->SetIntraOpNumThreads(o, 1));
        OrtStatus *st = api->CreateSession(env, pfad.c_str(), o, &s);
        api->ReleaseSessionOptions(o);
        pruefe(st);
        OrtAllocator *al = nullptr;
        pruefe(api->GetAllocatorWithDefaultOptions(&al));
        char *n = nullptr;
        pruefe(api->SessionGetInputName(s, 0, al, &n)); ein = n; al->Free(al, n);
        pruefe(api->SessionGetOutputName(s, 0, al, &n)); aus = n; al->Free(al, n);
    }
    ~Netz() { if (s) api->ReleaseSession(s); }
    Netz(const Netz &) = delete;

    std::vector<float> lauf(std::vector<float> &x, const std::vector<int64_t> &form) {
        OrtMemoryInfo *mi = nullptr;
        pruefe(api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &mi));
        OrtValue *in = nullptr, *out = nullptr;
        OrtStatus *st = api->CreateTensorWithDataAsOrtValue(mi, x.data(), x.size() * sizeof(float), form.data(),
                                                            form.size(), ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in);
        api->ReleaseMemoryInfo(mi);
        pruefe(st);
        const char *en = ein.c_str(), *an = aus.c_str();
        const OrtValue *ci = in;
        st = api->Run(s, nullptr, &en, &ci, 1, &an, 1, &out);
        api->ReleaseValue(in);
        pruefe(st);
        std::unique_ptr<OrtValue, void (*)(OrtValue *)> halt(out, [](OrtValue *v) { api->ReleaseValue(v); });
        OrtTensorTypeAndShapeInfo *info = nullptr;
        pruefe(api->GetTensorTypeAndShape(out, &info));
        size_t n = 0;
        ONNXTensorElementDataType typ = ONNX_TENSOR_ELEMENT_DATA_TYPE_UNDEFINED;
        st = api->GetTensorShapeElementCount(info, &n);
        if (!st) st = api->GetTensorElementType(info, &typ);
        api->ReleaseTensorTypeAndShapeInfo(info);
        pruefe(st);
        if (typ != ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT) throw std::runtime_error("Unerwartete Ausgabe");
        float *p = nullptr;
        pruefe(api->GetTensorMutableData(out, reinterpret_cast<void **>(&p)));
        return {p, p + n};
    }
};

constexpr int BLOCK = 1280, VOR = 480, MEL = 76, BAENDER = 32, FENSTER = 16, MERKMALE = 96;

struct Wecker {
    Netz mel, merk;
    std::vector<std::unique_ptr<Netz>> worte;
    std::vector<float> vor, m, e;
    int anlauf = 0;

    // Das erste Wort-Netz ist das eingebaute mit drei Ausgängen (Computer, Ja, Nein), danach kommt höchstens eine eigene Datei.
    Wecker(const std::string &a, const std::string &b, const std::vector<std::string> &c) : mel(a), merk(b) {
        neu();
        for (size_t i = 0; i < c.size(); i++) {
            worte.push_back(std::make_unique<Netz>(c[i]));
            // Prüft gleich beim Laden, ob die Datei das erwartete Format hat.
            std::vector<float> leer(FENSTER * MERKMALE);
            if (worte.back()->lauf(leer, {1, FENSTER, MERKMALE}).size() != (i == 0 ? 3 : 1)) throw std::runtime_error("Kein openWakeWord-Modell");
        }
    }
    void neu() {
        vor.assign(VOR, 0); m.assign(MEL * BAENDER, 1); e.assign(FENSTER * MERKMALE, 0); anlauf = 0;
    }
    std::vector<float> hoere(const float *a) {
        std::vector<float> x(vor);
        for (int i = 0; i < BLOCK; i++) x.push_back(a[i] * 32767.f);
        vor.assign(x.end() - VOR, x.end());
        auto y = mel.lauf(x, {1, (int64_t) x.size()});
        for (float &v : y) v = v / 10 + 2;
        m.insert(m.end(), y.begin(), y.end());
        m.erase(m.begin(), m.end() - MEL * BAENDER);
        auto z = merk.lauf(m, {1, MEL, BAENDER, 1});
        e.insert(e.end(), z.begin(), z.end());
        e.erase(e.begin(), e.end() - FENSTER * MERKMALE);
        // Die ersten Blöcke bestehen noch aus Füllwerten.
        std::vector<float> w;
        if (++anlauf < 6) { w.assign(worte.size() + 2, 0); return w; }
        for (auto &n : worte) { auto r = n->lauf(e, {1, FENSTER, MERKMALE}); w.insert(w.end(), r.begin(), r.end()); }
        return w;
    }
};

std::string text(JNIEnv *j, jstring s) {
    const char *c = j->GetStringUTFChars(s, nullptr);
    std::string r(c);
    j->ReleaseStringUTFChars(s, c);
    return r;
}

void wirf(JNIEnv *j, const char *m) { j->ThrowNew(j->FindClass("java/lang/IllegalStateException"), m); }

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_de_simpleagent_WeckwortModell_lade(JNIEnv *j, jclass, jstring a, jstring b, jobjectArray c) {
    try {
        start();
        std::vector<std::string> w;
        for (jsize i = 0; i < j->GetArrayLength(c); i++) w.push_back(text(j, (jstring) j->GetObjectArrayElement(c, i)));
        return reinterpret_cast<jlong>(new Wecker(text(j, a), text(j, b), w));
    } catch (const std::exception &f) { wirf(j, f.what()); return 0; }
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_de_simpleagent_WeckwortModell_hoere(JNIEnv *j, jclass, jlong p, jfloatArray a) {
    if (j->GetArrayLength(a) != BLOCK) { wirf(j, "Falsche Blockgröße"); return nullptr; }
    std::vector<float> x(BLOCK);
    j->GetFloatArrayRegion(a, 0, BLOCK, x.data());
    try {
        auto w = reinterpret_cast<Wecker *>(p)->hoere(x.data());
        jfloatArray r = j->NewFloatArray((jsize) w.size());
        if (r) j->SetFloatArrayRegion(r, 0, (jsize) w.size(), w.data());
        return r;
    } catch (const std::exception &f) { wirf(j, f.what()); return nullptr; }
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_WeckwortModell_neu(JNIEnv *, jclass, jlong p) { reinterpret_cast<Wecker *>(p)->neu(); }

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_WeckwortModell_frei(JNIEnv *, jclass, jlong p) { delete reinterpret_cast<Wecker *>(p); }
