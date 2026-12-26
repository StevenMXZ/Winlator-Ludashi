#include "egl.hpp"
#include "egl_upscale_shaders.hpp"
#include "effect_composer.hpp"
#include "renderer_metrics.hpp"
#include <cstdio>
#include <cstring>
#include <unistd.h>

#define LOG_TAG "EGLRenderer"
#define printf(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

void EGLRenderer::start() {
    renderingThread = std::thread(&EGLRenderer::renderingThreadLoop, this);
}

void EGLRenderer::queueEvent(std::function<void()> func) {
    auto lock = renderLock.lock();
    eventQueue.push(func);
    renderLock.notify();
}

void EGLRenderer::requestRenderer() {
    auto lock = renderLock.lock();
    requestUpdate = true;
    renderLock.notify();
}

void EGLRenderer::createSurface(ANativeWindow *window) {
    auto lock = renderLock.lock();
    if (stopped) {
        if (window) ANativeWindow_release(window);
        return;
    }
    if (this->window && this->window != window) ANativeWindow_release(this->window);
    this->window = window;
    state = State::CREATE_SURFACE;
    renderLock.notify();
    renderLock.wait(lock, [&]{ return stopped || state == State::NONE; });
}

void EGLRenderer::destroySurface() {
    auto lock = renderLock.lock();
    if (stopped) return;
    ANativeWindow *oldWindow = this->window;
    this->window = nullptr;
    state = State::DESTROY_SURFACE;
    renderLock.notify();
    renderLock.wait(lock, [&]{ return stopped || state == State::NONE; });
    if (oldWindow) ANativeWindow_release(oldWindow);
}

void EGLRenderer::changeSurface(int width, int height) {
    auto lock = renderLock.lock();
    if (stopped) return;
    this->surfaceWidth = width;
    this->surfaceHeight = height;
    state = State::CHANGE_SURFACE;
    renderLock.notify();
    renderLock.wait(lock, [&]{ return stopped || state == State::NONE; });
}

void EGLRenderer::stop() {
    {
        auto lock = renderLock.lock();
        stopped = true;
        renderLock.notify();
    }
    if (renderingThread.joinable()) renderingThread.join();
    if (this->window) {
        ANativeWindow_release(this->window);
        this->window = nullptr;
    }
}

void EGLRenderer::pause() {
    auto lock = renderLock.lock();
    if (stopped) return;
    state = State::PAUSE;
    renderLock.notify();
    renderLock.wait(lock, [&]{ return stopped || state == State::NONE; });
}

void EGLRenderer::resume() {
    auto lock = renderLock.lock();
    if (stopped) return;
    state = State::RESUME;
    renderLock.notify();
    renderLock.wait(lock, [&]{ return stopped || state == State::NONE; });
}

