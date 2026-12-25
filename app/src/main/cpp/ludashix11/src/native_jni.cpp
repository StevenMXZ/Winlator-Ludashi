#include <jni.h>
#include <android/native_window_jni.h>
#include "core/display_runtime.h"
#include "core/key_state.h"
#include "core/pointer_input.h"
#include "core/window_node.h"
#include "core/window_tree.h"
#include "core/atom_catalog.h"
#include "core/pointer_sprite.h"
#include "core/offscreen_image.h"
#include "native_screen.h"
#include <algorithm>
#include <atomic>
#include <cctype>
#include <cstring>
#include <dlfcn.h>
#include <limits>
#include <map>
#include <string>
#include <vector>

namespace {
struct AChoreographer;
struct AChoreographerFrameCallbackData;
using AChoreographerVsyncCallbackFn = void (*)(const AChoreographerFrameCallbackData*, void*);

struct NativeChoreographerAPI {
    AChoreographer* (*getInstance)(){};
    void (*postVsync)(AChoreographer*, AChoreographerVsyncCallbackFn, void*){};
    size_t (*preferredIndex)(const AChoreographerFrameCallbackData*){};
    int64_t (*timelineVsyncId)(const AChoreographerFrameCallbackData*, size_t){};
    bool available{};
    NativeChoreographerAPI() {
        void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_NOLOAD);
        if (!lib) lib = dlopen("libandroid.so", RTLD_NOW);
        if (!lib) return;
        getInstance = reinterpret_cast<decltype(getInstance)>(dlsym(lib, "AChoreographer_getInstance"));
        postVsync = reinterpret_cast<decltype(postVsync)>(dlsym(lib, "AChoreographer_postVsyncCallback"));
        preferredIndex = reinterpret_cast<decltype(preferredIndex)>(
            dlsym(lib, "AChoreographerFrameCallbackData_getPreferredFrameTimelineIndex"));
        timelineVsyncId = reinterpret_cast<decltype(timelineVsyncId)>(
            dlsym(lib, "AChoreographerFrameCallbackData_getFrameTimelineVsyncId"));
        available = getInstance && postVsync && preferredIndex && timelineVsyncId;
    }
};

const NativeChoreographerAPI& choreographerAPI() {
    static const NativeChoreographerAPI api;
    return api;
}

struct NativeTimelineState {
    std::atomic<bool> active{true};
    AChoreographer* choreographer{};
    std::weak_ptr<ludashi::x11::DisplayRuntime> server;
};

void onNativeVsyncCallback(const AChoreographerFrameCallbackData* data, void* userData) {
    auto* holder = static_cast<std::shared_ptr<NativeTimelineState>*>(userData);
    std::shared_ptr<NativeTimelineState> state = *holder;
    delete holder;
    if (!state || !state->active.load(std::memory_order_acquire)) return;
    auto server = state->server.lock();
    if (!server) return;
    const auto& api = choreographerAPI();
    if (!api.available || !data) return;
    const size_t idx = api.preferredIndex(data);
    const int64_t id = api.timelineVsyncId(data, idx);
    server->GetScreen().SetFrameTimeline(id);
    if (state->active.load(std::memory_order_acquire) && state->choreographer) {
        api.postVsync(state->choreographer, onNativeVsyncCallback, new std::shared_ptr<NativeTimelineState>(state));
    }
}

