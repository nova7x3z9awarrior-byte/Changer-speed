#include "OboeAudioEngine.h"
#include "../dsp/DspMath.h"
#include <algorithm>
#include <cmath>
#include <cstring>

namespace musicspeed {

inline int32_t when_latency_target(int mode, int32_t burst) {
    if (mode == 0) {
        return std::clamp(burst * 2, 512, 2048);
    } else if (mode == 2) {
        return std::clamp(burst * 6, 3072, 8192);
    }
    return std::clamp(burst * 4, 1536, 4096);
}

OboeAudioEngine::OboeAudioEngine() {
    ringBuf_.assign(static_cast<size_t>(kRingCapacityFrames) * 2, 0.0f);
    rawReadBuf_.assign(kMaxStagingFrames * 2, 0.0f);
    processedBuf_.assign(kMaxStagingFrames * 2, 0.0f);
    timePitch_.prepare(48000.0, 4096);
    effects_.prepare(48000.0);
}

OboeAudioEngine::~OboeAudioEngine() {
    closeStream();
}

bool OboeAudioEngine::openStreamWithFallback(int preferredSampleRate, int framesPerBurst) {
    const int mode = latencyMode_.load();
    const int customFrames = configuredBufferFrames_.load();

    struct Attempt {
        oboe::AudioApi api;
        oboe::PerformanceMode perfMode;
    };

    std::vector<Attempt> attempts;
    if (mode == 0) {
        // Low latency mode
        attempts = {
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::LowLatency},
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::None},
            {oboe::AudioApi::OpenSLES, oboe::PerformanceMode::None}
        };
    } else if (mode == 2) {
        // Stable mode: prioritize larger power-saving / regular stream headroom to eliminate background xRuns
        attempts = {
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::PowerSaving},
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::None},
            {oboe::AudioApi::OpenSLES, oboe::PerformanceMode::None}
        };
    } else {
        // Balanced mode
        attempts = {
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::None},
            {oboe::AudioApi::Unspecified, oboe::PerformanceMode::PowerSaving},
            {oboe::AudioApi::OpenSLES, oboe::PerformanceMode::None}
        };
    }

    for (const auto& attempt : attempts) {
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
               ->setAudioApi(attempt.api)
               ->setPerformanceMode(attempt.perfMode)
               ->setSharingMode(oboe::SharingMode::Shared)
               ->setFormat(oboe::AudioFormat::Float)
               ->setChannelCount(oboe::ChannelCount::Stereo)
               ->setUsage(oboe::Usage::Media)
               ->setContentType(oboe::ContentType::Music)
               ->setDataCallback(this)
               ->setErrorCallback(this);

        if (preferredSampleRate > 0) {
            builder.setSampleRate(preferredSampleRate);
        }
        if (framesPerBurst > 0) {
            builder.setFramesPerDataCallback(framesPerBurst);
        }

        std::shared_ptr<oboe::AudioStream> candidate;
        if (builder.openStream(candidate) == oboe::Result::OK && candidate) {
            const int32_t burst = std::max(1, candidate->getFramesPerBurst());
            const int32_t cap = std::max(burst, candidate->getBufferCapacityInFrames());
            const int32_t autoTarget = when_latency_target(mode, burst);
            const int32_t requested = customFrames > 0 ? customFrames : autoTarget;
            const int32_t desired = std::min(cap, std::max(burst * 2, requested));
            candidate->setBufferSizeInFrames(desired);
            stream_ = candidate;
            return true;
        }
    }
    return false;
}

bool OboeAudioEngine::initStream(int preferredSampleRate, int framesPerBurst) {
    std::lock_guard<std::mutex> slock(streamMutex_);
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
    streamDisconnected_.store(false);

    if (!openStreamWithFallback(preferredSampleRate, framesPerBurst) || !stream_) {
        return false;
    }

    const int sr = std::max(8000, stream_->getSampleRate());
    streamSampleRate_.store(sr);
    {
        std::lock_guard<std::mutex> dlock(dataMutex_);
        timePitch_.prepare(sr, 4096);
        effects_.prepare(sr);
    }
    paramsDirty_.store(true);

    const oboe::Result startRes = stream_->requestStart();
    if (startRes != oboe::Result::OK) {
        stream_->close();
        stream_.reset();
        return false;
    }

    auto latencyRes = stream_->calculateLatencyMillis();
    if (latencyRes) {
        cachedLatencyMs_.store(latencyRes.value());
    }
    return true;
}

void OboeAudioEngine::closeStream() {
    isPlaying_.store(false);
    std::lock_guard<std::mutex> slock(streamMutex_);
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
}