void EGLRenderer::renderingThreadLoop() {
    bool createEGLSurface = false;
    bool surfaceChanged = false;
    bool hasSurface = false;
    bool paused = false;
    bool badSurface = false;
    bool badContext = false;
    int w = 0;
    int h = 0;
    
    this->env = cache->getEnv();
    
    while (true) {
        std::function<void()> func = nullptr;
        bool requestRender = false;
        bool sizeChanged = false;
        
        auto lock = renderLock.lock();
        renderLock.wait(lock, [&]{ 
            if (paused) {
                return stopped || state != State::NONE || !eventQueue.empty();
            } else {
                return stopped || state != State::NONE || !eventQueue.empty() || requestUpdate;
            } 
        });
        
        if (stopped) {
            printf("Stopping renderingThread");
            renderLock.notify();
            lock.unlock();
            if (display != EGL_NO_DISPLAY) {
                if (context != EGL_NO_CONTEXT && surface != EGL_NO_SURFACE) {
                    eglMakeCurrent(display, surface, surface, context);
                    for (auto &up : upscalePrograms) {
                        if (up.program) { glDeleteProgram(up.program); up.program = 0; }
                        if (up.vbo) { glDeleteBuffers(1, &up.vbo); up.vbo = 0; }
                    }
                }
                eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
                if (surface != EGL_NO_SURFACE) destroyEGLSurface();
                if (context != EGL_NO_CONTEXT) destroyEGLContext();
            }
            delete drawableShader;
            drawableShader = nullptr;
            cache->detachEnv(env);
            return;
        }
        
        if (!eventQueue.empty()) {
            func = eventQueue.front();
            eventQueue.pop();
            lock.unlock();
            func();
            continue;
        }

        State currState = state;
        state = State::NONE;
        
        if (currState == State::PAUSE) {
            printf("Received state PAUSE");
            paused = true;
            renderLock.notify();
        }
            
        if (currState == State::RESUME) {
            printf("Received state RESUME");
            paused = false;
            renderLock.notify();
        }
        
        if (badSurface || badContext) {
            printf("Invalidating current context and surface");
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        
        if (badContext) {
            printf("Destroying invalid context");
            destroyEGLContext();
            badContext = false;
        }
        
        if (badSurface) {
            printf("Destroying invalid surface");
            destroyEGLSurface();
            badSurface = false;
        }
        
        if (currState == State::CREATE_SURFACE) {
            printf("Received state CREATE_SURFACE");
            hasSurface = true;
            renderLock.notify();
        }
            
        if (currState == State::CHANGE_SURFACE) {
            printf("Received state CHANGE_SURFACE");
            viewTransformation.update(surfaceWidth, surfaceHeight, windowManager->getRootWindow()->width, windowManager->getRootWindow()->height);    
            viewportNeedsUpdate = true;
            surfaceChanged = true;
            sizeChanged = true;
            requestUpdate = true;
            renderLock.notify();
        }
            
        if (currState == State::DESTROY_SURFACE) {
            printf("Received state DESTROY_SURFACE");
            hasSurface = false;
            surfaceChanged = false;
            badSurface = true;
            renderLock.notify();
        }
            
        if (requestUpdate && hasSurface && surfaceChanged && !badSurface && !badContext && !paused) {
            if (context == EGL_NO_CONTEXT) init();
            if (surface == EGL_NO_SURFACE) createEGLSurface = true;
            requestRender = requestUpdate;
            requestUpdate = false;
        }
        
        lock.unlock();
        
        if (createEGLSurface) {
            this->createEGLSurface(this->window);
            createEGLSurface = false;
        }
        
        if (sizeChanged) {
            printf("Redrawing screen after surface changed");
            requestRender = false;
            EGLBoolean ret = drawFrame();
            if (ret == EGL_FALSE) {
                printf("Failed to redraw screen");
                int error = eglGetError();
                if (error == EGL_BAD_SURFACE) badSurface = true;
                else if (error == EGL_CONTEXT_LOST) badContext = true;
            }
        }
        
        if (requestRender) {
            EGLBoolean ret = drawFrame();
            if (ret == EGL_FALSE) {
                printf("Failed to draw frame");
                int error = eglGetError();
                if (error == EGL_BAD_SURFACE) badSurface = true;
                else if (error == EGL_CONTEXT_LOST) badContext = true;
            }
        }
    }
}

namespace {
struct EglPerfState {
    ludashi::metrics::Clock::time_point window{};
    uint64_t frames{}, windows{}, effectRuns{};
    ludashi::metrics::TimingStat draw{}, effect{}, swap{};
    ludashi::metrics::FrameGapTracker gap{};
    void reset() {
        frames = windows = effectRuns = 0;
        draw.reset(); effect.reset(); swap.reset();
        gap.resetWindow();
    }
};
thread_local EglPerfState gEglPerf;
}

EGLBoolean EGLRenderer::drawFrame() {
    const bool trace = diagnosticsEnabled.load(std::memory_order_relaxed);
    const auto frameStart = trace ? ludashi::metrics::Clock::now() : ludashi::metrics::Clock::time_point{};
    if (toggleFullscreen) {
        fullscreen = !fullscreen;
        toggleFullscreen = false;
        viewportNeedsUpdate = true;
    }
        
    if (viewportNeedsUpdate && magnifierEnabled) {
        if (fullscreen) {
            glViewport(0, 0, surfaceWidth, surfaceHeight);
        }
        else {
            glViewport(viewTransformation.viewOffsetX, viewTransformation.viewOffsetY, viewTransformation.viewWidth, viewTransformation.viewHeight);
        }
            
        viewportNeedsUpdate = false;
    }
    
    glClear(GL_COLOR_BUFFER_BIT);
        
    if (magnifierEnabled) {
        float pointerX = 0;
        float pointerY = 0;
        float magnifierZoom = !screenOffsetYRelativeToCursor ? this->magnifierZoom : 1.0f;

        if (magnifierZoom != 1.0f) {
            pointerX = std::clamp(cursorManager->pointer.posX * magnifierZoom - windowManager->getRootWindow()->width * 0.5f, 0.0f, windowManager->getRootWindow()->width * std::abs(1.0f - magnifierZoom));
        }

        if (screenOffsetYRelativeToCursor || magnifierZoom != 1.0f) {
            float scaleY = magnifierZoom != 1.0f ? std::abs(1.0f - magnifierZoom) : 0.5f;
            float offsetY = windowManager->getRootWindow()->height * (screenOffsetYRelativeToCursor ? 0.25f : 0.5f);
            pointerY = std::clamp(cursorManager->pointer.posY * magnifierZoom - offsetY, 0.0f, windowManager->getRootWindow()->height * scaleY);
        }
        
        XForm::makeTransform(tmpXForm2, -pointerX, -pointerY, magnifierZoom, magnifierZoom, 0.0f);
    } else {
        if (!fullscreen) {
            int pointerY = 0;
            if (screenOffsetYRelativeToCursor) {
                uint16_t halfScreenHeight = (uint16_t)(windowManager->getRootWindow()->height / 2);
                pointerY = std::clamp<int>(cursorManager->pointer.posY - halfScreenHeight / 2, 0, halfScreenHeight);
            }
            
            XForm::makeTransform(tmpXForm2, viewTransformation.sceneOffsetX, viewTransformation.sceneOffsetY - pointerY, viewTransformation.sceneScaleX, viewTransformation.sceneScaleY, 0.0f);
            glEnable(GL_SCISSOR_TEST);
            glScissor(viewTransformation.viewOffsetX, viewTransformation.viewOffsetY, viewTransformation.viewWidth, viewTransformation.viewHeight);
            
        } else {
            XForm::identity(tmpXForm2);
        }
    }
    
    drawableShader->use();
    glUniform2f(drawableShader->getUniformLoc("viewSize"), windowManager->getRootWindow()->width, windowManager->getRootWindow()->height);
        
    renderWindows();
    if (cursorVisible) renderCursor();
    
    drawableShader->disable();
        
    if (!magnifierEnabled && !fullscreen) {
        glDisable(GL_SCISSOR_TEST);
    }
    
    const auto swapStart = trace ? ludashi::metrics::Clock::now() : ludashi::metrics::Clock::time_point{};
    if (trace) gEglPerf.draw.add(ludashi::metrics::elapsedNs(frameStart, swapStart));
    EGLBoolean ret = eglSwapBuffers(display, surface);
    if (trace) {
        const auto now = ludashi::metrics::Clock::now();
        gEglPerf.swap.add(ludashi::metrics::elapsedNs(swapStart, now));
        gEglPerf.gap.record(now);
        ++gEglPerf.frames;
        if (gEglPerf.window.time_since_epoch().count() == 0) gEglPerf.window = now;
        const double seconds = std::chrono::duration<double>(now - gEglPerf.window).count();
        if (seconds >= 1.0) {
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG,
                "EGLMetrics seconds=%.2f frames=%llu fps=%.1f windows=%llu "
                "effect_runs=%llu effect_us(avg/max)=%.1f/%.1f upscaler=%d "
                "draw_us(avg/max)=%.1f/%.1f swap_us(avg/max)=%.1f/%.1f "
                "frame_gap_max_ms=%.2f p95_ms=%u",
                seconds, (unsigned long long)gEglPerf.frames, double(gEglPerf.frames) / seconds,
                (unsigned long long)gEglPerf.windows, (unsigned long long)gEglPerf.effectRuns,
                gEglPerf.effect.avgUs(), gEglPerf.effect.maxUs(),
                upscalerMode.load(std::memory_order_relaxed),
                gEglPerf.draw.avgUs(), gEglPerf.draw.maxUs(),
                gEglPerf.swap.avgUs(), gEglPerf.swap.maxUs(),
                gEglPerf.gap.maxMs(), gEglPerf.gap.percentileMs(0.95));
            gEglPerf.window = now;
            gEglPerf.reset();
        }
    }
    return ret;
}
    
