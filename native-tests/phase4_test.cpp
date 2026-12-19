// Phase 4: rewind buffer (synthetic + real core states) and 2x internal resolution.
#include <cstdio>
#include <cstring>
#include <random>
#include <string>
#include <vector>

#include "libretro_core.h"
#include "rewind.h"
#include "selftest.h"

static int failures = 0;
#define CHECK(cond, ...)                                                    \
    do {                                                                    \
        if (cond) { printf("  PASS  " __VA_ARGS__); printf("\n"); }         \
        else { printf("  FAIL  " __VA_ARGS__); printf("   [%s]\n", #cond); ++failures; } \
    } while (0)

static void syntheticRewind() {
    std::mt19937 rng(42);
    std::vector<uint8_t> s(1 << 20 | 5);   // odd size exercises the tail bytes
    for (auto& b : s) b = uint8_t(rng());
    std::vector<std::vector<uint8_t>> history;
    ps1::RewindBuffer rb(256u << 20);
    for (int i = 0; i < 40; ++i) {
        for (int k = 0; k < 2000; ++k) s[rng() % s.size()] = uint8_t(rng());   // ~0.2% of bytes change
        history.push_back(s);
        rb.push(s);
    }
    bool allEqual = true;
    std::vector<uint8_t> out;
    for (int i = 38; i >= 0; --i) {
        if (!rb.stepBack(out) || out != history[size_t(i)]) { allEqual = false; break; }
    }
    CHECK(allEqual, "39 steps back reproduce every earlier state byte-exactly");
    CHECK(!rb.stepBack(out) && out == history[0], "stops cleanly at the oldest state");

    ps1::RewindBuffer rb2(256u << 20);
    for (auto& h : history) rb2.push(h);
    double ratio = double(rb2.bytesUsed()) / double(history.size() * s.size());
    CHECK(ratio < 0.25, "deltas are compact: %.1f%% of raw", ratio * 100);

    ps1::RewindBuffer capped((1u << 20) + 150000);   // room for the current state + a few deltas
    for (auto& h : history) capped.push(h);
    CHECK(capped.bytesUsed() <= (3u << 20) && capped.depth() > 0, "memory cap respected (%zu bytes, depth %zu)",
          capped.bytesUsed(), capped.depth());
    bool cappedOk = true;
    size_t d = capped.depth();
    for (size_t i = 0; i < d; ++i)
        if (!capped.stepBack(out) || out != history[history.size() - 2 - i]) { cappedOk = false; break; }
    CHECK(cappedOk, "capped buffer still rewinds correctly through its remaining %zu steps", d);
}

static void coreRewindAndEnhancement(const std::string& core, const std::string& exe, const std::string& work) {
    unsigned w = 0, h = 0;
    uint32_t corner = 0;
    ps1::LibretroCore c;
    c.setSystemDirectory(work);
    c.setSaveDirectory(work);
    c.setOption("pcsx_rearmed_bios", "HLE");
    c.setVideoSink([&](const void* d, unsigned fw, unsigned fh, size_t pitch, ps1::PixelFormat f) {
        if (!d) return;
        w = fw; h = fh;
        corner = ps1::pixelToRgb(static_cast<const uint8_t*>(d) + pitch * 8, 8, int(f));
    });
    std::string err;
    if (!c.open(core, &err) || !c.loadGame(exe, &err)) { CHECK(false, "load: %s", err.c_str()); return; }

    ps1::RewindBuffer rb;
    std::vector<std::vector<uint8_t>> copies;
    std::vector<uint8_t> st;
    for (int i = 0; i < 30; ++i) {
        c.runFrame();
        c.serialize(st);
        rb.push(st);
        copies.push_back(st);
    }
    std::vector<uint8_t> back;
    for (int i = 0; i < 10; ++i) rb.stepBack(back);
    CHECK(back == copies[19], "real 4.4 MB core states: 10 steps back == state 10 frames earlier");
    CHECK(c.unserialize(back), "core accepts the rewound state");
    printf("    (30 real states kept in %.2f MB instead of %.1f MB)\n", rb.bytesUsed() / 1048576.0,
           copies.size() * copies[0].size() / 1048576.0);

    for (int i = 0; i < 10; ++i) c.runFrame();
    CHECK(w == 320 && h == 240, "native resolution %ux%u", w, h);
    c.close();

    // 2x: the GPU re-evaluates enhanced output when the game redraws. Real games redraw every
    // frame (so the in-game toggle applies immediately); this test program draws once, so the
    // option is set before it draws — exactly what the app does for a saved per-game setting.
    ps1::LibretroCore c2;
    c2.setSystemDirectory(work);
    c2.setSaveDirectory(work);
    c2.setOption("pcsx_rearmed_bios", "HLE");
    c2.setOption("pcsx_rearmed_neon_enhancement_enable", "enabled");
    w = h = 0;
    c2.setVideoSink([&](const void* d, unsigned fw, unsigned fh, size_t pitch, ps1::PixelFormat f) {
        if (!d) return;
        w = fw; h = fh;
        corner = ps1::pixelToRgb(static_cast<const uint8_t*>(d) + pitch * 8, 8, int(f));
    });
    if (!c2.open(core, &err) || !c2.loadGame(exe, &err)) { CHECK(false, "load: %s", err.c_str()); return; }
    for (int i = 0; i < 30; ++i) c2.runFrame();
    CHECK(w == 640 && h == 480, "2x internal resolution: %ux%u", w, h);
    CHECK(corner == 0xFF0000, "picture correct at 2x (#%06X)", corner);
    c2.setOption("pcsx_rearmed_neon_enhancement_enable", "disabled");   // live
    for (int i = 0; i < 10; ++i) c2.runFrame();
    CHECK(w == 320 && h == 240, "switching 2x off live takes effect: %ux%u", w, h);
    c2.close();
}

int main(int argc, char** argv) {
    if (argc < 4) { fprintf(stderr, "usage: phase4_test <core.so> <selftest.exe> <workdir>\n"); return 2; }
    syntheticRewind();
    coreRewindAndEnhancement(argv[1], argv[2], argv[3]);
    printf(failures ? "\n%d FAILED\n" : "\nALL PASSED\n", failures);
    return failures ? 1 : 0;
}