std::mutex sessions_mutex;
std::map<jlong, std::shared_ptr<ludashi::x11::DisplayRuntime>> sessions;
std::map<jlong, std::shared_ptr<NativeTimelineState>> timelines;
jlong next_session = 1;
std::shared_ptr<ludashi::x11::DisplayRuntime> session(jlong handle) {
    std::lock_guard lock(sessions_mutex);
    auto i = sessions.find(handle); return i == sessions.end() ? nullptr : i->second;
}
void stopTimelineLocked(jlong handle) {
    auto it = timelines.find(handle);
    if (it != timelines.end()) {
        it->second->active.store(false, std::memory_order_release);
        timelines.erase(it);
    }
}
void fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}
struct JavaString {
    JNIEnv* env; jstring value; const char* text;
    JavaString(JNIEnv* e, jstring s) : env(e), value(s), text(e->GetStringUTFChars(s, nullptr)) {}
    ~JavaString() { if (text) env->ReleaseStringUTFChars(value, text); }
};
bool attach(JavaVM* vm, JNIEnv** env) {
#ifdef __ANDROID__
    return vm->AttachCurrentThread(env, nullptr) == JNI_OK;
#else
    return vm->AttachCurrentThread(reinterpret_cast<void**>(env), nullptr) == JNI_OK;
#endif
}
struct WindowListener {
    JavaVM* vm{};
    jobject view{};
    jmethodID mapped{};
    ~WindowListener() {
        JNIEnv* env{};
        bool attached = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK;
        if (attached && !attach(vm, &env)) return;
        env->DeleteGlobalRef(view);
        if (attached) vm->DetachCurrentThread();
    }
    void notify(ludashi::x11::WindowNode* window, const ludashi::x11::AtomCatalog& atoms) {
        auto property = [&](const char* name) {
            auto atom = atoms.Find(name);
            return atom >= 0 ? window->GetProperty(atom) : nullptr;
        };
        std::uint32_t pid{};
        if (auto* p = property("_NET_WM_PID"); p && p->GetData().size() >= sizeof(pid))
            memcpy(&pid, p->GetData().data(), sizeof(pid));
        auto* wow = property("_NET_WM_WOW64");
        bool isWow = wow && !wow->GetData().empty() && wow->GetData()[0] == 1;
        std::vector<jchar> name;
        if (auto* p = property("WM_CLASS"))
            for (std::uint8_t c : p->GetData()) { if (!c) break; name.push_back(c); }
        if (!pid && name.empty()) return;
        JNIEnv* env{};
        bool attached = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK;
        if (attached && !attach(vm, &env)) return;
        auto text = env->NewString(name.data(), jsize(name.size()));
        if (text) {
            env->CallVoidMethod(view, mapped, jint(pid), text, jboolean(isWow));
            env->DeleteLocalRef(text);
        }
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (attached) vm->DetachCurrentThread();
    }
};
}
#define JNI_NAME(name) Java_com_winlator_cmod_widget_NativeX11View_##name
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeWindowListener)(JNIEnv* env, jclass, jlong handle, jobject view) {
    auto server = session(handle); if (!server) return;
    auto listener = std::make_shared<WindowListener>();
    env->GetJavaVM(&listener->vm);
    listener->view = env->NewGlobalRef(view);
    auto cls = env->GetObjectClass(view);
    listener->mapped = env->GetMethodID(cls, "onNativeWindowMapped", "(ILjava/lang/String;Z)V");
    env->DeleteLocalRef(cls);
    if (!listener->view || !listener->mapped) return;
    auto lock = server->Lock();
    server->Windows().onWindowMapped = [listener, &atoms = server->Atoms()](ludashi::x11::WindowNode* window) { listener->notify(window, atoms); };
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativeCreate)(JNIEnv* env, jclass, jint width, jint height, jboolean validation,
        jstring driverPath, jstring libraryName, jstring nativeLibDir, jint presentMode, jboolean swapRB, jint backend, jint flags, jstring cacheDir) {
    try {
        if (width < 1 || height < 1 || width > 16384 || height > 16384)
            throw std::runtime_error("Invalid native X11 resolution");
        JavaString path(env, driverPath), library(env, libraryName), nativeLib(env, nativeLibDir);
        if (!path.text || !library.text || !nativeLib.text) return 0;
        ludashi::x11::NativeRendererConfig config;
        config.driverPath = path.text; config.libraryName = library.text; config.nativeLibDir = nativeLib.text;
        if (backend == 0) {
            JavaString cache(env, cacheDir);
            if (!cache.text) return 0;
            config.pipelineDirectory = cache.text;
        }
        config.swapRB = swapRB == JNI_TRUE; config.presentMode = presentMode == 1 ? 1 : 2;
        config.backend = backend == 2 ? ludashi::x11::NativeRendererConfig::Backend::DisplayX
                : backend == 1 ? ludashi::x11::NativeRendererConfig::Backend::EGL : ludashi::x11::NativeRendererConfig::Backend::Vulkan;
        config.trueDisplayX = flags & 1; config.performanceMode = flags & 2;
        config.presentAtRefreshRate = flags & 4; config.precisePresentation = flags & 8;
        auto server = std::make_shared<ludashi::x11::DisplayRuntime>(ludashi::x11::DisplayDimensions(width, height),
                validation == JNI_TRUE, std::move(config));
        std::lock_guard lock(sessions_mutex); jlong handle = next_session++;
        sessions.emplace(handle, std::move(server)); return handle;
    } catch (const std::exception& e) { fail(env, e.what()); return 0; }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeStart)(JNIEnv* env, jclass, jlong handle, jstring path, jstring shm) {
    auto server = session(handle); if (!server) return;
    JavaString socketPath(env, path), shmPath(env, shm);
    if (!socketPath.text || !shmPath.text) return;
    try { auto lock = server->Lock(); server->Start(socketPath.text, shmPath.text); }
    catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeDestroy)(JNIEnv*, jclass, jlong handle) {
    std::shared_ptr<ludashi::x11::DisplayRuntime> server;
    { std::lock_guard lock(sessions_mutex);
      stopTimelineLocked(handle);
      auto i = sessions.find(handle);
      if (i != sessions.end()) { server = std::move(i->second); sessions.erase(i); } }
    // Release outside registry lock: shutdown joins native worker threads.
    server.reset();
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeSurface)(JNIEnv* env, jclass, jlong handle, jobject surface) {
    auto server = session(handle); if (!server) return;
    auto* window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    server->UpdateSurface(window);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeFrameTimeline)(JNIEnv*, jclass, jlong handle, jlong id) {
    auto server = session(handle);
    if (server) server->GetScreen().SetFrameTimeline(id);
}
extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeStartDisplayTimeline)(JNIEnv*, jclass, jlong handle) {
    const auto& api = choreographerAPI();
    if (!api.available) return JNI_FALSE;
    AChoreographer* choreographer = api.getInstance();
    if (!choreographer) return JNI_FALSE;
    std::shared_ptr<NativeTimelineState> state;
    {
        std::lock_guard lock(sessions_mutex);
        auto it = sessions.find(handle);
        if (it == sessions.end()) return JNI_FALSE;
        stopTimelineLocked(handle);
        state = std::make_shared<NativeTimelineState>();
        state->choreographer = choreographer;
        state->server = it->second;
        timelines[handle] = state;
    }
    api.postVsync(choreographer, onNativeVsyncCallback, new std::shared_ptr<NativeTimelineState>(state));
    return JNI_TRUE;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeStopDisplayTimeline)(JNIEnv*, jclass, jlong handle) {
    std::lock_guard lock(sessions_mutex);
    stopTimelineLocked(handle);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeInput)(JNIEnv* env, jclass, jlong handle, jint kind, jint a, jint b) {
    auto server = session(handle); if (!server) return;
    try {
        auto lock = server->Lock();
        if (kind == 0) server->PointerDevice().MoveTo(a, b);
        else if (kind == 3) server->PointerDevice().MoveBy(a, b);
        else if (kind == 4) server->PointerDevice().AnchorTo(a, b);
        else if (kind == 5) server->PointerDevice().SetRawInputEnabled(a != 0);
        else if (kind == 1) server->PointerDevice().SetButton(a, b != 0);
        else if (kind == 2) server->Keys().SetKeyState(static_cast<uint32_t>(a), b != 0);
    } catch (const std::exception& e) { fail(env, e.what()); }
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeOptions)(JNIEnv*, jclass, jlong handle, jboolean fullscreen,
                                                          jboolean cursor, jint fps, jfloat refresh) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetOptions(fullscreen, cursor, fps, refresh);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeCursorColors)(JNIEnv*, jclass, jlong handle, jint inside, jint outline) {
    auto server = session(handle); if (!server) return;
    auto lock = server->Lock();
    server->GetScreen().SetCursorColors(inside, outline);
    // The default cursor is created with the server, before the colors are known.
    if (auto* root = server->Windows().GetRootWindow())
        if (auto* cursor = root->GetCursor()) cursor->Retint();
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeMagnifierZoom)(JNIEnv*, jclass, jlong handle, jfloat zoom) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetMagnifierZoom(zoom);
}
extern "C" JNIEXPORT jstring JNICALL JNI_NAME(nativeError)(JNIEnv* env, jclass, jlong handle) {
    auto server = session(handle); if (!server) return env->NewStringUTF("");
    auto message = server->GetScreen().LastError();
    return env->NewStringUTF(message.c_str());
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativeVisualOptions)(JNIEnv* env, jclass, jlong handle,
        jint filter, jint postFX, jint stretch, jfloat sharpness, jboolean frameGen,
        jstring cache, jint multiplier, jint targetRate, jint flowScale, jfloat refresh, jint engine) {
    auto server = session(handle); if (!server) return 0;
    ludashi::x11::NativeVisualOptions options;
    options.filter = filter; options.postFX = postFX; options.stretch = stretch; options.sharpness = sharpness;
    options.frameGen = frameGen; options.multiplier = multiplier; options.targetRate = targetRate;
    options.flowScale = flowScale; options.refresh = refresh;
    options.frameGenEngine = (engine == 1 || engine == 2) ? engine : 0;
    if (cache) {
        JavaString path(env, cache);
        if (!path.text) return 0;
        options.frameGenCache = path.text;
    }
    return server->GetScreen().SetVisualOptions(std::move(options));
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_NAME(nativeVisualState)(JNIEnv* env, jclass, jlong handle) {
    auto server = session(handle); if (!server) return nullptr;
    const auto state = server->GetScreen().VisualState();
    const jlong values[] = {jlong(state[0]), jlong(state[1]), jlong(state[2])};
    auto result = env->NewLongArray(3);
    if (result) env->SetLongArrayRegion(result, 0, 3, values);
    return result;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeSetScreenEffects)(JNIEnv* env, jclass, jlong handle, jstring effectsCsv) {
    auto server = session(handle); if (!server) return;
    std::string list;
    if (effectsCsv) {
        JavaString text(env, effectsCsv);
        if (text.text) list = text.text;
    }
    server->GetScreen().SetScreenEffects(std::move(list));
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeSetTonemap)(JNIEnv*, jclass, jlong handle,
        jint curve, jfloat brightness, jfloat exposure, jfloat contrast, jfloat saturation, jfloat gamma) {
    auto server = session(handle); if (!server) return;
    server->GetScreen().SetTonemap(curve, brightness, exposure, contrast, saturation, gamma);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeDiagnostics)(JNIEnv*, jclass, jlong handle, jboolean enabled, jboolean commandCacheEnabled) {
    auto server = session(handle); if (!server) return;
    auto& screen = server->GetScreen();
    screen.SetCommandCacheEnabled(commandCacheEnabled);
    screen.SetDiagnostics(enabled);
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeUnviewableWMClasses)(JNIEnv* env, jclass, jlong handle, jobjectArray values) {
    auto server = session(handle); if (!server) return;
    std::vector<std::string> classes;
    const jsize count = values ? env->GetArrayLength(values) : 0;
    for (jsize i = 0; i < count; ++i) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(values, i));
        if (env->ExceptionCheck()) return;
        if (!value) continue;
        {
            JavaString text(env, value);
            if (text.text) classes.emplace_back(text.text);
        }
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return;
    }
    auto lock = server->Lock();
    server->GetScreen().SetUnviewableWMClasses(std::move(classes));
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeRefreshRates)(JNIEnv* env, jclass, jlong handle, jintArray values) {
    auto server = session(handle); if (!server || !values) return;
    const jsize count = env->GetArrayLength(values);
    if (count < 1 || count > 1024) return;
    std::vector<jint> input(count);
    env->GetIntArrayRegion(values, 0, count, input.data());
    if (env->ExceptionCheck()) return;
    std::vector<std::uint16_t> rates;
    for (jint hz : input) if (hz > 0 && hz <= 1000) rates.push_back(hz);
    auto lock = server->Lock();
    server->GetScreen().SetRandrRates(std::move(rates));
}

extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeHasContent)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return false;
    return server->GetScreen().presentedCount.load() != 0;
}

extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeEnableVulkanPacer)(JNIEnv* env, jclass, jlong handle,
        jstring path, jint requestedLimit, jint dxvkLimit) {
    auto server = session(handle);
    if (!server || !path) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return JNI_FALSE;
    const bool ok = server->GetScreen().EnableVulkanPacer(chars, requestedLimit, dxvkLimit);
    env->ReleaseStringUTFChars(path, chars);
    return ok ? JNI_TRUE : JNI_FALSE;
}

namespace {
uint64_t windowHandle(ludashi::x11::WindowNode* w, std::uint32_t atom) {
    for (; w; w = w->GetParent()) {
        auto* property = w->GetProperty(atom);
        if (!property) continue;
        auto data = property->GetData(); uint64_t handle{};
        if (data.size() >= 4) memcpy(&handle, data.data(), std::min(data.size(), sizeof(handle)));
        if (handle) return handle;
    }
    return 0;
}
bool findHandle(ludashi::x11::WindowNode* w, std::uint32_t atom, uint64_t handle) {
    if (w->IsMapped() && windowHandle(w, atom) == handle) return true;
    for (auto* child : w->GetChildren()) if (findHandle(child, atom, handle)) return true;
    return false;
}
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativeFocusHandle)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return 0;
    auto lock = server->Lock();
    const auto atom = server->Atoms().Find("_NET_WM_HWND");
    return atom >= 0 ? windowHandle(server->Windows().FocusedWindow(), atom) : 0;
}
extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeHasWindow)(JNIEnv*, jclass, jlong sessionHandle, jlong hwnd) {
    auto server = session(sessionHandle); if (!server || !hwnd) return false;
    auto lock = server->Lock();
    const auto atom = server->Atoms().Find("_NET_WM_HWND");
    return atom >= 0 && findHandle(server->Windows().GetRootWindow(), atom, hwnd);
}