bool OboeAudioEngine::isStreamOpen() const {
    std::lock_guard<std::mutex> slock(streamMutex_);
    return stream_ != nullptr;
}

double OboeAudioEngine::getOutputLatencyMs() const {
    return cachedLatencyMs_.load();
}

int64_t OboeAudioEngine::getUnderrunCount() const {
    return cachedXRuns_.load();
}

bool OboeAudioEngine::consumeStreamDisconnected() {
    return streamDisconnected_.exchange(false);
}

void OboeAudioEngine::beginStreamingTrack(int sampleRate, int64_t estimatedTotalFrames) {
    isPlaying_.store(false);
    std::lock_guard<std::mutex> lock(dataMutex_);
    sourceSampleRate_.store(std::max(8000, sampleRate));
    ringStartFrame_ = 0;
    ringWriteFrame_ = 0;
    expectedTotalFrames_ = std::max<int64_t>(0, estimatedTotalFrames);
    eofReached_ = false;
    atomicRingWrite_.store(0);
    atomicExpectedTotal_.store(expectedTotalFrames_);
    currentFrame_.store(0);
    trackFinished_.store(false);
    timePitch_.prepare(sourceSampleRate_.load(), 4096);
    effects_.prepare(sourceSampleRate_.load());
    paramsDirty_.store(true);
}

void OboeAudioEngine::pushStreamPcm(const float* stereoPcm, int numFrames) {
    if (!stereoPcm || numFrames <= 0) return;
    std::lock_guard<std::mutex> lock(dataMutex_);

    const int64_t cap = kRingCapacityFrames;
    int offset = 0;
    int remaining = numFrames;
    if (remaining > cap) {
        offset = remaining - static_cast<int>(cap);
        remaining = static_cast<int>(cap);
        ringWriteFrame_ += offset;
    }

    int64_t writeIdx = ringWriteFrame_ % cap;
    const int64_t firstPart = std::min<int64_t>(remaining, cap - writeIdx);
    std::memcpy(
        ringBuf_.data() + writeIdx * 2,
        stereoPcm + offset * 2,
        static_cast<size_t>(firstPart) * 2 * sizeof(float)
    );
    const int64_t secondPart = remaining - firstPart;
    if (secondPart > 0) {
        std::memcpy(
            ringBuf_.data(),
            stereoPcm + (offset + firstPart) * 2,
            static_cast<size_t>(secondPart) * 2 * sizeof(float)
        );
    }

    ringWriteFrame_ += remaining;
    if (ringWriteFrame_ - ringStartFrame_ > cap) {
        ringStartFrame_ = ringWriteFrame_ - cap;
    }
    if (expectedTotalFrames_ < ringWriteFrame_) {
        expectedTotalFrames_ = ringWriteFrame_;
    }
    atomicRingWrite_.store(ringWriteFrame_);
    atomicExpectedTotal_.store(expectedTotalFrames_);
}

void OboeAudioEngine::markStreamEof() {
    std::lock_guard<std::mutex> lock(dataMutex_);
    eofReached_ = true;
    expectedTotalFrames_ = ringWriteFrame_;
    atomicExpectedTotal_.store(expectedTotalFrames_);
}

void OboeAudioEngine::resetForSeek(int64_t targetFrame) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    const int64_t clamped = std::max<int64_t>(0, targetFrame);
    ringStartFrame_ = clamped;
    ringWriteFrame_ = clamped;
    eofReached_ = false;
    atomicRingWrite_.store(clamped);
    currentFrame_.store(clamped);
    trackFinished_.store(false);
    timePitch_.reset();
    effects_.reset();
}

bool OboeAudioEngine::seekInBufferIfAvailable(double positionMs) {
    std::lock_guard<std::mutex> lock(dataMutex_);
    const int sr = sourceSampleRate_.load();
    const int64_t target = std::max<int64_t>(0, static_cast<int64_t>((positionMs * 0.001) * sr));
    const int64_t minAvailNeeded = eofReached_ ? 0 : 2048;
    if (target >= ringStartFrame_ && target + minAvailNeeded <= ringWriteFrame_) {
        currentFrame_.store(target);
        trackFinished_.store(false);
        timePitch_.reset();
        effects_.reset();
        return true;
    }
    return false;
}

double OboeAudioEngine::getBufferedAheadMs() const {
    const int sr = std::max(8000, sourceSampleRate_.load());
    const int64_t ahead = std::max<int64_t>(0, atomicRingWrite_.load() - currentFrame_.load());
    return (static_cast<double>(ahead) / static_cast<double>(sr)) * 1000.0;
}

