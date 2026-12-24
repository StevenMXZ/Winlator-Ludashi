#include <jni.h>
#include <android/native_window_jni.h>
#include "core/display_runtime.h"
#include "core/key_state.h"
#include "core/pointer_input.h"
#include "core/window_node.h"
#include "core/window_tree.h"
#include "core/atom_catalog.h"
#include "core/pointer_sprite.h"
#include "native_screen.h"
#include <map>

namespace {
std::mutex sessions_mutex;
std::map<jlong, std::shared_ptr<ludashi::x11::DisplayRuntime>> sessions;
jlong next_session = 1;
std::shared_ptr<ludashi::x11::DisplayRuntime> session(jlong handle) {
    std::lock_guard lock(sessions_mutex);
    auto i = sessions.find(handle); return i == sessions.end() ? nullptr : i->second;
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
    { std::lock_guard lock(sessions_mutex); auto i = sessions.find(handle);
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
    options.frameGenEngine = engine == 1 ? 1 : 0;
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