extern "C" JNIEXPORT jboolean JNICALL JNI_NAME(nativeStartupContent)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return JNI_FALSE;
    return server->GetScreen().HasStartupContent() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeHudEnabled)(JNIEnv*, jclass, jlong handle, jboolean enabled) {
    auto server = session(handle); if (!server) return;
    auto lock = server->Lock();
    server->GetScreen().SetHudEnabled(enabled);
}
extern "C" JNIEXPORT jlong JNICALL JNI_NAME(nativePresentedFrames)(JNIEnv*, jclass, jlong handle) {
    auto server = session(handle); if (!server) return -1;
    return static_cast<jlong>(server->GetScreen().PresentedFrames());
}
extern "C" JNIEXPORT jobjectArray JNICALL JNI_NAME(nativeHudSnapshot)(JNIEnv* env, jclass, jlong handle) {
    auto server = session(handle); if (!server) return nullptr;
    std::string values[4];
    {
        auto lock = server->Lock();
        auto& screen = server->GetScreen();
        auto* r = server->GetResource(screen.HudWindow());
        auto* window = r && r->GetType() == ludashi::x11::ObjectKind::WindowNode ? r->As<ludashi::x11::WindowNode>() : nullptr;
        for (auto* w = window; w; w = w->GetParent()) if (!w->IsMapped()) { window = nullptr; break; }
        values[0] = std::to_string(window ? window->id : 0);
        values[1] = std::to_string(screen.HudFrames());
        const char* names[] = {"_MESA_DRV_ENGINE_NAME", "_MESA_DRV_GPU_NAME"};
        for (int i = 0; window && i < 2; ++i) {
            auto atom = server->Atoms().Find(names[i]);
            auto* property = atom >= 0 ? window->GetProperty(atom) : nullptr;
            if (!property) continue;
            for (std::uint8_t c : property->GetData()) {
                if (!c || values[i+2].size() == 256) break;
                values[i+2] += c >= 32 && c < 127 ? char(c) : '?';
            }
        }
    }
    auto stringClass = env->FindClass("java/lang/String");
    if (!stringClass) return nullptr;
    auto result = env->NewObjectArray(4, stringClass, nullptr); env->DeleteLocalRef(stringClass);
    if (!result) return nullptr;
    for (int i = 0; i < 4; ++i) {
        auto value = env->NewStringUTF(values[i].c_str()); if (!value) return nullptr;
        env->SetObjectArrayElement(result, i, value); env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) return nullptr;
    }
    return result;
}