void EGLRenderer::renderWindows() {
    for (const auto& renderableWindow : renderableWindows) {
        if (renderableWindow == nullptr) continue;
        
        auto window = renderableWindow->window;
        if (!window) continue;
        if (!window->hasContent && !window->hasExternalContents()) continue;
        if (window->isHidden()) continue;
        
            
        if (window->hasExternalContents())
            renderDrawable(window->externalContent, renderableWindow->rootX, renderableWindow->rootY, true);
        else
            renderDrawable(window->drawable.get(), renderableWindow->rootX, renderableWindow->rootY, true);
    }
}

void EGLRenderer::renderCursor() {
    jobject pointWindowObj = env->CallObjectMethod(xServer->inputDeviceManager, cache->getPointWindow);
    Window *pointWindow = nullptr;
    if (pointWindowObj != nullptr) {
        jint id = env->GetIntField(pointWindowObj, cache->windowID);
        env->DeleteLocalRef(pointWindowObj);
        pointWindow = windowManager->getWindow(id);
    }
    auto cursor = (pointWindow != nullptr) ? pointWindow->cursor : nullptr;
    int x = std::clamp(cursorManager->pointer.posX, 0, windowManager->getRootWindow()->width - 1);
    int y = std::clamp(cursorManager->pointer.posY, 0, windowManager->getRootWindow()->height - 1);

    if (cursor != nullptr) {
        if (cursor->visible)
            renderDrawable(cursor->image.get(), x - cursor->hotspotX, y - cursor->hotspotY, false);
    }    
    else {
        renderDrawable(cursorManager->getRootCursor()->image.get(), x, y, false);
    }        
}

