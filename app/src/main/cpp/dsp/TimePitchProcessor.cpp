#include "TimePitchProcessor.h"
#include "DspMath.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace musicspeed {

namespace {
constexpr float kTempoBypassEps = 0.0005f;
constexpr float kPitchBypassEps = 0.005f;
constexpr float kMaxStretchMakeupGain = 1.38f; // +2.8 dB ceiling so stretched signals never bloat or pump
}

void TimePitchProcessor::prepare(double sampleRate, int maxOutputFrames) {
    sampleRate_ = std::max(8000.0, sampleRate);
    maxOutFrames_ = std::clamp(maxOutputFrames, 256, kMaxPlanarOutFrames);

    inPlanarL_.assign(kMaxPlanarInFrames, 0.0f);
    inPlanarR_.assign(kMaxPlanarInFrames, 0.0f);
    outPlanarL_.assign(kMaxPlanarOutFrames, 0.0f);
    outPlanarR_.assign(kMaxPlanarOutFrames, 0.0f);
    fadeBuf_.assign(kCrossfadeFrames * 2, 0.0f);

    configureStretch();
    reset();
}

void TimePitchProcessor::configureStretch() {
    const float sr = static_cast<float>(sampleRate_);
    switch (qualityMode_) {
        case 0:
            // Battery Saver: lighter FFT window & split computation
            stretch_.presetCheaper(2, sr, true);
            break;
        case 2:
            // Studio Quality: full-block STFT accuracy
            stretch_.presetDefault(2, sr, false);
            break;
        case 1:
        default:
            // Balanced: full default STFT with split computation across callbacks
            stretch_.presetDefault(2, sr, true);
            break;
    }
    appliedStretchPitch_ = currentPitchSemitones_;
    stretch_.setTransposeSemitones(appliedStretchPitch_);
}

void TimePitchProcessor::setQualityMode(int qualityMode, bool smoothTransitions) {
    const int clampedMode = std::clamp(qualityMode, 0, 2);
    smoothTransitions_ = smoothTransitions;
    if (clampedMode != qualityMode_) {
        qualityMode_ = clampedMode;
        configureStretch();
    }
}

void TimePitchProcessor::reset() {
    stretch_.reset();
    currentTempoRatio_ = targetTempoRatio_;
    currentPitchSemitones_ = targetPitchSemitones_;
    appliedStretchPitch_ = currentPitchSemitones_;
    stretch_.setTransposeSemitones(appliedStretchPitch_);

    inBypass_ = isUnityBypass();
    crossfadeRemaining_ = 0;
    tailRemainingFrames_ = 0;
    inputFrameAccum_ = 0.0;
    smoothedInRmsSq_ = 0.0f;
    smoothedOutRmsSq_ = 0.0f;
    currentMakeupGain_ = 1.0f;
}

void TimePitchProcessor::setParameters(float tempoRatio, float pitchSemitones) {
    targetTempoRatio_ = clampf(tempoRatio, 0.15f, 5.0f);
    targetPitchSemitones_ = clampf(pitchSemitones, -24.0f, 24.0f);
}

bool TimePitchProcessor::isUnityBypass() const {
    return std::abs(targetTempoRatio_ - 1.0f) < kTempoBypassEps &&
           std::abs(targetPitchSemitones_) < kPitchBypassEps;
}

int TimePitchProcessor::getLatencyFrames() const {
    if (inBypass_) return 0;
    return stretch_.outputLatency();
}

int TimePitchProcessor::getTailFlushFrames() const {
    if (inBypass_) return 0;
    return std::max(0, stretch_.outputLatency());
}

float TimePitchProcessor::getLastMakeupGainDb() const {
    return (currentMakeupGain_ > 1.0001f) ? (20.0f * std::log10(currentMakeupGain_)) : 0.0f;
}

