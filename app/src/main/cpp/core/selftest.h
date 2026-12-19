// Headless boot check shared by the desktop tests (native-tests/) and the
// on-device instrumented test (app/src/androidTest). Boots a PS-X EXE on the
// HLE BIOS, runs N frames and reports what came out of video + audio.
#pragma once
#include <cstddef>
#include <cstdint>
#include <string>

namespace ps1 {

struct SelfTestResult {
    bool ok = false;
    std::string error;
    std::string coreName;
    unsigned width = 0, height = 0;
    uint32_t centerRgb = 0;   // 0xRRGGBB at (w/2, h/2)
    uint32_t cornerRgb = 0;   // 0xRRGGBB at (8, 8)
    size_t videoFrames = 0;
    size_t audioFrames = 0;   // stereo frames
    double audioRms = 0;
    double fps = 0, sampleRate = 0;
    size_t stateSize = 0;
    bool stateRoundTrip = false;
};

SelfTestResult runSelfTest(const std::string& coreLib, const std::string& exePath,
                           const std::string& systemDir, const std::string& saveDir,
                           unsigned frames);

uint32_t pixelToRgb(const void* row, unsigned x, int fmt /* PixelFormat */);

}  // namespace ps1
