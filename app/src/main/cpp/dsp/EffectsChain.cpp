#include "EffectsChain.h"
#include "DspMath.h"
#include <algorithm>
#include <cmath>

namespace musicspeed {

void EffectsChain::CombFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

void EffectsChain::CombFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
    filterStore = 0.0f;
}

float EffectsChain::CombFilter::process(float input, float feedback, float damp1, float damp2) {
    const float output = buf[pos];
    filterStore = (output * damp2) + (filterStore * damp1);
    buf[pos] = input + (filterStore * feedback);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::AllpassFilter::init(int size) {
    buf.assign(std::max(1, size), 0.0f);
    pos = 0;
}

void EffectsChain::AllpassFilter::clear() {
    std::fill(buf.begin(), buf.end(), 0.0f);
    pos = 0;
}

float EffectsChain::AllpassFilter::process(float input) {
    const float bufOut = buf[pos];
    const float output = -input + bufOut;
    buf[pos] = input + (bufOut * 0.5f);
    if (++pos >= static_cast<int>(buf.size())) pos = 0;
    return output;
}

void EffectsChain::prepare(double sampleRate) {
    sampleRate_ = std::max(8000.0, sampleRate);
    const double scale = sampleRate_ / 44100.0;
    static constexpr int combTunings[kNumCombs] = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
    static constexpr int allpassTunings[kNumAllpasses] = {556, 441, 341, 225};
    constexpr int stereoSpread = 23;

    for (int i = 0; i < kNumCombs; ++i) {
        combsL_[i].init(static_cast<int>(combTunings[i] * scale));
        combsR_[i].init(static_cast<int>((combTunings[i] + stereoSpread) * scale));
    }
    for (int i = 0; i < kNumAllpasses; ++i) {
        allpassL_[i].init(static_cast<int>(allpassTunings[i] * scale));
        allpassR_[i].init(static_cast<int>((allpassTunings[i] + stereoSpread) * scale));
    }

    maxPreDelaySamples_ = std::max(16, static_cast<int>(sampleRate_ * 0.20) + 4);
    preDelayL_.assign(static_cast<size_t>(maxPreDelaySamples_), 0.0f);
    preDelayR_.assign(static_cast<size_t>(maxPreDelaySamples_), 0.0f);
    preDelayPos_ = 0;

    // ~15ms smooth parameter ramp coefficient
    smoothAlpha_ = 1.0f - std::exp(-1.0f / static_cast<float>(sampleRate_ * 0.015));

    // Transparent peak limiter: ~0.4ms attack, ~90ms release
    limiterAttackCoeff_ = std::exp(-1.0f / static_cast<float>(sampleRate_ * 0.0004));
    limiterReleaseCoeff_ = std::exp(-1.0f / static_cast<float>(sampleRate_ * 0.090));

    reset();
}

void EffectsChain::reset() {
    for (auto& c : combsL_) c.clear();
    for (auto& c : combsR_) c.clear();
    for (auto& a : allpassL_) a.clear();
    for (auto& a : allpassR_) a.clear();
    std::fill(preDelayL_.begin(), preDelayL_.end(), 0.0f);
    std::fill(preDelayR_.begin(), preDelayR_.end(), 0.0f);
    preDelayPos_ = 0;
    hpfInL_ = hpfOutL_ = 0.0f;
    hpfInR_ = hpfOutR_ = 0.0f;
    normRmsSq_ = 0.0f;
    normCurrentGain_ = 1.0f;
    lastNormalizationGainDb_.store(0.0f);
    limiterEnv_ = 0.0f;
    lastGainReductionDb_.store(0.0f);
    lastOutputPeak_.store(0.0f);

    curWet_ = targetParams_.enabled ? clampf(targetParams_.wet, 0.0f, 1.0f) : 0.0f;
    curWidth_ = clampf(targetParams_.stereoWidth, 0.0f, 1.0f);
    curDamping_ = clampf(targetParams_.damping, 0.0f, 1.0f);
    curRoomSize_ = clampf(targetParams_.roomSize, 0.0f, 1.0f);
    curPreDelaySamples_ = clampf(targetParams_.preDelayMs, 0.0f, 150.0f) * 0.001f * static_cast<float>(sampleRate_);
    curLowCutHz_ = clampf(targetParams_.lowCutHz, 20.0f, 600.0f);
}

void EffectsChain::setReverbParams(const ReverbParams& params) {
    targetParams_.enabled = params.enabled;
    targetParams_.wet = clampf(params.wet, 0.0f, 1.0f);
    targetParams_.stereoWidth = clampf(params.stereoWidth, 0.0f, 1.0f);
    targetParams_.damping = clampf(params.damping, 0.0f, 1.0f);
    targetParams_.roomSize = clampf(params.roomSize, 0.0f, 1.0f);
    targetParams_.preDelayMs = clampf(params.preDelayMs, 0.0f, 150.0f);
    targetParams_.lowCutHz = clampf(params.lowCutHz, 20.0f, 600.0f);
}

void EffectsChain::processStereoInterleaved(float* buffer, int numFrames) {
    if (!buffer || numFrames <= 0) return;

    const float tgtWet = targetParams_.enabled ? targetParams_.wet : 0.0f;
    const float tgtPreDelaySamples = targetParams_.preDelayMs * 0.001f * static_cast<float>(sampleRate_);
    const bool reverbActive = targetParams_.enabled || curWet_ > 0.0005f;
    const bool normEnabled = normalizationEnabled_.load();

    // First pass (when normalization is enabled and signal isn't silence):
    // measure gated block RMS & headroom so slow loudness adjustment preserves musical transients.
    float prevNormGain = normCurrentGain_;
    float nextNormGain = 1.0f;
    if (normEnabled) {
        double energy = 0.0;
        float blockPeak = 0.0f;
        for (int i = 0; i < numFrames; ++i) {
            const float l = buffer[i * 2];
            const float r = buffer[i * 2 + 1];
            energy += static_cast<double>(l) * l + static_cast<double>(r) * r;
            blockPeak = std::max(blockPeak, std::max(std::abs(l), std::abs(r)));
        }
        const float blockRmsSq = static_cast<float>(energy / std::max(1, numFrames * 2));
        // Absolute gate (-46 dBFS RMS) prevents noise-floor pumping during quiet intros/pauses
        constexpr float kGateRmsSq = 2.5e-5f;
        // Target comfortable playback loudness: -15.5 dBFS RMS (~0.168 RMS), bounded [+4.5 dB .. -6.0 dB]
        constexpr float kTargetRms = 0.168f;
        constexpr float kMaxNormGain = 1.68f; // +4.5 dB gentle lift for quiet recordings
        constexpr float kMinNormGain = 0.50f; // -6.0 dB trim for overly hot clipped masters

        float targetGain = normCurrentGain_;
        if (blockRmsSq > kGateRmsSq) {
            const float rmsTrackAlpha = clampf(static_cast<float>(numFrames) / static_cast<float>(sampleRate_ * 1.4), 0.004f, 0.08f);
            normRmsSq_ = (normRmsSq_ <= 0.0f)
                ? blockRmsSq
                : (normRmsSq_ + rmsTrackAlpha * (blockRmsSq - normRmsSq_));
            const float estRms = std::sqrt(std::max(normRmsSq_, 1e-8f));
            const float desiredGain = kTargetRms / estRms;
            // Respect peak headroom below -0.5 dBFS (0.94f) so normalization never pushes transients into clipping
            const float peakSafeGain = (blockPeak > 1e-4f) ? std::min(kMaxNormGain, 0.94f / blockPeak) : kMaxNormGain;
            targetGain = clampf(desiredGain, kMinNormGain, std::max(1.0f, peakSafeGain));
        }

        const float gainSmooth = clampf(static_cast<float>(numFrames) / static_cast<float>(sampleRate_ * 0.45), 0.01f, 0.15f);
        nextNormGain = prevNormGain + gainSmooth * (targetGain - prevNormGain);
        normCurrentGain_ = nextNormGain;
        lastNormalizationGainDb_.store(20.0f * std::log10(std::max(1e-4f, nextNormGain)));
    } else {
        nextNormGain = 1.0f;
        normCurrentGain_ = 1.0f;
        normRmsSq_ = 0.0f;
        lastNormalizationGainDb_.store(0.0f);
    }

    // Fast transparent stereo-linked peak limiter constants:
    // Zero attenuation below -0.5 dBFS (0.944); smooth peak control targeting -0.15 dBFS (0.983)
    constexpr float kLimiterThreshold = 0.944f;
    constexpr float kLimiterCeiling = 0.983f;

    float minGainSeen = 1.0f;
    float maxPeakSeen = 0.0f;
    const float invFrames = 1.0f / static_cast<float>(std::max(1, numFrames));
    const bool limiterActive = limiterEnabled_.load();

    for (int i = 0; i < numFrames; ++i) {
        const float nGain = normEnabled
            ? (prevNormGain + (nextNormGain - prevNormGain) * (static_cast<float>(i + 1) * invFrames))
            : 1.0f;
        float l = buffer[i * 2] * nGain;
        float r = buffer[i * 2 + 1] * nGain;

        if (reverbActive) {
            curWet_ += smoothAlpha_ * (tgtWet - curWet_);
            curWidth_ += smoothAlpha_ * (targetParams_.stereoWidth - curWidth_);
            curDamping_ += smoothAlpha_ * (targetParams_.damping - curDamping_);
            curRoomSize_ += smoothAlpha_ * (targetParams_.roomSize - curRoomSize_);
            curPreDelaySamples_ += smoothAlpha_ * (tgtPreDelaySamples - curPreDelaySamples_);
            curLowCutHz_ += smoothAlpha_ * (targetParams_.lowCutHz - curLowCutHz_);

            // 1. High-pass filter on reverb send (Low Frequency Cut) to prevent bass mud
            const float rc = 1.0f / (kTwoPi * std::max(20.0f, curLowCutHz_));
            const float dt = 1.0f / static_cast<float>(sampleRate_);
            const float hpfAlpha = rc / (rc + dt);
            const float sendL = hpfAlpha * (hpfOutL_ + l - hpfInL_);
            const float sendR = hpfAlpha * (hpfOutR_ + r - hpfInR_);
            hpfInL_ = l;
            hpfOutL_ = sendL;
            hpfInR_ = r;
            hpfOutR_ = sendR;

            // 2. Write stereo pre-delay ring & read delayed samples
            preDelayL_[preDelayPos_] = sendL * 0.015f;
            preDelayR_[preDelayPos_] = sendR * 0.015f;
            const int delayInt = std::clamp(static_cast<int>(curPreDelaySamples_), 0, maxPreDelaySamples_ - 2);
            int readPos = preDelayPos_ - delayInt;
            if (readPos < 0) readPos += maxPreDelaySamples_;
            const float revInL = preDelayL_[readPos];
            const float revInR = preDelayR_[readPos];
            if (++preDelayPos_ >= maxPreDelaySamples_) preDelayPos_ = 0;

            // 3. Stereo Freeverb tank fed by true stereo inputs (preserves stereo image + controllable width)
            const float roomFeedback = curRoomSize_ * 0.27f + 0.70f;
            const float damp1 = curDamping_ * 0.45f;
            const float damp2 = 1.0f - damp1;

            float wetL = 0.0f;
            float wetR = 0.0f;
            const float crossL = revInL * 0.72f + revInR * 0.28f;
            const float crossR = revInR * 0.72f + revInL * 0.28f;
            for (int c = 0; c < kNumCombs; ++c) {
                wetL += combsL_[c].process(crossL, roomFeedback, damp1, damp2);
                wetR += combsR_[c].process(crossR, roomFeedback, damp1, damp2);
            }
            for (int a = 0; a < kNumAllpasses; ++a) {
                wetL = allpassL_[a].process(wetL);
                wetR = allpassR_[a].process(wetR);
            }

            // 4. M/S Stereo Width on wet return (0 = mono tail, 1 = wide stereo tail)
            const float mid = 0.5f * (wetL + wetR);
            const float side = 0.5f * (wetL - wetR) * (curWidth_ * 1.35f);
            const float finalWetL = mid + side;
            const float finalWetR = mid - side;

            // Preserve full dry presence without aggressive loudness dip
            const float dryGain = 1.0f - std::max(0.0f, curWet_ - 0.35f) * 0.15f;
            const float wetMixGain = curWet_ * 0.65f;
            l = l * dryGain + finalWetL * wetMixGain;
            r = r * dryGain + finalWetR * wetMixGain;
        }

        float gain = 1.0f;
        if (limiterActive) {
            // Transparent stereo-linked peak limiter:
            // Completely bypassed (gain = 1.0) whenever signal stays below -0.5 dBFS (0.944f).
            const float linkedAbs = std::max(std::abs(l), std::abs(r));
            if (linkedAbs > limiterEnv_) {
                limiterEnv_ = limiterAttackCoeff_ * limiterEnv_ + (1.0f - limiterAttackCoeff_) * linkedAbs;
            } else {
                limiterEnv_ = limiterReleaseCoeff_ * limiterEnv_ + (1.0f - limiterReleaseCoeff_) * linkedAbs;
            }

            if (limiterEnv_ > kLimiterThreshold) {
                const float over = limiterEnv_ - kLimiterThreshold;
                const float allowed = kLimiterThreshold + over * 0.25f;
                gain = std::min(1.0f, kLimiterCeiling / std::max(kLimiterCeiling, allowed * (kLimiterCeiling / std::max(kLimiterCeiling, limiterEnv_))));
                const float targetGain = kLimiterCeiling / limiterEnv_;
                if (targetGain < gain) gain = targetGain;
            }
            if (gain < minGainSeen) minGainSeen = gain;
        } else {
            limiterEnv_ = 0.0f;
        }

        float outL = softLimitCeiling(l * gain);
        float outR = softLimitCeiling(r * gain);
        buffer[i * 2] = outL;
        buffer[i * 2 + 1] = outR;

        const float outPeak = std::max(std::abs(outL), std::abs(outR));
        if (outPeak > maxPeakSeen) maxPeakSeen = outPeak;
    }

    const float grDb = (minGainSeen < 0.9999f) ? (20.0f * std::log10(minGainSeen)) : 0.0f;
    lastGainReductionDb_.store(grDb);
    lastOutputPeak_.store(maxPeakSeen);
}

} // namespace musicspeed
