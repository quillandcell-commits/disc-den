#include "gl_renderer.h"
#include <android/log.h>
#include <algorithm>

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "ps1-gl", __VA_ARGS__)

namespace ps1 {
namespace {
const char* kVs = R"(#version 300 es
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;            // 0..1 across the game frame
void main() { vUv = aUv; gl_Position = vec4(aPos, 0.0, 1.0); }
)";
const char* kFs = R"(#version 300 es
precision highp float;
in vec2 vUv;
uniform sampler2D uTex;
uniform vec2 uScale;     // fraction of the texture holding the frame
uniform bool uSwizzle;   // XRGB8888 arrives as BGRA bytes
uniform int uMode;       // 0 none, 1 scanlines, 2 CRT
uniform vec2 uSrc;       // frame size in PS1 pixels
uniform vec2 uOut;       // viewport size in screen pixels
out vec4 color;

vec3 fetch(vec2 uv) { vec4 c = texture(uTex, uv * uScale); return uSwizzle ? c.bgr : c.rgb; }

void main() {
    vec2 uv = vUv;
    if (uMode == 2) {                              // gentle barrel curvature
        vec2 cc = uv - 0.5;
        uv = 0.5 + cc * (1.0 + 0.10 * dot(cc, cc));
        if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) { color = vec4(0.0, 0.0, 0.0, 1.0); return; }
    }
    vec3 c = fetch(uv);
    if (uMode >= 1 && uOut.y >= uSrc.y * 1.5) {    // only when there's room to draw the lines
        float lines = uSrc.y > 300.0 ? uSrc.y * 0.5 : uSrc.y;   // 2x / interlaced modes: original line count
        float f = fract(uv.y * lines);
        float scan = 1.0 - (uMode == 2 ? 0.45 : 0.32) * pow(abs(f - 0.5) * 2.0, 2.0);
        c *= scan * (uMode == 2 ? 1.18 : 1.10);    // compensate the lost brightness
    }
    if (uMode == 2) {
        int col = int(mod(gl_FragCoord.x, 3.0));   // aperture-grille style RGB mask
        vec3 mask = col == 0 ? vec3(1.0, 0.82, 0.82) : col == 1 ? vec3(0.82, 1.0, 0.82) : vec3(0.82, 0.82, 1.0);
        c *= mask;
        vec2 v = vUv * (1.0 - vUv.yx);
        c *= clamp(pow(v.x * v.y * 18.0, 0.18), 0.0, 1.0);   // vignette
    }
    color = vec4(clamp(c, 0.0, 1.0), 1.0);
}
)";

GLuint compile(GLenum type, const char* src) {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, nullptr);
    glCompileShader(s);
    GLint ok = 0;
    glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
    if (!ok) { char log[512]; glGetShaderInfoLog(s, sizeof log, nullptr, log); LOGE("shader: %s", log); }
    return s;
}
}  // namespace

bool GlRenderer::attach(ANativeWindow* window) {
    if (display_ == EGL_NO_DISPLAY) {
        display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        eglInitialize(display_, nullptr, nullptr);
        const EGLint attrs[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
                                EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
        EGLint n = 0;
        if (!eglChooseConfig(display_, attrs, &config_, 1, &n) || n < 1) { LOGE("no EGL config"); return false; }
        const EGLint ctxAttrs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
        context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, ctxAttrs);
        if (context_ == EGL_NO_CONTEXT) { LOGE("eglCreateContext failed"); return false; }
    }
    detachSurface();
    window_ = window;
    ANativeWindow_acquire(window_);
    surface_ = eglCreateWindowSurface(display_, config_, window_, nullptr);
    if (surface_ == EGL_NO_SURFACE) { LOGE("eglCreateWindowSurface failed"); return false; }
    eglMakeCurrent(display_, surface_, surface_, context_);
    eglSwapInterval(display_, 0);  // the emulator paces itself; never block on vsync here
    return program_ ? true : initGl();
}

bool GlRenderer::initGl() {
    program_ = glCreateProgram();
    glAttachShader(program_, compile(GL_VERTEX_SHADER, kVs));
    glAttachShader(program_, compile(GL_FRAGMENT_SHADER, kFs));
    glLinkProgram(program_);
    uScale_ = glGetUniformLocation(program_, "uScale");
    uSwizzle_ = glGetUniformLocation(program_, "uSwizzle");
    uMode_ = glGetUniformLocation(program_, "uMode");
    uSrc_ = glGetUniformLocation(program_, "uSrc");
    uOut_ = glGetUniformLocation(program_, "uOut");

    texW_ = texH_ = 0;   // allocated on first frame by ensureTexture()

    const float quad[] = {-1, -1, 0, 1, 1, -1, 1, 1, -1, 1, 0, 0, 1, 1, 1, 0};
    glGenVertexArrays(1, &vao_);
    glBindVertexArray(vao_);
    glGenBuffers(1, &vbo_);
    glBindBuffer(GL_ARRAY_BUFFER, vbo_);
    glBufferData(GL_ARRAY_BUFFER, sizeof quad, quad, GL_STATIC_DRAW);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 16, nullptr);
    glEnableVertexAttribArray(1);
    glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 16, reinterpret_cast<void*>(8));
    return true;
}

void GlRenderer::ensureTexture(PixelFormat fmt, unsigned w, unsigned h) {
    const bool want32 = fmt == PixelFormat::XRGB8888;
    if (texture_ && want32 == tex32_ && w <= texW_ && h <= texH_) return;
    // grow in 256-px steps (never shrink) so PAL 576i / 2x internal res / 1024-wide modes fit
    unsigned nw = std::max(texW_, (w + 255u) & ~255u), nh = std::max(texH_, (h + 255u) & ~255u);
    if (want32 != tex32_) { nw = (w + 255u) & ~255u; nh = (h + 255u) & ~255u; }
    if (texture_) glDeleteTextures(1, &texture_);
    glGenTextures(1, &texture_);
    glBindTexture(GL_TEXTURE_2D, texture_);
    if (want32) glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, GLsizei(nw), GLsizei(nh));
    else glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGB565, GLsizei(nw), GLsizei(nh));
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    texW_ = nw;
    texH_ = nh;
    tex32_ = want32;
}