void EGLRenderer::renderDrawable(Drawable *drawable, int x, int y, bool isWindow) {
    if (drawable == nullptr || drawable->ahb == nullptr) return;
    const bool trace = isWindow && diagnosticsEnabled.load(std::memory_order_relaxed);
    if (trace) ++gEglPerf.windows;

    if (drawable->glTexture == nullptr) {
        drawable->glTexture = allocateTextureDirect(drawable->ahb);
    } else if (drawable->glTexture->sizeChanged) {
        reallocateTextureDirect(drawable->glTexture, drawable->ahb);
        if (drawable->glTexture)
            drawable->glTexture->sizeChanged = false;
    }

    auto *glTexture = drawable->glTexture.get();
    const bool swapColors = !drawable->isDirectContent && drawable->format == AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    int syncFd = -1;

    if (isWindow && effectComposer) {
        const auto fxStart = trace ? ludashi::metrics::Clock::now() : ludashi::metrics::Clock::time_point{};
        auto effect = effectComposer->apply(drawable, this);
        if (effect.first) {
            glTexture = effect.first;
            syncFd = effect.second;
            if (trace) {
                gEglPerf.effect.addSince(fxStart);
                ++gEglPerf.effectRuns;
            }
        }
    }

    if (glTexture) {
        const int drawW = glTexture->width > 0 ? glTexture->width : drawable->width;
        const int drawH = glTexture->height > 0 ? glTexture->height : drawable->height;
        XForm::set(tmpXForm1, x, y, drawW, drawH);
        XForm::multiply(tmpXForm1, tmpXForm1, tmpXForm2);

        if (syncFd > -1) {
            EGLint attribs[] = { EGL_SYNC_NATIVE_FENCE_FD_ANDROID, syncFd, EGL_NONE };
            EGLSyncKHR sync = eglCreateSyncKHR(display, EGL_SYNC_NATIVE_FENCE_ANDROID, attribs);
            if (sync != EGL_NO_SYNC_KHR) {
                eglWaitSyncKHR(display, sync, 0);
                eglDestroySyncKHR(display, sync);
            } else {
                close(syncFd);
            }
        }

        renderDrawable(glTexture, 6, tmpXForm1, isWindow, swapColors, drawable->width, drawable->height);
    }
}

