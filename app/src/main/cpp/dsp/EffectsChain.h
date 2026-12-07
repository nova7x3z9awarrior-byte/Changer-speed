#pragma once

#include <array>
#include <atomic>
#include <vector>

namespace musicspeed {

struct ReverbParams {
    bool enabled = false;
    float wet = 0.14f;         // 0..1
    float stereoWidth = 0.65f; // 0..1
    float damping = 0.55f;     // 0..1 (High Frequency Damping)
    float roomSize = 0.40f;    // 0..1
    float preDelayMs = 12.0f;  // 0..150 ms
    float lowCutHz = 180.0f;   // 20..600 Hz
};

// Real-time stereo Freeverb processor with pre-delay, wet high-pass (low cut),
// M/S stereo width control, smoothed parameter transitions, and a transparent
// stereo-linked peak limiter (0 dB gain below -0.5 dBFS).
// Performs zero allocations during real-time audio processing.
class EffectsChain {
public:
    void prepare(double sampleRate);
    void reset();
    void setReverbParams(const ReverbParams& params);
    void setLimiterEnabled(bool enabled) { limiterEnabled_.store(enabled); }
    void setNormalizationEnabled(bool enabled) { normalizationEnabled_.store(enabled); }
    bool isNormalizationEnabled() const { return normalizationEnabled_.load(); }
    void processStereoInterleaved(float* buffer, int numFrames);

    float getLastLimiterGainReductionDb() const { return lastGainReductionDb_.load(); }
    float getLastOutputPeak() const { return lastOutputPeak_.load(); }
    float getLastNormalizationGainDb() const { return lastNormalizationGainDb_.load(); }

private:
    struct CombFilter {
        std::vector<float> buf;
        int pos = 0;
        float filterStore = 0.0f;
        void init(int size);
        void clear();
        inline float process(float input, float feedback, float damp1, float damp2);
    };

    struct AllpassFilter {
        std::vector<float> buf;
        int pos = 0;
        void init(int size);
        void clear();
        inline float process(float input);
    };

    double sampleRate_ = 48000.0;
    ReverbParams targetParams_;
    std::atomic<bool> limiterEnabled_{true};
    std::atomic<bool> normalizationEnabled_{true};

    // Smoothed parameter state (click-free UI/preset updates)
    float curWet_ = 0.0f;
    float curWidth_ = 0.65f;
    float curDamping_ = 0.55f;
    float curRoomSize_ = 0.40f;
    float curPreDelaySamples_ = 576.0f;
    float curLowCutHz_ = 180.0f;
    float smoothAlpha_ = 0.002f;

    // Pre-allocated pre-delay stereo circular buffers (up to 200 ms)
    std::vector<float> preDelayL_, preDelayR_;
    int preDelayPos_ = 0;
    int maxPreDelaySamples_ = 9600;

    // 1-pole High-Pass Filter state on wet send (Low Frequency Cut)
    float hpfInL_ = 0.0f, hpfOutL_ = 0.0f;
    float hpfInR_ = 0.0f, hpfOutR_ = 0.0f;

    // Transparent gated RMS Loudness Normalizer (no pumping, preserves macro-dynamics)
    float normRmsSq_ = 0.0f;
    float normCurrentGain_ = 1.0f;
    float normBlockSmooth_ = 0.03f;
    std::atomic<float> lastNormalizationGainDb_{0.0f};

    // Transparent stereo-linked peak limiter state
    float limiterEnv_ = 0.0f;
    float limiterAttackCoeff_ = 0.9f;
    float limiterReleaseCoeff_ = 0.9995f;
    std::atomic<float> lastGainReductionDb_{0.0f};
    std::atomic<float> lastOutputPeak_{0.0f};

    static constexpr int kNumCombs = 8;
    static constexpr int kNumAllpasses = 4;
    std::array<CombFilter, kNumCombs> combsL_, combsR_;
    std::array<AllpassFilter, kNumAllpasses> allpassL_, allpassR_;
};

} // namespace musicspeed
