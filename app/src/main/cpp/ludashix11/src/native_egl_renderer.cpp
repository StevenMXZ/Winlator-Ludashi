#include "base/diagnostics.h"
#include "native_screen.h"
#include "native_backend_geometry.h"
#include "../../winlator/renderer/renderer_metrics.hpp"
#define EGL_EGLEXT_PROTOTYPES
#define GL_GLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <cstdio>
#include <unordered_set>
#include <unistd.h>
#ifdef __ANDROID__
#include "native_displayx_effects.h"
#include "../../winlator/renderer/egl_upscale_shaders.hpp"
#endif

#ifndef EGL_OPENGL_ES3_BIT
#define EGL_OPENGL_ES3_BIT 0x0040
#endif

namespace ludashi::x11 {
namespace {
void Require(bool value, const char *message) {
    if (!value)
        throw std::runtime_error(message);
}
GLuint Shader(GLenum kind, const char *source) {
    GLuint shader = glCreateShader(kind);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint compiled{};
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (!compiled) {
        glDeleteShader(shader);
        throw std::runtime_error("Cannot compile X++ EGL shader");
    }
    return shader;
}
class EGLNativeRenderer final : public NativeRenderer {
    struct Texture {
        GLuint name{};
        EGLImageKHR image{EGL_NO_IMAGE_KHR};
        AHardwareBuffer *buffer{};
        u64 revision{}, used{};
        int width{}, height{};
        GLint sampling{};
        std::weak_ptr<NativeDrawable> owner;
        std::weak_ptr<PresentTicket> lastWaitedTicket;
    };
    struct UpscaleProgram {
        GLuint program{};
        GLint rect{-1}, view{-1}, uvMax{-1}, tex{-1};
        GLint srcSize{-1}, outSize{-1}, sharpness{-1}, swap{-1};
        bool failed{};
    };
    static bool IsUpscalerMode(int m) { return m == 2 || m == 3 || m == 4 || m == 6; }
    static int UpscalerIndex(int m) {
        if (m == 2) return 0;
        if (m == 3) return 1;
        if (m == 4) return 2;
        if (m == 6) return 3;
        return -1;
    }
    int width, height, outerW{}, outerH{}, filter{};
    float upscaleSharpness{0.5f};
    bool gles31{};
    std::array<UpscaleProgram, 4> upscalePrograms{};
    NativeRendererConfig config;
    ANativeWindow *window{};
    EGLDisplay display{EGL_NO_DISPLAY};
    EGLConfig eglConfig{};
    EGLContext context{EGL_NO_CONTEXT};
    EGLSurface surface{EGL_NO_SURFACE};
    GLuint program{}, quadBuffer{};
    GLint rect{}, view{}, swap{}, alpha{}, uvMax{};
    bool fullscreen{}, cursorVisible{true};
    int stretchMode{};
    float zoom{1.f};
    u64 serial{};
#ifdef __ANDROID__
    DisplayXEffectProcessor effectProcessor;
#endif
    NativeMagnifierPan pan;
    NativeBackendGeometry geometry;
    std::unordered_map<u64, Texture> cpuTextures;
    std::unordered_map<AHardwareBuffer *, Texture> imports;
    std::mutex pendingMutex;
    std::deque<EGLSyncKHR> pending;
    metrics::Clock::time_point metricWindow{};
    uint64_t mFrames{}, mEntries{}, mEffectRuns{};
    metrics::TimingStat mDraw{}, mEffect{}, mSwap{};
    metrics::FrameGapTracker mGap{};
    bool mTraceActive{};
    void Delete(Texture &texture, bool current = true) {
        if (current && texture.name)
            glDeleteTextures(1, &texture.name);
        if (texture.image != EGL_NO_IMAGE_KHR)
            eglDestroyImageKHR(display, texture.image);
        if (texture.buffer)
            AHardwareBuffer_release(texture.buffer);
    }
    void Initialize() {
        if (context != EGL_NO_CONTEXT)
            return;
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        try {
            Require(display != EGL_NO_DISPLAY && eglInitialize(display, nullptr, nullptr),
                    "Cannot initialize X++ EGL");
            const EGLint attrs3[] = {EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
                                     EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
                                     EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                                     EGL_NONE};
            EGLint count{};
            bool chosen3 = eglChooseConfig(display, attrs3, &eglConfig, 1, &count) && count;
            if (chosen3) {
                const EGLint ctx3[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
                context = eglCreateContext(display, eglConfig, EGL_NO_CONTEXT, ctx3);
            }
            if (context == EGL_NO_CONTEXT) {
                const EGLint attrs2[] = {EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
                                         EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                                         EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                                         EGL_NONE};
                Require(eglChooseConfig(display, attrs2, &eglConfig, 1, &count) && count,
                        "No X++ EGL configuration");
                const EGLint ctx2[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
                context = eglCreateContext(display, eglConfig, EGL_NO_CONTEXT, ctx2);
                Require(context != EGL_NO_CONTEXT, "Cannot create X++ GLES2 context");
            }
        } catch (...) {
            if (display != EGL_NO_DISPLAY)
                eglTerminate(display);
            display = EGL_NO_DISPLAY;
            throw;
        }
    }
    void InitializeProgram() {
        if (program)
            return;
        constexpr const char *vertex = R"(#version 100
            precision highp float;
            attribute vec2 corner;
            uniform vec4 rect; uniform vec2 view; uniform vec2 uvMax;
            varying mediump vec2 uv;
            void main() {
                vec2 q = corner;
                vec2 p = rect.xy + q * rect.zw;
                gl_Position = vec4(p.x / view.x * 2. - 1., 1. - p.y / view.y * 2., 0., 1.);
                uv = q * uvMax;
            })";
        constexpr const char *fragment = R"(#version 100
            precision mediump float;
            uniform sampler2D image; uniform bool swapColors; uniform bool cursor;
            varying mediump vec2 uv;
            void main() {
                vec4 color = texture2D(image, uv);
                if (swapColors) color = color.bgra;
                if (!cursor) color.a = 1.;
                gl_FragColor = color;
            })";
        GLuint vs = Shader(GL_VERTEX_SHADER, vertex), fs{};
        try {
            fs = Shader(GL_FRAGMENT_SHADER, fragment);
        } catch (...) {
            glDeleteShader(vs);
            throw;
        }
        program = glCreateProgram();
        glAttachShader(program, vs);
        glAttachShader(program, fs);
        glBindAttribLocation(program, 0, "corner");
        glLinkProgram(program);
        glDeleteShader(vs);
        glDeleteShader(fs);
        GLint linked{};
        glGetProgramiv(program, GL_LINK_STATUS, &linked);
        if (!linked) {
            glDeleteProgram(program);
            program = 0;
            throw std::runtime_error("Cannot link X++ EGL compositor");
        }
        rect = glGetUniformLocation(program, "rect");
        view = glGetUniformLocation(program, "view");
        swap = glGetUniformLocation(program, "swapColors");
        alpha = glGetUniformLocation(program, "cursor");
        uvMax = glGetUniformLocation(program, "uvMax");
        constexpr float corners[] = {0, 0, 1, 0, 0, 1, 1, 1};
        glGenBuffers(1, &quadBuffer);
        glBindBuffer(GL_ARRAY_BUFFER, quadBuffer);
        glBufferData(GL_ARRAY_BUFFER, sizeof(corners), corners, GL_STATIC_DRAW);
        if (const char *ver = reinterpret_cast<const char *>(glGetString(GL_VERSION))) {
            int maj = 0, min = 0;
            if (const char *es = strstr(ver, "OpenGL ES ")) {
                if (sscanf(es + 10, "%d.%d", &maj, &min) == 2)
                    gles31 = (maj > 3) || (maj == 3 && min >= 1);
            }
        }
    }
#ifdef __ANDROID__
    UpscaleProgram *GetUpscaleProgram(int mode) {
        if (!gles31) return nullptr;
        const int idx = UpscalerIndex(mode);
        if (idx < 0) return nullptr;
        auto &up = upscalePrograms[idx];
        if (up.program) return &up;
        if (up.failed) return nullptr;
        constexpr const char *vertex310 = R"(#version 310 es
            precision highp float;
            layout(location = 0) in vec2 corner;
            uniform vec4 rect;
            uniform vec2 view;
            out highp vec2 vUV;
            void main() {
                vec2 p = rect.xy + corner * rect.zw;
                gl_Position = vec4(p.x / view.x * 2.0 - 1.0, 1.0 - p.y / view.y * 2.0, 0.0, 1.0);
                vUV = corner;
            })";
        const char *fragSrc = nullptr;
        if (mode == 2) fragSrc = egl_upscale::kSgsrFrag;
        else if (mode == 3) fragSrc = egl_upscale::kFsrFrag;
        else if (mode == 4) fragSrc = egl_upscale::kLanczosFrag;
        else if (mode == 6) fragSrc = egl_upscale::kLsrFrag;
        if (!fragSrc) { up.failed = true; return nullptr; }
        GLuint vs = 0, fs = 0;
        try {
            vs = Shader(GL_VERTEX_SHADER, vertex310);
            fs = Shader(GL_FRAGMENT_SHADER, fragSrc);
        } catch (...) {
            if (vs) glDeleteShader(vs);
            if (fs) glDeleteShader(fs);
            up.failed = true;
            return nullptr;
        }
        GLuint p = glCreateProgram();
        glAttachShader(p, vs);
        glAttachShader(p, fs);
        glLinkProgram(p);
        glDeleteShader(vs);
        glDeleteShader(fs);
        GLint linked{};
        glGetProgramiv(p, GL_LINK_STATUS, &linked);
        if (!linked) {
            glDeleteProgram(p);
            up.failed = true;
            return nullptr;
        }
        up.program = p;
        up.rect = glGetUniformLocation(p, "rect");
        up.view = glGetUniformLocation(p, "view");
        up.uvMax = glGetUniformLocation(p, "uUvMax");
        up.tex = glGetUniformLocation(p, "uTex");
        up.srcSize = glGetUniformLocation(p, "uSrcSize");
        up.outSize = glGetUniformLocation(p, "uOutSize");
        up.sharpness = glGetUniformLocation(p, "uSharpness");
        up.swap = glGetUniformLocation(p, "uSwapColors");
        return &up;
    }
#endif
    Texture &Upload(const sp<NativeDrawable> &d, const sp<const std::vector<u8>> &pixels, u64 revision,
                    AHardwareBuffer *overrideBuffer = nullptr) {
        auto *buffer = overrideBuffer ? overrideBuffer : d->HardwareBuffer();
        Texture &texture = buffer ? imports[buffer] : cpuTextures[d->ID()];
        if (!texture.name) {
            try {
                glGenTextures(1, &texture.name);
                glBindTexture(GL_TEXTURE_2D, texture.name);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                if (buffer) {
                    const EGLClientBuffer client = eglGetNativeClientBufferANDROID(buffer);
                    Require(client != nullptr, "Cannot access X++ EGL hardware buffer");
                    const EGLint attrs[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};
                    texture.image = eglCreateImageKHR(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID,
                                                      client, attrs);
                    Require(texture.image != EGL_NO_IMAGE_KHR, "Cannot import X++ EGL hardware buffer");
                    glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, texture.image);
                    Require(glGetError() == GL_NO_ERROR, "Cannot bind X++ EGL hardware buffer");
                    AHardwareBuffer_acquire(buffer);
                    texture.buffer = buffer;
                    AHardwareBuffer_Desc desc{};
                    AHardwareBuffer_describe(buffer, &desc);
                    texture.width = desc.width;
                    texture.height = desc.height;
                } else {
                    texture.width = d->GetWidth();
                    texture.height = d->GetHeight();
                    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, d->GetWidth(), d->GetHeight(), 0, GL_RGBA,
                                 GL_UNSIGNED_BYTE, nullptr);
                }
                Require(glGetError() == GL_NO_ERROR, "Cannot allocate X++ EGL texture");
            } catch (...) {
                Delete(texture);
                texture = {};
                throw;
            }
        } else {
            glBindTexture(GL_TEXTURE_2D, texture.name);
        }
        const GLint sampling = filter == 1 ? GL_NEAREST : GL_LINEAR;
        if (texture.sampling != sampling) {
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, sampling);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, sampling);
            texture.sampling = sampling;
        }
        if (!buffer && texture.revision != revision) {
            Require(bool(pixels), "Missing X++ EGL pixel snapshot");
            glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
            glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, d->GetWidth(), d->GetHeight(), GL_RGBA, GL_UNSIGNED_BYTE,
                            pixels->data());
            Require(glGetError() == GL_NO_ERROR, "Cannot upload X++ EGL texture");
            texture.revision = revision;
        }
        texture.used = serial;
        texture.owner = d;
        return texture;
    }
    void WaitAcquireFence(int fd) {
        if (fd < 0) return;
        const EGLint attrs[] = {EGL_SYNC_NATIVE_FENCE_FD_ANDROID, fd, EGL_NONE};
        EGLSyncKHR sync = eglCreateSyncKHR(display, EGL_SYNC_NATIVE_FENCE_ANDROID, attrs);
        if (sync != EGL_NO_SYNC_KHR) {
            if (eglWaitSyncKHR) eglWaitSyncKHR(display, sync, 0);
            eglDestroySyncKHR(display, sync);
        } else {
            close(fd);
        }
    }
    void Quad(const sp<NativeDrawable> &d, const sp<const std::vector<u8>> &pixels, u64 revision, int x,
              int y, bool cursor, const sp<PresentTicket> &ticket = {}) {
        AHardwareBuffer *targetBuffer = d->HardwareBuffer();
        int acquireFence = (ticket && ticket->acquireFence >= 0) ? ticket->acquireFence : -1;
        bool fxConsumedFence = false;
#ifdef __ANDROID__
        if (!cursor && targetBuffer) {
            bool consumed = false;
            int fxInFence = acquireFence >= 0 ? dup(acquireFence) : -1;
            const auto fxStart = mTraceActive ? metrics::Clock::now() : metrics::Clock::time_point{};
            auto fx = effectProcessor.Process(d->ID(), targetBuffer, d->GetWidth(), d->GetHeight(),
                                              d->HardwareBufferFormat(), fxInFence, &consumed, /*forceRgbaForBgra=*/false);
            if (fx.buffer) {
                if (fxInFence >= 0 && !consumed) close(fxInFence);
                fxConsumedFence = (fxInFence >= 0 && consumed);
                if (mTraceActive) {
                    mEffect.addSince(fxStart);
                    ++mEffectRuns;
                }
                targetBuffer = fx.buffer;
                WaitAcquireFence(fx.fence);
            } else if (fxInFence >= 0 && !consumed) {
                close(fxInFence);
            }
        }
#endif
        auto &texture = Upload(d, pixels, revision, targetBuffer);
        if (!cursor && acquireFence >= 0 && texture.lastWaitedTicket.lock() != ticket) {
            if (!fxConsumedFence) WaitAcquireFence(dup(acquireFence));
            texture.lastWaitedTicket = ticket;
        }
        const float dstW = d->GetWidth() * geometry.sx;
        const float dstH = d->GetHeight() * geometry.sy;
        const float uMax = float(d->GetWidth()) / texture.width;
        const float vMax = float(d->GetHeight()) / texture.height;
        const bool swapFlag = (!texture.buffer) != (config.swapRB && !cursor);
#ifdef __ANDROID__
        if (!cursor && IsUpscalerMode(filter) &&
            (dstW > float(d->GetWidth()) || dstH > float(d->GetHeight()))) {
            if (auto *up = GetUpscaleProgram(filter)) {
                glUseProgram(up->program);
                glUniform4f(up->rect, geometry.ox + x * geometry.sx, geometry.oy + y * geometry.sy, dstW, dstH);
                glUniform2f(up->view, outerW, outerH);
                glUniform2f(up->uvMax, uMax, vMax);
                glUniform1i(up->tex, 0);
                glUniform2f(up->srcSize, float(d->GetWidth()), float(d->GetHeight()));
                glUniform2f(up->outSize, dstW, dstH);
                glUniform1f(up->sharpness, upscaleSharpness);
                glUniform1i(up->swap, swapFlag ? 1 : 0);
                glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
                glUseProgram(program);
                return;
            }
        }
#endif
        glUniform4f(rect, geometry.ox + x * geometry.sx, geometry.oy + y * geometry.sy, dstW, dstH);
        glUniform2f(uvMax, uMax, vMax);
        // CPU X11 storage is BGRA. EGLImage imports carry their own AHB format.
        glUniform1i(swap, swapFlag);
        glUniform1i(alpha, cursor);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }
    size_t PollLocked(size_t limit) {
        size_t count{};
        while (count < limit && !pending.empty()) {
            const auto status = eglClientWaitSyncKHR(display, pending.front(), 0, 0);
            if (status == EGL_TIMEOUT_EXPIRED_KHR)
                break;
            Require(status == EGL_CONDITION_SATISFIED_KHR, "X++ EGL fence wait failed");
            eglDestroySyncKHR(display, pending.front());
            pending.pop_front();
            ++count;
        }
        return count;
    }

  public:
    EGLNativeRenderer(int w, int h, const NativeRendererConfig &options)
        : width(w), height(h), config(options) {}
    ~EGLNativeRenderer() override {
        try {
            Drain();
        } catch (...) {
        }
        if (display != EGL_NO_DISPLAY && context != EGL_NO_CONTEXT) {
            // A pbuffer also makes destruction safe after a detached Android surface.
            const EGLint attrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
            auto cleanup = eglCreatePbufferSurface(display, eglConfig, attrs);
            const bool current = eglMakeCurrent(display, cleanup, cleanup, context);
            for (auto &[id, t] : cpuTextures)
                Delete(t, current);
            for (auto &[id, t] : imports)
                Delete(t, current);
            if (current) {
                if (program)
                    glDeleteProgram(program);
                for (auto &up : upscalePrograms) {
                    if (up.program) { glDeleteProgram(up.program); up.program = 0; }
                }
                if (quadBuffer)
                    glDeleteBuffers(1, &quadBuffer);
            }
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            if (cleanup != EGL_NO_SURFACE)
                eglDestroySurface(display, cleanup);
        }
        if (surface != EGL_NO_SURFACE)
            eglDestroySurface(display, surface);
#ifdef __ANDROID__
        effectProcessor.Reset();
#endif
        if (context != EGL_NO_CONTEXT)
            eglDestroyContext(display, context);
        if (display != EGL_NO_DISPLAY)
            eglTerminate(display);
        if (window)
            ANativeWindow_release(window);
    }
    void Surface(ANativeWindow *next) override {
        if (surface != EGL_NO_SURFACE) {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            eglDestroySurface(display, surface);
            surface = EGL_NO_SURFACE;
        }
        if (window)
            ANativeWindow_release(window);
        window = next;
        if (!next)
            return;
        Initialize();
        EGLint format{};
        eglGetConfigAttrib(display, eglConfig, EGL_NATIVE_VISUAL_ID, &format);
        ANativeWindow_setBuffersGeometry(window, 0, 0, format);
        surface = eglCreateWindowSurface(display, eglConfig, window, nullptr);
        Require(surface != EGL_NO_SURFACE && eglMakeCurrent(display, surface, surface, context),
                "Cannot attach X++ EGL surface");
        eglSwapInterval(display, 1); // Preserve the legacy EGL compositor swap behavior.
        InitializeProgram();
    }
    bool Draw(NativeFrame &frame, const NativeFrameLatch &latch) override {
        if (surface == EGL_NO_SURFACE)
            return false;
        const bool trace = frame.diagnostics;
        mTraceActive = trace;
        const auto frameStart = trace ? metrics::Clock::now() : metrics::Clock::time_point{};
        bool submitted = false;
        struct FailedDraw {
            bool &submitted;
            ~FailedDraw() {
                if (!submitted)
                    glFinish();
            }
        } guard{submitted};
        if (latch)
            latch(frame);
        ++serial;
        outerW = ANativeWindow_getWidth(window);
        outerH = ANativeWindow_getHeight(window);
        if (outerW <= 0 || outerH <= 0)
            return false;
        geometry.Update(outerW, outerH, width, height, fullscreen || stretchMode == 1, zoom,
                        frame.cursorX, frame.cursorY, pan, stretchMode == 2);
        glViewport(0, 0, outerW, outerH);
        glDisable(GL_SCISSOR_TEST);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        glEnable(GL_SCISSOR_TEST);
        glScissor(geometry.left, outerH - geometry.bottom, geometry.right - geometry.left,
                  geometry.bottom - geometry.top);
        glUseProgram(program);
        glUniform2f(view, outerW, outerH);
        glActiveTexture(GL_TEXTURE0);
        glBindBuffer(GL_ARRAY_BUFFER, quadBuffer);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_BLEND);
        for (const auto &e : frame.entries) {
            if (trace) ++mEntries;
            Quad(e.drawable, e.pixels, e.revision, e.x, e.y, false, e.ticket);
        }
        if (cursorVisible && frame.cursor && frame.cursorPixels) {
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            Quad(frame.cursor, frame.cursorPixels, frame.cursor->Revision(), frame.cursorX, frame.cursorY,
                 true);
        }
        const auto swapStart = trace ? metrics::Clock::now() : metrics::Clock::time_point{};
        if (trace) mDraw.add(metrics::elapsedNs(frameStart, swapStart));
        auto fence = eglCreateSyncKHR(display, EGL_SYNC_FENCE_KHR, nullptr);
        Require(fence != EGL_NO_SYNC_KHR, "Cannot create X++ EGL retirement fence");
        if (!eglSwapBuffers(display, surface)) {
            eglDestroySyncKHR(display, fence);
            throw std::runtime_error("X++ EGL swap failed");
        }
        if (trace) {
            const auto now = metrics::Clock::now();
            mSwap.add(metrics::elapsedNs(swapStart, now));
            mGap.record(now);
            ++mFrames;
            if (metricWindow.time_since_epoch().count() == 0) metricWindow = now;
            const double seconds = std::chrono::duration<double>(now - metricWindow).count();
            if (seconds >= 1.0) {
                diagnostics::Write(diagnostics::Severity::Info,
                    "X11EGLMetrics seconds={:.2f} frames={} fps={:.1f} entries={} "
                    "effect_runs={} effect_us(avg/max)={:.1f}/{:.1f} upscaler={} "
                    "draw_us(avg/max)={:.1f}/{:.1f} swap_us(avg/max)={:.1f}/{:.1f} "
                    "frame_gap_max_ms={:.2f} p95_ms={}",
                    seconds, mFrames, double(mFrames) / seconds, mEntries,
                    mEffectRuns, mEffect.avgUs(), mEffect.maxUs(), filter,
                    mDraw.avgUs(), mDraw.maxUs(), mSwap.avgUs(), mSwap.maxUs(),
                    mGap.maxMs(), mGap.percentileMs(0.95));
                metricWindow = now;
                mFrames = mEntries = mEffectRuns = 0;
                mDraw.reset(); mEffect.reset(); mSwap.reset();
                mGap.resetWindow();
            }
        }
        {
            std::lock_guard lock(pendingMutex);
            pending.push_back(fence);
        }
        const auto prune = [&](auto &cache) {
            for (auto i = cache.begin(); i != cache.end();) {
                if (i->second.owner.expired() || serial - i->second.used > 32) {
                    Delete(i->second);
                    i = cache.erase(i);
                } else
                    ++i;
            }
        };
        prune(cpuTextures);
        prune(imports);
        submitted = true;
        return true;
    }
    bool ReadyToDraw() const override {
        auto *self = const_cast<EGLNativeRenderer *>(this);
        std::lock_guard lock(self->pendingMutex);
        return self->pending.size() < 3;
    }
    size_t PollCompleted(size_t limit) override {
        std::lock_guard lock(pendingMutex);
        return PollLocked(limit);
    }
    size_t WaitCompleted(size_t limit) override {
        EGLSyncKHR fence;
        {
            std::lock_guard lock(pendingMutex);
            if (!limit || pending.empty())
                return 0;
            fence = pending.front();
        }
        const auto status = eglClientWaitSyncKHR(display, fence, 0, 10000000);
        Require(status == EGL_CONDITION_SATISFIED_KHR || status == EGL_TIMEOUT_EXPIRED_KHR,
                "X++ EGL fence wait failed");
        return PollCompleted(limit);
    }
    size_t Drain() override {
        size_t count{};
        for (;;) {
            {
                std::lock_guard lock(pendingMutex);
                if (pending.empty())
                    return count;
            }
            count += WaitCompleted(1);
        }
    }
    void Options(bool fs, bool visible, int, float, float value) override {
        fullscreen = fs;
        cursorVisible = visible;
        if (zoom != value)
            pan.Reset();
        zoom = value;
    }
    void VisualOptions(const NativeVisualOptions &options) override {
        filter = (options.filter == 1 || IsUpscalerMode(options.filter)) ? options.filter : 0;
        upscaleSharpness = std::clamp(options.sharpness, 0.0f, 1.0f);
        const int nextStretch = std::clamp(options.stretch, 0, 2);
        if (stretchMode != nextStretch) {
            stretchMode = nextStretch;
#ifdef __ANDROID__
            effectProcessor.SetSoftStretch(stretchMode == 1);
#endif
        }
    }
#ifdef __ANDROID__
    void SetScreenEffects(const std::string &csv) override {
        effectProcessor.SetEffects(csv);
    }
    void SetTonemap(int curve, float brightness, float exposure, float contrast, float saturation, float gamma) override {
        effectProcessor.SetTonemap({curve, brightness, exposure, contrast, saturation, gamma});
    }
#endif
    NativeVisualState VisualState() const override {
        return {surface != EGL_NO_SURFACE, false, false, 0};
    }
};
} // namespace
std::unique_ptr<NativeRenderer> CreateNativeEGLRenderer(u16 w, u16 h, const NativeRendererConfig &config) {
    return std::make_unique<EGLNativeRenderer>(w, h, config);
}
} // namespace ludashi::x11