void OboeAudioEngine::loadTrackPcm(const float* stereoPcm, int numFrames, int sampleRate) {
    beginStreamingTrack(sampleRate, numFrames);
    if (stereoPcm && numFrames > 0) {
        pushStreamPcm(stereoPcm, numFrames);
    }
    markStreamEof();
}

void OboeAudioEngine::clearTrack() {
    isPlaying_.store(false);
    std::lock_guard<std::mutex> lock(dataMutex_);
    ringStartFrame_ = 0;
    ringWriteFrame_ = 0;
    expectedTotalFrames_ = 0;
    eofReached_ = false;
    atomicRingWrite_.store(0);
    atomicExpectedTotal_.store(0);
    currentFrame_.store(0);
    trackFinished_.store(false);
}

bool OboeAudioEngine::play(bool allowWithoutOboe) {
    {
        std::lock_guard<std::mutex> dlock(dataMutex_);
        if (eofReached_ && ringWriteFrame_ > 0 && currentFrame_.load() >= ringWriteFrame_) {
            currentFrame_.store(ringStartFrame_);
            timePitch_.reset();
            effects_.reset();
        }
    }
    trackFinished_.store(false);

    if (allowWithoutOboe) {
        isPlaying_.store(true);
        return true;
    }

    bool streamReady = false;
    {
        std::lock_guard<std::mutex> slock(streamMutex_);
        if (stream_) {
            const auto state = stream_->getState();
            if (state == oboe::StreamState::Started || state == oboe::StreamState::Starting) {
                streamReady = true;
            } else if (state == oboe::StreamState::Paused || state == oboe::StreamState::Pausing ||
                       state == oboe::StreamState::Open || state == oboe::StreamState::Stopped) {
                streamReady = (stream_->requestStart() == oboe::Result::OK);
            }
        }
    }

    if (!streamReady) {
        const int targetSr = streamSampleRate_.load() > 0 ? streamSampleRate_.load() : sourceSampleRate_.load();
        streamReady = initStream(targetSr, 0);
    }

    isPlaying_.store(streamReady);
    return streamReady;
}

void OboeAudioEngine::pause() {
    isPlaying_.store(false);
}

void OboeAudioEngine::stop() {
    isPlaying_.store(false);
    currentFrame_.store(0);
    std::lock_guard<std::mutex> lock(dataMutex_);
    timePitch_.reset();
    effects_.reset();
}

void OboeAudioEngine::seekToMs(double positionMs) {
    seekInBufferIfAvailable(positionMs);
}

double OboeAudioEngine::getPositionMs() const {
    const int sr = std::max(8000, sourceSampleRate_.load());
    return (static_cast<double>(currentFrame_.load()) / static_cast<double>(sr)) * 1000.0;
}

double OboeAudioEngine::getDurationMs() const {
    const int sr = std::max(8000, sourceSampleRate_.load());
    return (static_cast<double>(atomicExpectedTotal_.load()) / static_cast<double>(sr)) * 1000.0;
}

bool OboeAudioEngine::consumeTrackFinished() {
    return trackFinished_.exchange(false);
}

void OboeAudioEngine::setTimePitchParams(float tempoPercent, float pitchSemitones) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    tempoRatio_ = clampf(tempoPercent / 100.0f, 0.15f, 5.0f);
    pitchSemitones_ = clampf(pitchSemitones, -24.0f, 24.0f);
    paramsDirty_.store(true);
}

void OboeAudioEngine::setReverbParams(
    bool enabled,
    float wet,
    float stereoWidth,
    float damping,
    float roomSize,
    float preDelayMs,
    float lowCutHz
) {
    std::lock_guard<std::mutex> lock(paramMutex_);
    reverbParams_.enabled = enabled;
    reverbParams_.wet = clampf(wet, 0.0f, 1.0f);
    reverbParams_.stereoWidth = clampf(stereoWidth, 0.0f, 1.0f);
    reverbParams_.damping = clampf(damping, 0.0f, 1.0f);
    reverbParams_.roomSize = clampf(roomSize, 0.0f, 1.0f);
    reverbParams_.preDelayMs = clampf(preDelayMs, 0.0f, 150.0f);
    reverbParams_.lowCutHz = clampf(lowCutHz, 20.0f, 600.0f);
    paramsDirty_.store(true);
}

void OboeAudioEngine::setEngineQualitySettings(
    int qualityMode,
    bool smoothTransitions,
    bool limiterEnabled,
    bool normalizationEnabled
) {
    effects_.setLimiterEnabled(limiterEnabled);
    effects_.setNormalizationEnabled(normalizationEnabled);
    std::lock_guard<std::mutex> lock(dataMutex_);
    timePitch_.setQualityMode(qualityMode, smoothTransitions);
}