void GlRenderer::detachSurface() {
    if (surface_ != EGL_NO_SURFACE) {
        eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, context_);
        eglDestroySurface(display_, surface_);
        surface_ = EGL_NO_SURFACE;
    }
    if (window_) { ANativeWindow_release(window_); window_ = nullptr; }
}

void GlRenderer::destroy() {
    detachSurface();
    if (display_ != EGL_NO_DISPLAY) {
        if (context_ != EGL_NO_CONTEXT) eglDestroyContext(display_, context_);
        eglTerminate(display_);
    }
    display_ = EGL_NO_DISPLAY;
    context_ = EGL_NO_CONTEXT;
    program_ = texture_ = vao_ = vbo_ = 0;
    texW_ = texH_ = 0;
}

void GlRenderer::uploadFrame(const void* data, unsigned w, unsigned h, size_t pitch, PixelFormat fmt) {
    if (!data || !hasSurface() || w == 0 || h == 0) return;
    ensureTexture(fmt, w, h);
    glBindTexture(GL_TEXTURE_2D, texture_);
    if (fmt == PixelFormat::XRGB8888) {
        glPixelStorei(GL_UNPACK_ROW_LENGTH, GLint(pitch / 4));
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, data);
        swizzle_ = true;
    } else {
        const void* src = data;
        size_t rowPixels = pitch / 2;
        if (fmt == PixelFormat::RGB1555) {
            convert_.resize(size_t(w) * h);
            for (unsigned y = 0; y < h; ++y) {
                auto* row = reinterpret_cast<const uint16_t*>(static_cast<const uint8_t*>(data) + y * pitch);
                for (unsigned x = 0; x < w; ++x) {
                    uint16_t p = row[x];
                    convert_[y * w + x] = uint16_t(((p & 0x7FE0) << 1) | ((p & 0x0200) >> 4) | (p & 0x1F));
                }
            }
            src = convert_.data();
            rowPixels = w;
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT, 2);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, GLint(rowPixels));
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, GL_RGB, GL_UNSIGNED_SHORT_5_6_5, src);
        swizzle_ = false;
    }
    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
    frameW_ = w;
    frameH_ = h;
}

void GlRenderer::draw(float aspect, bool smooth) {
    if (!hasSurface()) return;
    EGLint sw = 0, sh = 0;
    eglQuerySurface(display_, surface_, EGL_WIDTH, &sw);
    eglQuerySurface(display_, surface_, EGL_HEIGHT, &sh);
    glViewport(0, 0, sw, sh);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT);
    if (frameW_ && texW_ && sw && sh) {
        int vw = sw, vh = sh;
        if (aspectMode_ != 1) {
            // letterbox / pillarbox to the game's aspect ratio
            vh = int(sw / aspect);
            if (vh > sh) { vh = sh; vw = int(sh * aspect); }
            if (aspectMode_ == 2) {
                // integer scale of the original line count (480i/2x modes count as 240 lines)
                int lines = frameH_ > 300 ? int(frameH_ / 2) : int(frameH_);
                int k = lines > 0 ? sh / lines : 0;
                int iw = int(k * lines * aspect);
                if (k >= 1 && iw <= sw) { vh = k * lines; vw = iw; }
            }
        }
        glViewport((sw - vw) / 2, (sh - vh) / 2, vw, vh);
        glUseProgram(program_);
        glBindTexture(GL_TEXTURE_2D, texture_);
        GLint filter = smooth ? GL_LINEAR : GL_NEAREST;
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
        glUniform2f(uScale_, float(frameW_) / float(texW_), float(frameH_) / float(texH_));
        glUniform1i(uSwizzle_, swizzle_ ? 1 : 0);
        glUniform1i(uMode_, shader_);
        glUniform2f(uSrc_, float(frameW_), float(frameH_));
        glUniform2f(uOut_, float(vw), float(vh));
        glBindVertexArray(vao_);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }
    if (!eglSwapBuffers(display_, surface_)) recoverFromSwapError(eglGetError());
}

// A failed swap after a GPU reset / deep suspend (seen on some Mali and PowerVR phones) would
// otherwise leave the picture black for good. Rebuild what was lost, once, on the same window:
//   EGL_CONTEXT_LOST            -> new display + context + GL objects (textures re-made next frame)
//   EGL_BAD_SURFACE / _WINDOW   -> new window surface, context kept
// If the rebuild fails the surface stays detached (no per-frame retries) until the app
// hands over a new window, e.g. after the next background/foreground.
void GlRenderer::recoverFromSwapError(EGLint err) {
    if (err != EGL_CONTEXT_LOST && err != EGL_BAD_SURFACE && err != EGL_BAD_NATIVE_WINDOW) return;
    ANativeWindow* w = window_;
    if (w) ANativeWindow_acquire(w);          // survives detachSurface()/destroy() releasing ours
    if (err == EGL_CONTEXT_LOST) {
        LOGE("EGL context lost: rebuilding GL state");
        destroy();
    } else {
        LOGE("EGL surface invalid (0x%x): recreating it", err);
        detachSurface();
    }
    if (w) {
        if (!attach(w)) { LOGE("EGL recovery failed; waiting for a new surface"); detachSurface(); }
        ANativeWindow_release(w);
    }
}

}  // namespace ps1
