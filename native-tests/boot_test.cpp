// Phase 1 acceptance test: the PCSX-ReARMed core, driven by our bridge, boots the
// self-test homebrew on the HLE BIOS and produces the expected picture and sound.
#include <cmath>
#include <cstdio>
#include <string>

#include "selftest.h"

static int failures = 0;
#define CHECK(cond, ...)                                       \
    do {                                                       \
        if (cond) { printf("  PASS  " __VA_ARGS__); printf("\n"); } \
        else { printf("  FAIL  " __VA_ARGS__); printf("   [%s]\n", #cond); ++failures; } \
    } while (0)

int main(int argc, char** argv) {
    if (argc < 4) { fprintf(stderr, "usage: boot_test <core.so> <selftest.exe> <workdir>\n"); return 2; }
    std::string work = argv[3];
    auto r = ps1::runSelfTest(argv[1], argv[2], work, work, 180);  // 3 seconds of NTSC

    printf("core=%s  %ux%u  fps=%.3f  rate=%.0f  frames=%zu  audioFrames=%zu  rms=%.0f\n",
           r.coreName.c_str(), r.width, r.height, r.fps, r.sampleRate, r.videoFrames,
           r.audioFrames, r.audioRms);
    printf("center=#%06X corner=#%06X state=%zu bytes\n", r.centerRgb, r.cornerRgb, r.stateSize);

    CHECK(r.ok, "core opened and game loaded (%s)", r.error.c_str());
    CHECK(r.fps > 59.0 && r.fps < 61.0, "NTSC timing (%.3f fps)", r.fps);
    CHECK(r.videoFrames == 180, "video frames delivered (%zu)", r.videoFrames);
    CHECK(r.width == 320 && r.height == 240, "320x240 output (%ux%u)", r.width, r.height);
    CHECK(r.cornerRgb == 0xFF0000, "background is red (#%06X)", r.cornerRgb);
    CHECK(r.centerRgb == 0x0000FF, "centre box is blue (#%06X)", r.centerRgb);
    double perFrame = r.videoFrames ? double(r.audioFrames) / r.videoFrames : 0;
    CHECK(std::fabs(perFrame - r.sampleRate / r.fps) < 20, "audio stream ~735 frames/video frame (%.1f)", perFrame);
    CHECK(r.audioRms > 1000, "audible tone from SPU voice 0 (rms %.0f)", r.audioRms);
    CHECK(r.stateSize > 1024 * 1024, "save state serialised (%zu bytes)", r.stateSize);
    CHECK(r.stateRoundTrip, "save state restores");

    printf(failures ? "\n%d FAILED\n" : "\nALL PASSED\n", failures);
    return failures ? 1 : 0;
}