extern "C" JNIEXPORT void JNICALL JNI_NAME(nativeReadFrameHistory)(JNIEnv* env, jclass, jlong handle, jobject buffer, jboolean enabled) {
    auto server = session(handle); if (!server) return;
    auto& history = *server->RendererConfig().frameHistory;
    history.Enable(enabled);
    if (buffer && env->GetDirectBufferCapacity(buffer) >= static_cast<jlong>((FrameHistory::capacity + 1) * sizeof(int64_t)))
        history.Read(static_cast<int64_t*>(env->GetDirectBufferAddress(buffer)));
}

namespace {
std::string toLowerAscii(std::string_view input) {
    std::string out;
    out.reserve(input.size());
    for (unsigned char c : input) out.push_back(static_cast<char>(std::tolower(c)));
    return out;
}

bool matchWindowClass(ludashi::x11::WindowNode* w, int atomClass, const std::string& exeBase) {
    if (atomClass < 0 || exeBase.empty()) return false;
    auto* prop = w->GetProperty(static_cast<std::uint32_t>(atomClass));
    if (!prop) return false;
    auto data = prop->GetData();
    size_t start = 0;
    while (start < data.size()) {
        size_t end = start;
        while (end < data.size() && data[end] != 0) ++end;
        if (end > start) {
            std::string part = toLowerAscii(std::string_view(
                reinterpret_cast<const char*>(data.data() + start), end - start));
            if (part.find(exeBase) != std::string::npos) return true;
        }
        start = end + 1;
    }
    return false;
}

bool matchWindowPid(ludashi::x11::WindowNode* w, int atomPid, std::uint32_t targetPid) {
    if (atomPid < 0 || targetPid == 0) return false;
    auto* prop = w->GetProperty(static_cast<std::uint32_t>(atomPid));
    if (!prop) return false;
    auto data = prop->GetData();
    if (data.size() < sizeof(std::uint32_t)) return false;
    std::uint32_t winPid{};
    std::memcpy(&winPid, data.data(), sizeof(winPid));
    return winPid == targetPid;
}

std::vector<jint> extractWindowIcon(ludashi::x11::DisplayRuntime& server,
                                    ludashi::x11::WindowNode* w,
                                    int atomNetIcon,
                                    int atomHints) {
    using namespace ludashi::x11;
    if (atomNetIcon >= 0) {
        if (auto* prop = w->GetProperty(static_cast<u32>(atomNetIcon))) {
            auto data = prop->GetData();
            size_t totalWords = data.size() / sizeof(u32);
            if (totalWords >= 3) {
                std::vector<u32> words(totalWords);
                std::memcpy(words.data(), data.data(), totalWords * sizeof(u32));
                size_t bestOffset = 0;
                u32 bestW = 0, bestH = 0;
                int bestScore = std::numeric_limits<int>::max();
                size_t off = 0;
                while (off + 2 <= totalWords) {
                    u32 iw = words[off];
                    u32 ih = words[off + 1];
                    if (iw == 0 || ih == 0 || iw > 256 || ih > 256) break;
                    size_t pixels = static_cast<size_t>(iw) * ih;
                    if (off + 2 + pixels > totalWords) break;
                    int dim = static_cast<int>(std::max(iw, ih));
                    int score = (dim < 24 ? 1000 : 0) + (dim >= 48 ? dim - 48 : 48 - dim);
                    if (score < bestScore) {
                        bestScore = score;
                        bestOffset = off + 2;
                        bestW = iw;
                        bestH = ih;
                    }
                    off += 2 + pixels;
                }
                if (bestW > 0 && bestH > 0) {
                    size_t count = static_cast<size_t>(bestW) * bestH;
                    std::vector<jint> out;
                    out.reserve(2 + count);
                    out.push_back(static_cast<jint>(bestW));
                    out.push_back(static_cast<jint>(bestH));
                    bool anyAlpha = false, anyRgb = false;
                    for (size_t i = 0; i < count; ++i) {
                        u32 px = words[bestOffset + i];
                        if (px & 0xFF000000u) anyAlpha = true;
                        if (px & 0x00FFFFFFu) anyRgb = true;
                        out.push_back(static_cast<jint>(px));
                    }
                    if (!anyAlpha && anyRgb) {
                        for (size_t i = 2; i < out.size(); ++i) {
                            out[i] = static_cast<jint>(static_cast<u32>(out[i]) | 0xFF000000u);
                        }
                    }
                    return out;
                }
            }
        }
    }

    if (atomHints >= 0) {
        if (auto* prop = w->GetProperty(static_cast<u32>(atomHints))) {
            auto data = prop->GetData();
            if (data.size() >= 8 * sizeof(u32)) {
                u32 hints[9]{};
                size_t wordsToCopy = std::min<size_t>(9, data.size() / sizeof(u32));
                std::memcpy(hints, data.data(), wordsToCopy * sizeof(u32));
                u32 flags = hints[0];
                u32 colorId = hints[3];
                u32 maskId = hints[7];
                if (colorId != 0 && (flags == 0 || (flags & (1u << 2)))) {
                    auto* colorObj = server.GetResource(colorId);
                    if (colorObj && colorObj->GetType() == ObjectKind::OffscreenImage) {
                        auto* color = colorObj->As<OffscreenImage>()->Image().get();
                        if (color && color->GetWidth() > 0 && color->GetHeight() > 0 &&
                            color->GetWidth() <= 256 && color->GetHeight() <= 256) {
                            u16 iw = color->GetWidth();
                            u16 ih = color->GetHeight();
                            std::vector<u8> colorBuf(static_cast<size_t>(iw) * ih * 4);
                            std::vector<u8> maskBuf;
                            bool hasMask = false;
                            try {
                                color->ReadPixels(colorBuf.data(), 0, 0, iw, ih, iw);
                                if (maskId != 0 && (flags == 0 || (flags & (1u << 5)))) {
                                    auto* maskObj = server.GetResource(maskId);
                                    if (maskObj && maskObj->GetType() == ObjectKind::OffscreenImage) {
                                        auto* mask = maskObj->As<OffscreenImage>()->Image().get();
                                        if (mask && mask->GetWidth() >= iw && mask->GetHeight() >= ih) {
                                            maskBuf.resize(static_cast<size_t>(iw) * ih * 4);
                                            mask->ReadPixels(maskBuf.data(), 0, 0, iw, ih, iw);
                                            hasMask = true;
                                        }
                                    }
                                }
                            } catch (...) {
                                return {};
                            }

                            size_t count = static_cast<size_t>(iw) * ih;
                            bool hasColorAlpha = false;
                            if (!hasMask && color->GetDepth() == 32) {
                                for (size_t i = 0; i < count; ++i) {
                                    if (colorBuf[i * 4 + 3] != 0) {
                                        hasColorAlpha = true;
                                        break;
                                    }
                                }
                            }
                            std::vector<jint> out;
                            out.reserve(2 + count);
                            out.push_back(static_cast<jint>(iw));
                            out.push_back(static_cast<jint>(ih));
                            for (size_t i = 0; i < count; ++i) {
                                u8 b = colorBuf[i * 4 + 0];
                                u8 g = colorBuf[i * 4 + 1];
                                u8 r = colorBuf[i * 4 + 2];
                                u8 a = 0xFF;
                                if (hasMask) {
                                    u8 m = maskBuf[i * 4 + 0] | maskBuf[i * 4 + 1] |
                                           maskBuf[i * 4 + 2] | maskBuf[i * 4 + 3];
                                    a = m ? 0xFF : 0x00;
                                } else if (color->GetDepth() == 32 && hasColorAlpha) {
                                    a = colorBuf[i * 4 + 3];
                                }
                                u32 argb = (static_cast<u32>(a) << 24) |
                                           (static_cast<u32>(r) << 16) |
                                           (static_cast<u32>(g) << 8) |
                                           static_cast<u32>(b);
                                out.push_back(static_cast<jint>(argb));
                            }
                            return out;
                        }
                    }
                }
            }
        }
    }
    return {};
}

void collectWindows(ludashi::x11::WindowNode* node, bool includeSelf, std::vector<ludashi::x11::WindowNode*>& out) {
    if (!node) return;
    if (includeSelf) out.push_back(node);
    for (auto* child : node->GetChildren()) collectWindows(child, true, out);
}
}