void EGLRenderer::updateScene() {
    renderableWindows.clear();
    collectRenderableWindows(windowManager->getRootWindow(), windowManager->getRootWindow()->x, windowManager->getRootWindow()->y);
}

void EGLRenderer::collectRenderableWindows(Window *window, int x, int y) {
    if (!window->mapped || !window->inputOutput) return;
    
    if (window != windowManager->getRootWindow()) {
        bool viewable = env->CallBooleanMethod(window->attributes, cache->windowAttributesIsEnabled);
        bool renderable = window->width > 1 && window->height > 1;

        if (viewable && renderable) {
            auto renderableWindow = std::make_unique<struct RenderableWindow>();
            renderableWindow->rootX = x;
            renderableWindow->rootY = y;
            renderableWindow->window = window;
            renderableWindows.push_back(std::move(renderableWindow));
        }    
    }

    for (const auto& child : window->children) {
        collectRenderableWindows(child, child->x + x, child->y + y);
    }
}

void EGLRenderer::updateWindowPosition(Window* window) {
    for (auto& renderableWindow : renderableWindows) {
        if (renderableWindow->window == window) {
            renderableWindow->rootX = window->getRootX();
            renderableWindow->rootY = window->getRootY();
            break;
        }
    }
}

void EGLRenderer::init() {
    EGLBoolean result;
    
    display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display == EGL_NO_DISPLAY) {
        printf("Failed to get default display");
        return;
    }    
        
    EGLint major, minor;
    result = eglInitialize(display, &major, &minor);
    if (result != EGL_TRUE) {
        printf("Failed to initialize egl");
        return;
    }
    
    printf("Initialized egl major %d minor %d", major, minor);
    
    int num_configs;
    
    const EGLint attrib_list[] = {
        EGL_RED_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 0,
        EGL_STENCIL_SIZE, 0,
        EGL_NONE
    };
    
    result = eglChooseConfig(display, attrib_list, &config, 1, &num_configs);
    if (result != EGL_TRUE || num_configs < 0) {
        printf("Failed to find suitable egl config");
        return;
    }
    
    const EGLint ctx_attrib_list3[] = {
        EGL_CONTEXT_CLIENT_VERSION, 3,
        EGL_NONE
    };
    const EGLint ctx_attrib_list2[] = {
        EGL_CONTEXT_CLIENT_VERSION, 2,
        EGL_NONE
    };
    
    eglBindAPI(EGL_OPENGL_ES_API);
    
    context = eglCreateContext(display, config, EGL_NO_CONTEXT, ctx_attrib_list3);
    if (context == EGL_NO_CONTEXT) {
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, ctx_attrib_list2);
    }
    if (context == EGL_NO_CONTEXT) {
        printf("Failed to create egl context");
        return;
    }
    
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, context);

    if (const char *ver = reinterpret_cast<const char *>(glGetString(GL_VERSION))) {
        int maj = 0, min = 0;
        if (const char *es = strstr(ver, "OpenGL ES ")) {
            if (sscanf(es + 10, "%d.%d", &maj, &min) == 2)
                gles31 = (maj > 3) || (maj == 3 && min >= 1);
        }
    }
    
    drawableShader = new DrawableShader();
}

