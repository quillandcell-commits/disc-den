#include "selftest.h"

#include <cmath>
#include <vector>

#include "libretro_core.h"

namespace ps1 {

uint32_t pixelToRgb(const void* row, unsigned x, int fmt) {
    switch (static_cast<PixelFormat>(fmt)) {
        case PixelFormat::XRGB8888:
            return static_cast<const uint32_t*>(row)[x] & 0xFFFFFF;
        case PixelFormat::RGB565: {
            uint16_t p = static_cast<const uint16_t*>(row)[x];
            uint32_t r = (p >> 11) & 31, g = (p >> 5) & 63, b = p & 31;
            return ((r * 255 / 31) << 16) | ((g * 255 / 63) << 8) | (b * 255 / 31);
        }
        default: {  // 0RGB1555
            uint16_t p = static_cast<const uint16_t*>(row)[x];
            uint32_t r = (p >> 10) & 31, g = (p >> 5) & 31, b = p & 31;
            return ((r * 255 / 31) << 16) | ((g * 255 / 31) << 8) | (b * 255 / 31);
        }
    }
}

SelfTestResult runSelfTest(const std::string& coreLib, const std::string& exePath,
                           const std::string& systemDir, const std::string& saveDir,
                           unsigned frames) {
    SelfTestResult r;
    LibretroCore core;
    core.setSystemDirectory(systemDir);
    core.setSaveDirectory(saveDir);
    core.setOption("pcsx_rearmed_bios", "HLE");           // never needs a user BIOS
    core.setOption("pcsx_rearmed_show_bios_bootlogo", "disabled");

    double sumSq = 0;
    core.setVideoSink([&](const void* data, unsigned w, unsigned h, size_t pitch, PixelFormat f) {
        r.videoFrames++;
        if (!data) return;  // dupe frame
        r.width = w;
        r.height = h;
        auto* base = static_cast<const uint8_t*>(data);
        r.centerRgb = pixelToRgb(base + pitch * (h / 2), w / 2, int(f));
        r.cornerRgb = pixelToRgb(base + pitch * 8, 8, int(f));
    });
    core.setAudioSink([&](const int16_t* s, size_t n) {
        for (size_t i = 0; i < n * 2; ++i) sumSq += double(s[i]) * s[i];
        r.audioFrames += n;
    });

    if (!core.open(coreLib, &r.error)) return r;
    r.coreName = core.coreName();
    if (!core.loadGame(exePath, &r.error)) return r;
    r.fps = core.avInfo().fps;
    r.sampleRate = core.avInfo().sampleRate;

    for (unsigned i = 0; i < frames; ++i) core.runFrame();
    const size_t measuredVideo = r.videoFrames, measuredAudio = r.audioFrames;
    r.audioRms = r.audioFrames ? std::sqrt(sumSq / double(r.audioFrames * 2)) : 0;

    // save-state round trip
    std::vector<uint8_t> state;
    if (core.serialize(state)) {
        r.stateSize = state.size();
        for (int i = 0; i < 30; ++i) core.runFrame();
        r.stateRoundTrip = core.unserialize(state);
        core.runFrame();
    }
    r.videoFrames = measuredVideo;
    r.audioFrames = measuredAudio;
    core.close();
    r.ok = true;
    return r;
}

}  // namespace ps1