extern "C" JNIEXPORT jintArray JNICALL JNI_NAME(nativeWindowIcon)(JNIEnv* env, jclass, jlong handle, jint pid, jstring processName) {
    auto server = session(handle);
    if (!server) return nullptr;

    std::string exeBase;
    if (processName) {
        JavaString name(env, processName);
        if (name.text) {
            exeBase = toLowerAscii(name.text);
            if (exeBase.size() > 4 && exeBase.compare(exeBase.size() - 4, 4, ".exe") == 0) {
                exeBase.resize(exeBase.size() - 4);
            }
        }
    }

    std::vector<jint> packed;
    {
        auto lock = server->Lock();
        auto* root = server->Windows().GetRootWindow();
        if (!root) return nullptr;

        const auto& atoms = server->Atoms();
        const int atomPid = atoms.Find("_NET_WM_PID");
        const int atomClass = atoms.Find("WM_CLASS");
        const int atomHints = atoms.Find("WM_HINTS");
        const int atomNetIcon = atoms.Find("_NET_WM_ICON");
        if (atomHints < 0 && atomNetIcon < 0) return nullptr;

        std::vector<ludashi::x11::WindowNode*> candidates;
        collectWindows(root, false, candidates);

        if (pid > 0 && atomPid >= 0) {
            for (auto* w : candidates) {
                if (!matchWindowPid(w, atomPid, static_cast<std::uint32_t>(pid))) continue;
                packed = extractWindowIcon(*server, w, atomNetIcon, atomHints);
                if (!packed.empty()) break;
            }
        }
        if (packed.empty() && !exeBase.empty() && atomClass >= 0) {
            for (auto* w : candidates) {
                if (!matchWindowClass(w, atomClass, exeBase)) continue;
                packed = extractWindowIcon(*server, w, atomNetIcon, atomHints);
                if (!packed.empty()) break;
            }
        }
    }

    if (packed.empty()) return nullptr;
    auto array = env->NewIntArray(static_cast<jsize>(packed.size()));
    if (array) env->SetIntArrayRegion(array, 0, static_cast<jsize>(packed.size()), packed.data());
    return array;
}