void EGLRenderer::createEGLSurface(ANativeWindow *window) {
    EGLBoolean result;
    
    surface = eglCreateWindowSurface(display, config, window, nullptr);
    if (surface == EGL_NO_SURFACE) {
        printf("Failed to create window surface");
        return;
    }
    
    result = eglMakeCurrent(display, surface, surface, context);
    if (result != EGL_TRUE) {
        printf("Failed to make context current");
        return;
    }

    glFrontFace(GL_CCW);
    glDisable(GL_CULL_FACE);

    glDisable(GL_DEPTH_TEST);
    glDepthMask(false);

    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
}

static GLuint compileEglShader(GLenum type, const char *src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        glDeleteShader(s);
        return 0;
    }
    return s;
}

EGLRenderer::UpscaleProgram *EGLRenderer::getUpscaleProgram(int mode) {
    if (!gles31) return nullptr;
    int idx = (mode == 2) ? 0 : (mode == 3) ? 1 : (mode == 4) ? 2 : (mode == 6) ? 3 : -1;
    if (idx < 0) return nullptr;
    auto &up = upscalePrograms[idx];
    if (up.program) return &up;
    if (up.failed) return nullptr;

    static constexpr const char *kVert310 = R"GLSL(#version 310 es
        precision highp float;
        uniform float xform[6];
        uniform vec2 viewSize;
        layout(location = 0) in vec2 position;
        out highp vec2 vUV;
        vec2 applyXForm(vec2 p, float m[6]) {
            return vec2(m[0] * p.x + m[2] * p.y + m[4], m[1] * p.x + m[3] * p.y + m[5]);
        }
        void main() {
            vUV = position;
            vec2 pos = applyXForm(position, xform);
            gl_Position = vec4(2.0 * pos.x / viewSize.x - 1.0, 1.0 - 2.0 * pos.y / viewSize.y, 0.0, 1.0);
        })GLSL";

    const char *fragSrc = (mode == 2) ? egl_upscale::kSgsrFrag
                        : (mode == 3) ? egl_upscale::kFsrFrag
                        : (mode == 4) ? egl_upscale::kLanczosFrag
                        : (mode == 6) ? egl_upscale::kLsrFrag : nullptr;
    if (!fragSrc) { up.failed = true; return nullptr; }

    GLuint vs = compileEglShader(GL_VERTEX_SHADER, kVert310);
    GLuint fs = vs ? compileEglShader(GL_FRAGMENT_SHADER, fragSrc) : 0;
    if (!vs || !fs) {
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
    GLint linked = 0;
    glGetProgramiv(p, GL_LINK_STATUS, &linked);
    if (!linked) {
        glDeleteProgram(p);
        up.failed = true;
        return nullptr;
    }

    static constexpr float kQuad[8] = {0.f, 0.f, 0.f, 1.f, 1.f, 0.f, 1.f, 1.f};
    glGenBuffers(1, &up.vbo);
    glBindBuffer(GL_ARRAY_BUFFER, up.vbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(kQuad), kQuad, GL_STATIC_DRAW);
    glBindBuffer(GL_ARRAY_BUFFER, 0);

    up.program = p;
    up.viewSize = glGetUniformLocation(p, "viewSize");
    up.xform = glGetUniformLocation(p, "xform");
    up.tex = glGetUniformLocation(p, "uTex");
    up.srcSize = glGetUniformLocation(p, "uSrcSize");
    up.outSize = glGetUniformLocation(p, "uOutSize");
    up.uvMax = glGetUniformLocation(p, "uUvMax");
    up.sharpness = glGetUniformLocation(p, "uSharpness");
    up.swapColors = glGetUniformLocation(p, "uSwapColors");
    return &up;
}

