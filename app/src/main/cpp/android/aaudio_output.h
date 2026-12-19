// Low-latency audio out via AAudio (API 26+, no extra SDK). Pulls from an
// AudioRing filled by the emulator; linearly resamples core rate -> device rate.
#pragma once
#include <aaudio/AAudio.h>
#include <atomic>
#include <mutex>
#include "../core/audio_ring.h"

namespace ps1 {

class AAudioOutput {
public:
    explicit AAudioOutput(AudioRing& ring) : ring_(ring) {}
    ~AAudioOutput() { close(); }

    bool open(double sourceRate);
    void close();
    void start();
    void pause();
    bool needsRestart() const { return needsRestart_.load(); }
    bool restart();                 // call from a non-audio thread after a device change
    int deviceRate() const { return deviceRate_; }
    void setMuted(bool m) { muted_ = m; }
    // Core changed its output rate (PAL/NTSC switch): retune the resampler on the fly.
    void setSourceRate(double rate) { if (deviceRate_ > 0 && rate > 0) { sourceRate_ = rate; step_ = rate / deviceRate_; } }

private:
    static aaudio_data_callback_result_t dataCb(AAudioStream*, void* user, void* audio, int32_t frames);
    static void errorCb(AAudioStream*, void* user, aaudio_result_t error);
    void fill(int16_t* out, int32_t frames);

    AudioRing& ring_;
    std::mutex mutex_;
    AAudioStream* stream_ = nullptr;
    std::atomic<double> sourceRate_{44100.0};
    std::atomic<int> deviceRate_{0};
    std::atomic<double> step_{1.0};
    double phase_ = 0.0;   // audio thread only
    int16_t prev_[2] = {0, 0}, next_[2] = {0, 0};
    std::atomic<bool> needsRestart_{false}, muted_{false}, started_{false};
};

}  // namespace ps1