void OboeAudioEngine::setAudioBufferConfig(int latencyMode, int bufferSizeFrames) {
    latencyMode_.store(std::clamp(latencyMode, 0, 2));
    configuredBufferFrames_.store(std::max(0, bufferSizeFrames));
}

void OboeAudioEngine::applyPendingParams() {
    if (!paramsDirty_.load()) return;
    std::unique_lock<std::mutex> lock(paramMutex_, std::try_to_lock);
    if (!lock.owns_lock()) return;

    timePitch_.setParameters(tempoRatio_, pitchSemitones_);
    effects_.setReverbParams(reverbParams_);
    paramsDirty_.store(false);
}

int OboeAudioEngine::readRingFramesLocked(int64_t startFrame, float* dstStereo, int numFrames) const {
    if (numFrames <= 0 || startFrame < ringStartFrame_ || startFrame >= ringWriteFrame_) {
        return 0;
    }
    const int64_t avail = ringWriteFrame_ - startFrame;
    const int toRead = static_cast<int>(std::min<int64_t>(numFrames, avail));
    if (toRead <= 0) return 0;

    const int64_t cap = kRingCapacityFrames;
    const int64_t readIdx = startFrame % cap;
    const int64_t firstPart = std::min<int64_t>(toRead, cap - readIdx);
    std::memcpy(dstStereo, ringBuf_.data() + readIdx * 2, static_cast<size_t>(firstPart) * 2 * sizeof(float));

    const int64_t secondPart = toRead - firstPart;
    if (secondPart > 0) {
        std::memcpy(dstStereo + firstPart * 2, ringBuf_.data(), static_cast<size_t>(secondPart) * 2 * sizeof(float));
    }
    return toRead;
}

int OboeAudioEngine::renderAudioBlock(float* outStereo, int numFrames) {
    if (!outStereo || numFrames <= 0) return 0;
    std::memset(outStereo, 0, static_cast<size_t>(numFrames) * 2 * sizeof(float));

    applyPendingParams();

    if (!isPlaying_.load()) {
        return 0;
    }

    std::unique_lock<std::mutex> lock(dataMutex_, std::try_to_lock);
    if (!lock.owns_lock()) {
        return 0;
    }

    const int framesToProcess = std::min(numFrames, 8192);
    int64_t pos = std::max(ringStartFrame_, currentFrame_.load());
    const int64_t avail = ringWriteFrame_ - pos;

    int produced = 0;

    if (avail > 0) {
        const int need = std::min(
            kMaxStagingFrames,
            timePitch_.computeRequiredInputFrames(framesToProcess)
        );
        const int got = readRingFramesLocked(pos, rawReadBuf_.data(), std::max(1, need));
        if (got > 0) {
            int consumed = 0;
            produced = timePitch_.processChunk(
                rawReadBuf_.data(),
                got,
                processedBuf_.data(),
                framesToProcess,
                &consumed
            );
            const int actualConsumed = std::min(got, std::max(0, consumed));
            const int64_t nextPos = pos + actualConsumed;
            currentFrame_.store(nextPos);

            // If we hit end-of-stream and still have space in this audio callback, drain Signalsmith tail
            if (eofReached_ && nextPos >= ringWriteFrame_ && produced < framesToProcess) {
                const int extraTail = timePitch_.flushTail(
                    processedBuf_.data() + produced * 2,
                    framesToProcess - produced
                );
                produced += extraTail;
            }
        }
    } else if (eofReached_) {
        // Drain remaining Signalsmith Stretch STFT tail cleanly before reporting track completion
        produced = timePitch_.flushTail(processedBuf_.data(), framesToProcess);
        if (produced <= 0 && ringWriteFrame_ > 0) {
            isPlaying_.store(false);
            trackFinished_.store(true);
            return 0;
        }
    }

    if (produced > 0) {
        effects_.processStereoInterleaved(processedBuf_.data(), produced);
        std::memcpy(outStereo, processedBuf_.data(), static_cast<size_t>(produced) * 2 * sizeof(float));
    }
    return produced;
}

oboe::DataCallbackResult OboeAudioEngine::onAudioReady(
    oboe::AudioStream* audioStream,
    void* audioData,
    int32_t numFrames
) {
    callbackCount_.fetch_add(1);
    auto* out = static_cast<float*>(audioData);
    renderAudioBlock(out, numFrames);

    if (audioStream) {
        auto xruns = audioStream->getXRunCount();
        if (xruns) {
            cachedXRuns_.store(xruns.value());
        }
        if ((callbackCount_.load() & 63) == 1) {
            auto lat = audioStream->calculateLatencyMillis();
            if (lat) {
                cachedLatencyMs_.store(lat.value());
            }
        }
    }
    return oboe::DataCallbackResult::Continue;
}

