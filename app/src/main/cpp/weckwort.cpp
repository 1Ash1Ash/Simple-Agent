// Weckwort-Modelle: openWakeWord und LiveKit (.onnx, .tflite), microWakeWord (.tflite) und selbst eingesprochene Wörter.
// Benutzt die ONNX Runtime, die sherpa-onnx schon mitbringt, und TensorFlow Lite, beide über die C-Schnittstelle.
#include <dlfcn.h>
#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <deque>
#include <fstream>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "muster_norm.h"
#include "onnxruntime_c_api.h"

extern "C" {
#include "tensorflow/lite/experimental/microfrontend/lib/frontend.h"
#include "tensorflow/lite/experimental/microfrontend/lib/frontend_util.h"
}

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
    std::vector<int64_t> form() const {
        OrtTypeInfo *t = nullptr;
        pruefe(api->SessionGetInputTypeInfo(s, 0, &t));
        std::unique_ptr<OrtTypeInfo, void (*)(OrtTypeInfo *)> halt(t, [](OrtTypeInfo *v) { api->ReleaseTypeInfo(v); });
        const OrtTensorTypeAndShapeInfo *i = nullptr;
        pruefe(api->CastTypeInfoToTensorInfo(t, &i));
        size_t n = 0;
        if (!i) return {};
        pruefe(api->GetDimensionsCount(i, &n));
        std::vector<int64_t> f(n);
        pruefe(api->GetDimensions(i, f.data(), n));
        return f;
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

// ---------- TensorFlow Lite ----------

struct TfLiteModel; struct TfLiteInterpreter; struct TfLiteInterpreterOptions; struct TfLiteTensor;
struct TfLiteQuantizationParams { float scale; int32_t zero_point; };
enum { TF_FLOAT = 1, TF_UINT8 = 3, TF_INT8 = 9 };

struct TfLite {
    TfLiteModel *(*ModelCreateFromFile)(const char *);
    void (*ModelDelete)(TfLiteModel *);
    TfLiteInterpreterOptions *(*InterpreterOptionsCreate)();
    void (*InterpreterOptionsSetNumThreads)(TfLiteInterpreterOptions *, int32_t);
    void (*InterpreterOptionsDelete)(TfLiteInterpreterOptions *);
    TfLiteInterpreter *(*InterpreterCreate)(const TfLiteModel *, const TfLiteInterpreterOptions *);
    void (*InterpreterDelete)(TfLiteInterpreter *);
    int (*InterpreterAllocateTensors)(TfLiteInterpreter *);
    int (*InterpreterInvoke)(TfLiteInterpreter *);
    int32_t (*InterpreterGetInputTensorCount)(const TfLiteInterpreter *);
    TfLiteTensor *(*InterpreterGetInputTensor)(const TfLiteInterpreter *, int32_t);
    const TfLiteTensor *(*InterpreterGetOutputTensor)(const TfLiteInterpreter *, int32_t);
    int (*TensorType)(const TfLiteTensor *);
    int32_t (*TensorNumDims)(const TfLiteTensor *);
    int32_t (*TensorDim)(const TfLiteTensor *, int32_t);
    size_t (*TensorByteSize)(const TfLiteTensor *);
    void *(*TensorData)(const TfLiteTensor *);
    TfLiteQuantizationParams (*TensorQuantizationParams)(const TfLiteTensor *);
};

const TfLite &tf() {
    static TfLite t = [] {
        void *h = dlopen("libtensorflowlite_jni.so", RTLD_NOW);
        if (!h) throw std::runtime_error("TensorFlow Lite fehlt");
        TfLite x{};
        auto hole = [&](auto &z, const char *n) {
            z = reinterpret_cast<std::decay_t<decltype(z)>>(dlsym(h, n));
            if (!z) throw std::runtime_error("TensorFlow Lite passt nicht");
        };
#define HOLE(n) hole(x.n, "TfLite" #n)
        HOLE(ModelCreateFromFile); HOLE(ModelDelete); HOLE(InterpreterOptionsCreate); HOLE(InterpreterOptionsSetNumThreads);
        HOLE(InterpreterOptionsDelete); HOLE(InterpreterCreate); HOLE(InterpreterDelete); HOLE(InterpreterAllocateTensors);
        HOLE(InterpreterInvoke); HOLE(InterpreterGetInputTensorCount); HOLE(InterpreterGetInputTensor); HOLE(InterpreterGetOutputTensor);
        HOLE(TensorType); HOLE(TensorNumDims); HOLE(TensorDim); HOLE(TensorByteSize); HOLE(TensorData); HOLE(TensorQuantizationParams);
#undef HOLE
        return x;
    }();
    return t;
}

struct TfNetz {
    TfLiteModel *m = nullptr;
    TfLiteInterpreter *i = nullptr;
    TfLiteTensor *ein = nullptr;

    explicit TfNetz(const std::string &pfad) {
        m = tf().ModelCreateFromFile(pfad.c_str());
        if (!m) throw std::runtime_error("Kein TensorFlow-Lite-Modell");
        try { neu(); } catch (...) { tf().ModelDelete(m); throw; }
    }
    ~TfNetz() { if (i) tf().InterpreterDelete(i); if (m) tf().ModelDelete(m); }
    TfNetz(const TfNetz &) = delete;

    /** Modelle für laufenden Ton merken sich etwas im Inneren. Sauber leer sind sie nur frisch angelegt. */
    void neu() {
        if (i) tf().InterpreterDelete(i);
        auto *o = tf().InterpreterOptionsCreate();
        tf().InterpreterOptionsSetNumThreads(o, 1);
        i = tf().InterpreterCreate(m, o);
        tf().InterpreterOptionsDelete(o);
        if (!i || tf().InterpreterAllocateTensors(i) != 0) throw std::runtime_error("Das Modell benutzt unbekannte Bausteine");
        if (tf().InterpreterGetInputTensorCount(i) != 1) throw std::runtime_error("Das Modell erwartet mehrere Eingaben");
        ein = tf().InterpreterGetInputTensor(i, 0);
    }
    std::vector<int> form() const {
        std::vector<int> f;
        for (int k = 0; k < tf().TensorNumDims(ein); k++) f.push_back(tf().TensorDim(ein, k));
        return f;
    }
    float lauf(const float *x, size_t n) {
        const int typ = tf().TensorType(ein);
        void *z = tf().TensorData(ein);
        if (tf().TensorByteSize(ein) != n * (typ == TF_FLOAT ? 4 : 1)) throw std::runtime_error("Eingabe passt nicht");
        const auto q = tf().TensorQuantizationParams(ein);
        auto rund = [&](float v) { return (int) std::lround(v / q.scale) + q.zero_point; };
        if (typ == TF_FLOAT) std::copy(x, x + n, (float *) z);
        else if (typ == TF_INT8) for (size_t k = 0; k < n; k++) ((int8_t *) z)[k] = (int8_t) std::clamp(rund(x[k]), -128, 127);
        else if (typ == TF_UINT8) for (size_t k = 0; k < n; k++) ((uint8_t *) z)[k] = (uint8_t) std::clamp(rund(x[k]), 0, 255);
        else throw std::runtime_error("Unbekannter Zahlentyp");
        if (tf().InterpreterInvoke(i) != 0) throw std::runtime_error("Das Modell ist gescheitert");
        const TfLiteTensor *a = tf().InterpreterGetOutputTensor(i, 0);
        const auto w = tf().TensorQuantizationParams(a);
        const void *d = tf().TensorData(a);
        switch (tf().TensorType(a)) {
            case TF_FLOAT: return *(const float *) d;
            case TF_INT8: return (*(const int8_t *) d - w.zero_point) * w.scale;
            case TF_UINT8: return (*(const uint8_t *) d - w.zero_point) * w.scale;
            default: throw std::runtime_error("Unbekannter Zahlentyp");
        }
    }
};

constexpr int BLOCK = 1280, VOR = 480, MEL = 76, BAENDER = 32, FENSTER = 16, MERKMALE = 96;

// ---------- Die eigene Datei ----------

/** Einheitlich 0 bis 1, ab 0,5 gilt das Wort als gefallen. */
struct Eigenes {
    int fenster = 0; // So viele Merkmal-Blöcke braucht es, 0: arbeitet direkt auf dem Ton.
    virtual ~Eigenes() = default;
    virtual float hoere(const float *ton, const float *merkmale) = 0;
    virtual void neu() {}
};

/** Verschiebt die Schwelle des Modells auf 0,5. */
float schiebe(float w, float ab) { return w < ab ? .5f * w / ab : .5f + .5f * (w - ab) / std::max(1e-6f, 1 - ab); }

/** Ton-Merkmale von microWakeWord. Alle diese Modelle sind mit genau diesen Werten trainiert. */
struct MikroMerkmale {
    FrontendConfig c{};
    FrontendState s{};
    MikroMerkmale() {
        c.window.size_ms = 30; c.window.step_size_ms = 10;
        c.filterbank.num_channels = 40; c.filterbank.lower_band_limit = 125; c.filterbank.upper_band_limit = 7500;
        c.noise_reduction.smoothing_bits = 10; c.noise_reduction.even_smoothing = .025f; c.noise_reduction.odd_smoothing = .06f;
        c.noise_reduction.min_signal_remaining = .05f;
        c.pcan_gain_control.enable_pcan = 1; c.pcan_gain_control.strength = .95f; c.pcan_gain_control.offset = 80; c.pcan_gain_control.gain_bits = 21;
        c.log_scale.enable_log = 1; c.log_scale.scale_shift = 6;
        if (!FrontendPopulateState(&c, &s, 16000)) throw std::runtime_error("Kein Speicher");
    }
    ~MikroMerkmale() { FrontendFreeStateContents(&s); }
    MikroMerkmale(const MikroMerkmale &) = delete;
};

struct MikroWort : Eigenes {
    std::unique_ptr<TfNetz> n;
    std::unique_ptr<MikroMerkmale> f = std::make_unique<MikroMerkmale>();
    std::vector<float> x;
    std::deque<float> p;
    int breite, schritt, zeilen = 0;
    float ab;
    MikroWort(std::unique_ptr<TfNetz> net, int sch, float a, int b) : n(std::move(net)), breite(b), schritt(sch), ab(a) {}
    void neu() override { n->neu(); f = std::make_unique<MikroMerkmale>(); x.clear(); p.clear(); zeilen = 0; }
    float hoere(const float *ton, const float *) override {
        std::vector<int16_t> t(BLOCK);
        for (int i = 0; i < BLOCK; i++) t[i] = (int16_t) std::clamp(ton[i] * 32768.f, -32768.f, 32767.f);
        float hoch = 0;
        for (size_t i = 0; i < t.size();) {
            size_t gelesen = 0;
            FrontendOutput o = FrontendProcessSamples(&f->s, t.data() + i, t.size() - i, &gelesen);
            i += gelesen;
            if (!o.size) { if (!gelesen) break; continue; }
            for (size_t k = 0; k < o.size; k++) x.push_back(o.values[k] * .0390625f);
            zeilen++;
            if ((int) x.size() < schritt * 40) continue;
            p.push_back(n->lauf(x.data(), x.size())); x.clear();
            if ((int) p.size() > breite) p.pop_front();
            float s = 0; for (float v : p) s += v;
            // Die Geräuschunterdrückung braucht etwa eine Sekunde, bis sie sich eingestellt hat.
            if ((int) p.size() == breite && zeilen >= 100) hoch = std::max(hoch, s / breite);
        }
        return schiebe(hoch, ab);
    }
};

struct TfWort : Eigenes {
    std::unique_ptr<TfNetz> n; float ab;
    TfWort(std::unique_ptr<TfNetz> net, int f, float a) : n(std::move(net)), ab(a) { fenster = f; }
    float hoere(const float *, const float *e) override { return schiebe(n->lauf(e, fenster * MERKMALE), ab); }
};

struct OnnxWort : Eigenes {
    Netz n; float ab;
    OnnxWort(const std::string &pfad, float a) : n(pfad), ab(a) {
        auto f = n.form();
        if (f.size() != 3 || f[2] != MERKMALE) throw std::runtime_error("Kein openWakeWord-Modell");
        fenster = f[1] > 0 ? (int) f[1] : FENSTER;
        if (fenster > 200) throw std::runtime_error("Das Modell braucht zu viel Ton");
        std::vector<float> leer(fenster * MERKMALE);
        if (n.lauf(leer, {1, fenster, MERKMALE}).empty()) throw std::runtime_error("Kein openWakeWord-Modell");
    }
    float hoere(const float *, const float *e) override {
        std::vector<float> x(e, e + fenster * MERKMALE);
        return schiebe(n.lauf(x, {1, fenster, MERKMALE})[0], ab);
    }
};

/** [ab] und [breite] stehen bei microWakeWord in einer Beschreibung neben dem Modell. Negativ heißt: üblicher Wert. */
std::unique_ptr<Eigenes> oeffne(const std::string &pfad, float ab, int breite) {
    char k[8] = {};
    std::ifstream(pfad, std::ios::binary).read(k, 8);
    if (std::string(k + 4, 4) != "TFL3") return std::make_unique<OnnxWort>(pfad, ab > 0 ? ab : .5f);
    auto n = std::make_unique<TfNetz>(pfad);
    auto f = n->form();
    if (f.size() != 3 || f[0] != 1 || f[1] < 1 || f[1] > 200) throw std::runtime_error("Unbekanntes Weckwort-Modell");
    std::unique_ptr<Eigenes> w;
    if (f[2] == MERKMALE) w = std::make_unique<TfWort>(std::move(n), f[1], ab > 0 ? ab : .5f);
    else if (f[2] == 40) w = std::make_unique<MikroWort>(std::move(n), f[1], ab > 0 ? ab : .97f, breite > 0 ? breite : 5);
    else throw std::runtime_error("Unbekanntes Weckwort-Modell");
    std::vector<float> stille(BLOCK), leer(200 * MERKMALE);
    for (int i = 0; i < 3; i++) w->hoere(stille.data(), leer.data());
    w->neu();
    return w;
}

struct Wecker {
    Netz mel, merk, worte;
    std::unique_ptr<Eigenes> eigen;
    std::vector<float> vor, m, e;
    std::vector<float> muster; // Eingesprochene Rufe, je FENSTER * MERKMALE Werte der Länge 1
    int anlauf = 0, lang = FENSTER;

    Wecker(const std::string &a, const std::string &b, const std::string &c, const std::string &datei, float ab, int breite) : mel(a), merk(b), worte(c) {
        if (!datei.empty()) { eigen = oeffne(datei, ab, breite); lang = std::max(lang, eigen->fenster); }
        neu();
    }
    void neu() {
        vor.assign(VOR, 0); m.assign(MEL * BAENDER, 1); e.assign(lang * MERKMALE, 0); anlauf = 0;
        if (eigen) eigen->neu();
    }
    /** Die letzten 1,3 Sekunden als Muster der Länge 1. */
    std::vector<float> fenster() const {
        std::vector<float> f(e.end() - FENSTER * MERKMALE, e.end());
        float l = 1e-9f;
        for (size_t i = 0; i < f.size(); i++) { f[i] = (f[i] - MITTE[i % MERKMALE]) / STREUUNG[i % MERKMALE]; l += f[i] * f[i]; }
        for (float &v : f) v /= std::sqrt(l);
        return f;
    }
    /** Wie sehr es gerade nach den eingesprochenen Rufen klingt: Mittel der zwei ähnlichsten. */
    float aehnlich() const {
        const size_t n = FENSTER * MERKMALE;
        if (muster.size() < 2 * n) return 0;
        const auto f = fenster();
        float a = -1, b = -1;
        for (size_t i = 0; i + n <= muster.size(); i += n) {
            float s = 0;
            for (size_t k = 0; k < n; k++) s += muster[i + k] * f[k];
            if (s > a) { b = a; a = s; } else if (s > b) b = s;
        }
        return (a + b) / 2;
    }
    /** Computer, Ja, Nein, Ähnlichkeit mit den eingesprochenen Rufen und, falls geladen, das eigene Wort. */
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
        e.erase(e.begin(), e.end() - lang * MERKMALE);
        // Die ersten Blöcke bestehen noch aus Füllwerten.
        const bool bereit = ++anlauf >= 6;
        std::vector<float> w(3);
        if (bereit) { std::vector<float> f(e.end() - FENSTER * MERKMALE, e.end()); w = worte.lauf(f, {1, FENSTER, MERKMALE}); }
        w.resize(3);
        // Ohne jeden Anklang an „Computer“ zählt die Ähnlichkeit nicht, dann muss sie auch niemand ausrechnen.
        w.push_back(w[0] >= .005f ? aehnlich() : 0);
        if (eigen) { float z = eigen->hoere(a, e.data() + (lang - eigen->fenster) * MERKMALE); w.push_back(bereit ? z : 0); }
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
Java_de_simpleagent_WeckwortModell_lade(JNIEnv *j, jclass, jstring a, jstring b, jstring c, jstring datei, jfloat ab, jint breite) {
    try {
        start();
        return reinterpret_cast<jlong>(new Wecker(text(j, a), text(j, b), text(j, c), text(j, datei), ab, breite));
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

extern "C" JNIEXPORT jfloatArray JNICALL
Java_de_simpleagent_WeckwortModell_fenster(JNIEnv *j, jclass, jlong p) {
    auto w = reinterpret_cast<Wecker *>(p)->fenster();
    jfloatArray r = j->NewFloatArray((jsize) w.size());
    if (r) j->SetFloatArrayRegion(r, 0, (jsize) w.size(), w.data());
    return r;
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_WeckwortModell_setzeMuster(JNIEnv *j, jclass, jlong p, jfloatArray a) {
    std::vector<float> x(j->GetArrayLength(a));
    j->GetFloatArrayRegion(a, 0, (jsize) x.size(), x.data());
    reinterpret_cast<Wecker *>(p)->muster = std::move(x);
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_WeckwortModell_neu(JNIEnv *j, jclass, jlong p) {
    try { reinterpret_cast<Wecker *>(p)->neu(); } catch (const std::exception &f) { wirf(j, f.what()); }
}

extern "C" JNIEXPORT void JNICALL
Java_de_simpleagent_WeckwortModell_frei(JNIEnv *, jclass, jlong p) { delete reinterpret_cast<Wecker *>(p); }