void EGLRenderer::renderDrawable(GLTexture *texture, int length, float xform[], bool isFromWindow, bool swapColors, int srcW, int srcH) {
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, texture->id);

    const int mode = upscalerMode.load(std::memory_order_relaxed);
    const int activeSrcW = srcW > 0 ? srcW : texture->width;
    const int activeSrcH = srcH > 0 ? srcH : texture->height;
    const auto *root = windowManager ? windowManager->getRootWindow() : nullptr;
    const float vw = root && root->width > 0 ? float(root->width) : float(surfaceWidth);
    const float vh = root && root->height > 0 ? float(root->height) : float(surfaceHeight);
    const float outW = std::hypot(xform[0], xform[1]) * (vw > 0.f ? float(surfaceWidth) / vw : 1.f);
    const float outH = std::hypot(xform[2], xform[3]) * (vh > 0.f ? float(surfaceHeight) / vh : 1.f);
    const bool isUpscaleMode = (mode == 2 || mode == 3 || mode == 4 || mode == 6);

    if (isFromWindow && isUpscaleMode && activeSrcW > 0 && activeSrcH > 0 &&
        (outW > float(activeSrcW) || outH > float(activeSrcH))) {
        if (auto *up = getUpscaleProgram(mode)) {
            const float uMax = texture->width > 0 ? float(activeSrcW) / float(texture->width) : 1.0f;
            const float vMax = texture->height > 0 ? float(activeSrcH) / float(texture->height) : 1.0f;
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glUseProgram(up->program);
            glBindBuffer(GL_ARRAY_BUFFER, up->vbo);
            glEnableVertexAttribArray(0);
            glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, nullptr);
            glUniform2f(up->viewSize, vw, vh);
            glUniform1fv(up->xform, length, xform);
            glUniform1i(up->tex, 0);
            glUniform2f(up->srcSize, float(activeSrcW), float(activeSrcH));
            glUniform2f(up->outSize, outW, outH);
            glUniform2f(up->uvMax, uMax, vMax);
            glUniform1f(up->sharpness, upscalerSharpness.load(std::memory_order_relaxed));
            glUniform1i(up->swapColors, swapColors ? 1 : 0);
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            glBindTexture(GL_TEXTURE_2D, 0);
            drawableShader->use();
            if (root) glUniform2f(drawableShader->getUniformLoc("viewSize"), root->width, root->height);
            return;
        }
    }

    glUniform1i(drawableShader->getUniformLoc("texture"), 0);
    glUniform1fv(drawableShader->getUniformLoc("xform"), length, xform);
    glUniform1i(drawableShader->getUniformLoc("is_cursor"), isFromWindow ? 0 : 1);
    glUniform1i(drawableShader->getUniformLoc("swap_colors"), swapColors ? 1 : 0);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindTexture(GL_TEXTURE_2D, 0);
}