int TimePitchProcessor::computeRequiredInputFrames(int outputFrames) {
    if (outputFrames <= 0) return 0;
    if (isUnityBypass() && inBypass_) {
        return std::min(outputFrames, kMaxPlanarOutFrames);
    }
    const double projected = inputFrameAccum_ + static_cast<double>(outputFrames) * static_cast<double>(currentTempoRatio_);
    const int req = static_cast<int>(std::floor(projected + 0.5));
    return std::clamp(req, 1, kMaxPlanarInFrames);
}

int TimePitchProcessor::processChunk(
    const float* inputStereo,
    int inputFramesAvailable,
    float* outputStereo,
    int maxOutputFrames,
    int* outInputFramesConsumed
) {
    if (!inputStereo || !outputStereo || maxOutputFrames <= 0 || inputFramesAvailable <= 0) {
        if (outInputFramesConsumed) *outInputFramesConsumed = 0;
        return 0;
    }

    const int outFrames = std::min(maxOutputFrames, kMaxPlanarOutFrames);
    const bool wantBypass = isUnityBypass();

    // Fast, bit-perfect Unity Bypass when at 100% tempo and 0.00 pitch
    if (wantBypass && inBypass_ && crossfadeRemaining_ == 0) {
        const int frames = std::min(inputFramesAvailable, outFrames);
        std::memcpy(outputStereo, inputStereo, static_cast<size_t>(frames) * 2 * sizeof(float));
        if (outInputFramesConsumed) *outInputFramesConsumed = frames;
        return frames;
    }

    // Handle transition INTO unity bypass (smooth 128-frame crossfade out of Signalsmith)
    if (wantBypass && !inBypass_) {
        const int frames = std::min(inputFramesAvailable, outFrames);
        const int fadeCount = std::min(frames, kCrossfadeFrames);

        for (int i = 0; i < frames; ++i) {
            inPlanarL_[i] = inputStereo[i * 2];
            inPlanarR_[i] = inputStereo[i * 2 + 1];
        }
        float* inPtrs[2] = {inPlanarL_.data(), inPlanarR_.data()};
        float* outPtrs[2] = {outPlanarL_.data(), outPlanarR_.data()};
        stretch_.setTransposeSemitones(0.0f);
        stretch_.process(inPtrs, frames, outPtrs, frames);

        for (int i = 0; i < fadeCount; ++i) {
            const float alpha = static_cast<float>(i + 1) / static_cast<float>(fadeCount);
            const float wetGain = (1.0f - alpha) * currentMakeupGain_;
            outputStereo[i * 2] = outPlanarL_[i] * wetGain + inputStereo[i * 2] * alpha;
            outputStereo[i * 2 + 1] = outPlanarR_[i] * wetGain + inputStereo[i * 2 + 1] * alpha;
        }
        if (frames > fadeCount) {
            std::memcpy(
                outputStereo + fadeCount * 2,
                inputStereo + fadeCount * 2,
                static_cast<size_t>(frames - fadeCount) * 2 * sizeof(float)
            );
        }

        inBypass_ = true;
        currentTempoRatio_ = 1.0f;
        currentPitchSemitones_ = 0.0f;
        appliedStretchPitch_ = 0.0f;
        currentMakeupGain_ = 1.0f;
        smoothedInRmsSq_ = 0.0f;
        smoothedOutRmsSq_ = 0.0f;
        inputFrameAccum_ = 0.0;
        stretch_.reset();
        if (outInputFramesConsumed) *outInputFramesConsumed = frames;
        return frames;
    }

    // Transition OUT of unity bypass into Signalsmith Stretch
    const bool enteringStretch = inBypass_ && !wantBypass;
    if (enteringStretch) {
        inBypass_ = false;
        stretch_.reset();
        currentTempoRatio_ = targetTempoRatio_;
        currentPitchSemitones_ = targetPitchSemitones_;
        appliedStretchPitch_ = currentPitchSemitones_;
        stretch_.setTransposeSemitones(appliedStretchPitch_);
        inputFrameAccum_ = 0.0;
        smoothedInRmsSq_ = 0.0f;
        smoothedOutRmsSq_ = 0.0f;
        currentMakeupGain_ = 1.0f;
        crossfadeRemaining_ = kCrossfadeFrames;
    } else {
        // Smooth live slider updates across blocks with accurate 0.10 semitone precision
        if (smoothTransitions_) {
            const float tempoDiff = targetTempoRatio_ - currentTempoRatio_;
            currentTempoRatio_ = (std::abs(tempoDiff) < 0.001f) ? targetTempoRatio_ : (currentTempoRatio_ + 0.30f * tempoDiff);

            const float pitchDiff = targetPitchSemitones_ - currentPitchSemitones_;
            currentPitchSemitones_ = (std::abs(pitchDiff) < 0.002f) ? targetPitchSemitones_ : (currentPitchSemitones_ + 0.40f * pitchDiff);
        } else {
            currentTempoRatio_ = targetTempoRatio_;
            currentPitchSemitones_ = targetPitchSemitones_;
        }

        if (std::abs(currentPitchSemitones_ - appliedStretchPitch_) > 0.001f) {
            appliedStretchPitch_ = currentPitchSemitones_;
            stretch_.setTransposeSemitones(appliedStretchPitch_);
        }
    }

    // Compute exact integer input frames needed for this output block while preserving long-term fractional tempo
    inputFrameAccum_ += static_cast<double>(outFrames) * static_cast<double>(currentTempoRatio_);
    int inFrames = static_cast<int>(std::floor(inputFrameAccum_ + 0.5));
    inFrames = std::clamp(inFrames, 1, kMaxPlanarInFrames);

    int actualOutFrames = outFrames;
    if (inFrames > inputFramesAvailable) {
        inFrames = inputFramesAvailable;
        actualOutFrames = std::clamp(
            static_cast<int>(std::floor(static_cast<double>(inFrames) / static_cast<double>(currentTempoRatio_))),
            1,
            outFrames
        );
        inputFrameAccum_ = 0.0;
    } else {
        inputFrameAccum_ -= static_cast<double>(inFrames);
    }

    // De-interleave stereo input & accumulate short-term input energy
    double inEnergy = 0.0;
    float inPeak = 0.0f;
    for (int i = 0; i < inFrames; ++i) {
        const float l = inputStereo[i * 2];
        const float r = inputStereo[i * 2 + 1];
        inPlanarL_[i] = l;
        inPlanarR_[i] = r;
        inEnergy += static_cast<double>(l) * l + static_cast<double>(r) * r;
        inPeak = std::max(inPeak, std::max(std::abs(l), std::abs(r)));
    }

    float* inPtrs[2] = {inPlanarL_.data(), inPlanarR_.data()};
    float* outPtrs[2] = {outPlanarL_.data(), outPlanarR_.data()};

    stretch_.process(inPtrs, inFrames, outPtrs, actualOutFrames);

    // Measure short-term Signalsmith output RMS vs input RMS to preserve equal perceived loudness
    double outEnergy = 0.0;
    float outPeak = 0.0f;
    for (int i = 0; i < actualOutFrames; ++i) {
        float l = outPlanarL_[i];
        float r = outPlanarR_[i];
        if (!std::isfinite(l)) l = 0.0f;
        if (!std::isfinite(r)) r = 0.0f;
        outPlanarL_[i] = l;
        outPlanarR_[i] = r;
        outEnergy += static_cast<double>(l) * l + static_cast<double>(r) * r;
        outPeak = std::max(outPeak, std::max(std::abs(l), std::abs(r)));
    }

    const float blockInRmsSq = static_cast<float>(inEnergy / std::max(1, inFrames * 2));
    const float blockOutRmsSq = static_cast<float>(outEnergy / std::max(1, actualOutFrames * 2));

    // Only adapt RMS compensation when both input and output carry real signal (ignore silence/tail)
    float targetMakeup = 1.0f;
    if (blockInRmsSq > 1e-5f && blockOutRmsSq > 1e-5f) {
        const float rmsAlpha = 0.08f; // Smooth ~250ms RMS tracker (zero pumping)
        smoothedInRmsSq_ = (smoothedInRmsSq_ <= 0.0f)
            ? blockInRmsSq
            : (smoothedInRmsSq_ + rmsAlpha * (blockInRmsSq - smoothedInRmsSq_));
        smoothedOutRmsSq_ = (smoothedOutRmsSq_ <= 0.0f)
            ? blockOutRmsSq
            : (smoothedOutRmsSq_ + rmsAlpha * (blockOutRmsSq - smoothedOutRmsSq_));

        if (smoothedOutRmsSq_ > 1e-6f && smoothedInRmsSq_ > smoothedOutRmsSq_) {
            const float desiredGain = std::sqrt(smoothedInRmsSq_ / smoothedOutRmsSq_);
            // Also respect available headroom below 0.98 so loud signals aren't pushed into hard limiting
            const float safeHeadroomGain = (outPeak > 1e-4f) ? std::max(1.0f, 0.96f / outPeak) : kMaxStretchMakeupGain;
            targetMakeup = clampf(desiredGain, 1.0f, std::min(kMaxStretchMakeupGain, safeHeadroomGain));
        }
    } else {
        targetMakeup = currentMakeupGain_;
    }

    const float prevMakeup = currentMakeupGain_;
    const float nextMakeup = prevMakeup + 0.15f * (targetMakeup - prevMakeup);
    const float invFrames = 1.0f / static_cast<float>(std::max(1, actualOutFrames));

    for (int i = 0; i < actualOutFrames; ++i) {
        const float g = prevMakeup + (nextMakeup - prevMakeup) * (static_cast<float>(i + 1) * invFrames);
        outputStereo[i * 2] = outPlanarL_[i] * g;
        outputStereo[i * 2 + 1] = outPlanarR_[i] * g;
    }
    currentMakeupGain_ = nextMakeup;

    // If we just transitioned out of unity bypass, short fade-in avoids STFT startup transient click
    if (crossfadeRemaining_ > 0) {
        const int fadeN = std::min(actualOutFrames, crossfadeRemaining_);
        for (int i = 0; i < fadeN; ++i) {
            const float alpha = static_cast<float>(kCrossfadeFrames - crossfadeRemaining_ + i + 1) / static_cast<float>(kCrossfadeFrames);
            const int dryIdx = std::min(i, inFrames - 1);
            outputStereo[i * 2] = inputStereo[dryIdx * 2] * (1.0f - alpha) + outputStereo[i * 2] * alpha;
            outputStereo[i * 2 + 1] = inputStereo[dryIdx * 2 + 1] * (1.0f - alpha) + outputStereo[i * 2 + 1] * alpha;
        }
        crossfadeRemaining_ -= fadeN;
    }

    tailRemainingFrames_ = stretch_.outputLatency();
    if (outInputFramesConsumed) *outInputFramesConsumed = inFrames;
    return actualOutFrames;
}

int TimePitchProcessor::flushTail(float* outputStereo, int maxOutputFrames) {
    if (!outputStereo || maxOutputFrames <= 0 || inBypass_ || tailRemainingFrames_ <= 0) {
        return 0;
    }

    const int toFlush = std::min({maxOutputFrames, kMaxPlanarOutFrames, tailRemainingFrames_});
    if (toFlush <= 0) return 0;

    float* outPtrs[2] = {outPlanarL_.data(), outPlanarR_.data()};
    stretch_.flush(outPtrs, toFlush, currentTempoRatio_);

    for (int i = 0; i < toFlush; ++i) {
        float l = outPlanarL_[i] * currentMakeupGain_;
        float r = outPlanarR_[i] * currentMakeupGain_;
        if (!std::isfinite(l)) l = 0.0f;
        if (!std::isfinite(r)) r = 0.0f;
        outputStereo[i * 2] = l;
        outputStereo[i * 2 + 1] = r;
    }

    tailRemainingFrames_ -= toFlush;
    return toFlush;
}

} // namespace musicspeed
