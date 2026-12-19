// OpenGL ES 3.0 presenter: uploads the core's software framebuffer to a texture
// and draws it aspect-correct (4:3 by default) into the SurfaceView's window.
// All calls happen on the emulation thread, which owns the EGL context.
#pragma once
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <android/native_window.h>
#include <cstdint>
#include <vector>
#include "../core/libretro_core.h"

namespace ps1 {

class GlRenderer {
public:
    ~GlRenderer() { destroy(); }

    bool attach(ANativeWindow* window);   // creates context on first use
    void detachSurface();                 // surface gone; keep context
    void destroy();
    bool hasSurface() const { return surface_ != EGL_NO_SURFACE; }

    // data == nullptr => redraw the previous frame
    void uploadFrame(const void* data, unsigned w, unsigned h, size_t pitch, PixelFormat fmt);
    void draw(float aspect, bool smooth);
    // 0 = sharp/none, 1 = scanlines, 2 = CRT (scanlines + aperture mask + slight curvature)
    void setShader(int mode) { shader_ = mode; }
    void setAspectMode(int mode) { aspectMode_ = mode; }

private:
    void recoverFromSwapError(EGLint err);
    bool initGl();
    // (Re)allocates the texture when the pixel format changes or a frame outgrows it.
    void ensureTexture(PixelFormat fmt, unsigned w, unsigned h);
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface surface_ = EGL_NO_SURFACE;
    EGLConfig config_ = nullptr;
    ANativeWindow* window_ = nullptr;
    GLuint program_ = 0, texture_ = 0, vao_ = 0, vbo_ = 0;
    GLint uScale_ = -1, uSwizzle_ = -1, uMode_ = -1, uSrc_ = -1, uOut_ = -1;
    int shader_ = 0, aspectMode_ = 0;
    unsigned frameW_ = 0, frameH_ = 0;
    bool swizzle_ = false;
    std::vector<uint16_t> convert_;  // RGB1555 -> RGB565 fallback
    // Texture storage tracks the core's output: GL_RGB565 for 16-bit frames, GL_RGBA8 for
    // XRGB8888 (GLES3 requires glTexSubImage2D's format/type to match the internal format).
    unsigned texW_ = 0, texH_ = 0;
    bool tex32_ = false;
};

}  // namespace ps1