std::unique_ptr<GLTexture> EGLRenderer::allocateTextureDirect(AHardwareBuffer* hardwareBuffer) {
    if (!hardwareBuffer || !display) return nullptr;

    AHardwareBuffer_Desc desc{};
    AHardwareBuffer_describe(hardwareBuffer, &desc);

    std::unique_ptr<GLTexture> texture = std::make_unique<GLTexture>();
    texture->width = desc.width;
    texture->height = desc.height;
    texture->buffer = hardwareBuffer;

    const EGLint attribList[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};

    EGLClientBuffer clientBuffer = eglGetNativeClientBufferANDROID(hardwareBuffer);
    if (!clientBuffer) return nullptr;

    texture->eglImage = eglCreateImageKHR(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, clientBuffer, attribList);
    if (!texture->eglImage) return nullptr;

    glGenTextures(1, (GLuint *)&texture->id);
    glActiveTexture(GL_TEXTURE0);

    glBindTexture(GL_TEXTURE_2D, texture->id);
    if (glGetError() != GL_NO_ERROR) {
        glDeleteTextures(1, (GLuint *)&texture->id);
        eglDestroyImageKHR(display, texture->eglImage);
        return nullptr;
    }

    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, textureFilter == TextureFilter::Nearest ? GL_NEAREST : GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, textureFilter == TextureFilter::Nearest ? GL_NEAREST : GL_LINEAR);

    glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, texture->eglImage);
    if (glGetError() != GL_NO_ERROR) {
        glDeleteTextures(1, (GLuint *)&texture->id);
        eglDestroyImageKHR(display, texture->eglImage);
        return nullptr;
    }

    glBindTexture(GL_TEXTURE_2D, 0);
    return texture;
}

void EGLRenderer::reallocateTextureDirect(std::unique_ptr<GLTexture>& texture, AHardwareBuffer* hardwareBuffer) {
    if (!texture) return;
    if (!hardwareBuffer || !display) {
        destroyTexture(texture.get());
        texture.reset();
        return;
    }

    AHardwareBuffer_Desc desc{};
    AHardwareBuffer_describe(hardwareBuffer, &desc);
    texture->width = desc.width;
    texture->height = desc.height;
    texture->buffer = hardwareBuffer;

    const EGLint attribList[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};

    EGLClientBuffer clientBuffer = eglGetNativeClientBufferANDROID(hardwareBuffer);
    if (!clientBuffer) {
        destroyTexture(texture.get());
        texture.reset();
        return;
    }

    if (texture->eglImage != EGL_NO_IMAGE_KHR)
        eglDestroyImageKHR(display, texture->eglImage);

    texture->eglImage = eglCreateImageKHR(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, clientBuffer, attribList);
    if (!texture->eglImage) {
        destroyTexture(texture.get());
        texture.reset();
        return;
    }

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, texture->id);

    glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, texture->eglImage);
    if (glGetError() != GL_NO_ERROR) {
        destroyTexture(texture.get());
        texture.reset();
        return;
    }

    glBindTexture(GL_TEXTURE_2D, 0);
}

void EGLRenderer::destroyTexture(GLTexture* texture) {
    if (!texture) return;

    if (texture->id) {
        glDeleteTextures(1, (GLuint *)&texture->id);
        texture->id = 0;
    }
    if (texture->eglImage != EGL_NO_IMAGE_KHR) {
        eglDestroyImageKHR(display, texture->eglImage);
        texture->eglImage = EGL_NO_IMAGE_KHR;
    }
}

void EGLRenderer::destroyTexture(std::unique_ptr<GLTexture> texture) {
    if (!texture) return;
    destroyTexture(texture.get());
}

void EGLRenderer::destroyEGLSurface() {
    eglDestroySurface(display, surface);
    surface = EGL_NO_SURFACE;
}

void EGLRenderer::destroyEGLContext() {
    eglDestroyContext(display, context);
    context = EGL_NO_CONTEXT;
}

void EGLRenderer::setTextureFilter(int textureFilter) {
    this->textureFilter = static_cast<TextureFilter>(textureFilter);
}

void EGLRenderer::setUpscaler(int mode, float sharpness) {
    const bool valid = (mode == 2 || mode == 3 || mode == 4 || mode == 6);
    upscalerMode.store(valid ? mode : 0, std::memory_order_relaxed);
    upscalerSharpness.store(std::clamp(sharpness, 0.0f, 1.0f), std::memory_order_relaxed);
}

void EGLRenderer::setDiagnosticsEnabled(bool enabled) {
    diagnosticsEnabled.store(enabled, std::memory_order_relaxed);
    if (enabled) {
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "EGLMetrics enabled by WINLATOR_X11=1");
    }
}