void OboeAudioEngine::onErrorAfterClose(oboe::AudioStream* /*audioStream*/, oboe::Result /*error*/) {
    // Never block or reacquire stream locks on Oboe's error thread; signal coordinator to recover cleanly.
    streamDisconnected_.store(true);
}

void OfflineDspSession::configure(
    int sampleRate,
    float tempoPercent,
    float pitchSemitones,
    bool reverbEnabled,
    float wet,
    float stereoWidth,
    float damping,
    float roomSize,
    float preDelayMs,
    float lowCutHz,
    int qualityMode,
    bool limiterEnabled,
    bool normalizationEnabled
) {
    const int sr = std::max(8000, sampleRate);
    tempoRatio_ = clampf(tempoPercent / 100.0f, 0.15f, 5.0f);
    timePitch_.prepare(sr, 4096);
    timePitch_.setQualityMode(qualityMode, false);
    timePitch_.setParameters(static_cast<float>(tempoRatio_), pitchSemitones);
    timePitch_.reset();

    ReverbParams rp{};
    rp.enabled = reverbEnabled;
    rp.wet = clampf(wet, 0.0f, 1.0f);
    rp.stereoWidth = clampf(stereoWidth, 0.0f, 1.0f);
    rp.damping = clampf(damping, 0.0f, 1.0f);
    rp.roomSize = clampf(roomSize, 0.0f, 1.0f);
    rp.preDelayMs = clampf(preDelayMs, 0.0f, 150.0f);
    rp.lowCutHz = clampf(lowCutHz, 20.0f, 600.0f);

    effects_.prepare(sr);
    effects_.setReverbParams(rp);
    effects_.setLimiterEnabled(limiterEnabled);
    effects_.setNormalizationEnabled(normalizationEnabled);
    effects_.reset();

    staging_.clear();
    staging_.reserve(32768 * 2);
    stagingFrames_ = 0;
}

int OfflineDspSession::processInputBlock(
    const float* inStereo,
    int inFrames,
    float* outStereo,
    int maxOutFrames
) {
    if (!outStereo || maxOutFrames <= 0) return 0;
    if (inStereo && inFrames > 0) {
        const size_t oldSz = static_cast<size_t>(stagingFrames_) * 2;
        const size_t addSz = static_cast<size_t>(inFrames) * 2;
        if (staging_.size() < oldSz + addSz) {
            staging_.resize(oldSz + addSz);
        }
        std::memcpy(staging_.data() + oldSz, inStereo, addSz * sizeof(float));
        stagingFrames_ += inFrames;
    }

    int totalOut = 0;
    while (stagingFrames_ > 0 && totalOut < maxOutFrames) {
        const int outSpace = std::min(2048, maxOutFrames - totalOut);
        const int minNeeded = std::max(1, timePitch_.computeRequiredInputFrames(outSpace));
        if (stagingFrames_ < minNeeded && inFrames > 0) {
            // Wait for more input chunks unless flushing
            break;
        }
        int consumed = 0;
        const int produced = timePitch_.processChunk(
            staging_.data(),
            stagingFrames_,
            outStereo + totalOut * 2,
            outSpace,
            &consumed
        );
        if (produced > 0) {
            effects_.processStereoInterleaved(outStereo + totalOut * 2, produced);
            totalOut += produced;
        }
        const int used = std::clamp(consumed, 0, stagingFrames_);
        if (used > 0) {
            const int remain = stagingFrames_ - used;
            if (remain > 0) {
                std::memmove(staging_.data(), staging_.data() + used * 2, static_cast<size_t>(remain) * 2 * sizeof(float));
            }
            stagingFrames_ = remain;
        } else {
            break;
        }
    }
    return totalOut;
}

int OfflineDspSession::flushTail(float* outStereo, int maxOutFrames) {
    if (!outStereo || maxOutFrames <= 0) return 0;
    int totalOut = 0;
    if (stagingFrames_ > 0) {
        totalOut += processInputBlock(nullptr, 0, outStereo, maxOutFrames);
    }
    while (totalOut < maxOutFrames) {
        const int tail = timePitch_.flushTail(outStereo + totalOut * 2, maxOutFrames - totalOut);
        if (tail <= 0) break;
        effects_.processStereoInterleaved(outStereo + totalOut * 2, tail);
        totalOut += tail;
    }
    return totalOut;
}

} // namespace musicspeed
