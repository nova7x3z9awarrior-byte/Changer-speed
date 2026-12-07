#include <algorithm>
#include <cassert>
#include <cmath>
#include <iomanip>
#include <iostream>
#include <string>
#include <vector>
#include "../dsp/DspMath.h"
#include "../dsp/EffectsChain.h"
#include "../dsp/TimePitchProcessor.h"

using namespace musicspeed;

namespace {

struct LoudnessStats {
    double rmsDbfs = -120.0;
    double peakDbfs = -120.0;
    double truePeakDbfs = -120.0;
    double crestFactorDb = 0.0;
    double clippingPct = 0.0;
    float maxAbs = 0.0f;
};

double ampToDbfs(double amp) {
    if (amp <= 1e-9) return -120.0;
    return 20.0 * std::log10(amp);
}

// 4-point cubic Catmull-Rom 4x oversampled true peak estimator
float estimate4xTruePeak(const float* samples, int frames, int ch) {
    float maxTp = 0.0f;
    for (int f = 1; f + 2 < frames; ++f) {
        const float y0 = samples[(f - 1) * 2 + ch];
        const float y1 = samples[f * 2 + ch];
        const float y2 = samples[(f + 1) * 2 + ch];
        const float y3 = samples[(f + 2) * 2 + ch];
        for (int k = 0; k < 4; ++k) {
            const float t = k * 0.25f;
            const float c0 = y1;
            const float c1 = 0.5f * (y2 - y0);
            const float c2 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3;
            const float c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2);
            const float v = ((c3 * t + c2) * t + c1) * t + c0;
            maxTp = std::max(maxTp, std::abs(v));
        }
    }
    return maxTp;
}

LoudnessStats measureStats(const float* stereo, int startFrame, int numFrames) {
    LoudnessStats s;
    double sumSq = 0.0;
    int clipped = 0;
    const int totalSamples = numFrames * 2;
    for (int i = 0; i < totalSamples; ++i) {
        const float v = stereo[startFrame * 2 + i];
        assert(std::isfinite(v));
        const float a = std::abs(v);
        if (a > s.maxAbs) s.maxAbs = a;
        if (a > 0.998f) clipped++;
        sumSq += static_cast<double>(v) * static_cast<double>(v);
    }
    const double rms = std::sqrt(sumSq / std::max(1, totalSamples));
    const float tpL = estimate4xTruePeak(stereo + startFrame * 2, numFrames, 0);
    const float tpR = estimate4xTruePeak(stereo + startFrame * 2, numFrames, 1);
    const double tp = std::max<double>(s.maxAbs, std::max(tpL, tpR));

    s.rmsDbfs = ampToDbfs(rms);
    s.peakDbfs = ampToDbfs(s.maxAbs);
    s.truePeakDbfs = ampToDbfs(tp);
    s.crestFactorDb = s.peakDbfs - s.rmsDbfs;
    s.clippingPct = (100.0 * clipped) / std::max(1, totalSamples);
    return s;
}

std::vector<float> generateStereoSine(double freqL, double freqR, int sampleRate, int frames, float amp = 0.5f) {
    std::vector<float> pcm(frames * 2);
    for (int i = 0; i < frames; ++i) {
        pcm[i * 2] = amp * std::sin(2.0f * kPi * static_cast<float>(freqL) * i / sampleRate);
        pcm[i * 2 + 1] = amp * std::sin(2.0f * kPi * static_cast<float>(freqR) * i / sampleRate);
    }
    return pcm;
}

std::vector<float> generateVocalHarmonicSignal(int sampleRate, int frames, float scale = 0.52f) {
    std::vector<float> pcm(frames * 2);
    const double freqs[] = {220.0, 440.0, 660.0, 1100.0, 2200.0};
    const float weights[] = {0.42f, 0.32f, 0.16f, 0.06f, 0.04f};
    for (int i = 0; i < frames; ++i) {
        float l = 0.0f, r = 0.0f;
        for (int h = 0; h < 5; ++h) {
            const float ph = 2.0f * kPi * static_cast<float>(freqs[h]) * i / sampleRate;
            l += weights[h] * std::sin(ph);
            r += weights[h] * std::sin(ph + 0.08f * h);
        }
        pcm[i * 2] = l * scale;
        pcm[i * 2 + 1] = r * scale;
    }
    return pcm;
}

std::vector<float> generateInstrumentalMixSignal(int sampleRate, int frames, float scale = 0.65f) {
    std::vector<float> pcm(frames * 2);
    const double freqs[] = {55.0, 110.0, 246.9, 523.3, 1318.5, 3136.0};
    const float weights[] = {0.30f, 0.25f, 0.18f, 0.14f, 0.08f, 0.05f};
    for (int i = 0; i < frames; ++i) {
        float l = 0.0f, r = 0.0f;
        for (int h = 0; h < 6; ++h) {
            const float ph = 2.0f * kPi * static_cast<float>(freqs[h]) * i / sampleRate;
            l += weights[h] * std::sin(ph);
            r += weights[h] * std::sin(ph + 0.15f * ((h % 2 == 0) ? 1.0f : -1.0f));
        }
        pcm[i * 2] = l * scale;
        pcm[i * 2 + 1] = r * scale;
    }
    return pcm;
}

std::vector<float> generateBassHeavySignal(int sampleRate, int frames, float scale = 0.72f) {
    std::vector<float> pcm(frames * 2);
    const double freqs[] = {50.0, 82.4, 110.0, 220.0};
    const float weights[] = {0.45f, 0.30f, 0.16f, 0.09f};
    for (int i = 0; i < frames; ++i) {
        float v = 0.0f;
        for (int h = 0; h < 4; ++h) {
            v += weights[h] * std::sin(2.0f * kPi * static_cast<float>(freqs[h]) * i / sampleRate);
        }
        pcm[i * 2] = v * scale;
        pcm[i * 2 + 1] = v * scale * 0.98f;
    }
    return pcm;
}

double measureGoertzelMagnitude(const float* stereo, int channel, int startFrame, int numFrames, double targetHz, int sampleRate) {
    const double omega = 2.0 * 3.14159265358979323846 * targetHz / sampleRate;
    const double coeff = 2.0 * std::cos(omega);
    double q0 = 0.0, q1 = 0.0, q2 = 0.0;
    for (int i = 0; i < numFrames; ++i) {
        const double x = stereo[(startFrame + i) * 2 + channel];
        q0 = coeff * q1 - q2 + x;
        q2 = q1;
        q1 = q0;
    }
    return std::sqrt(q1 * q1 + q2 * q2 - q1 * q2 * coeff);
}

void runFullPipelineAndCheckLoudness(
    const std::string& label,
    const std::vector<float>& input,
    int sampleRate,
    float tempo,
    float pitchSt,
    const ReverbParams& reverbParams,
    double maxAllowedRmsDropDb,
    double maxAllowedGainRedDb
) {
    TimePitchProcessor proc;
    EffectsChain fx;
    proc.prepare(sampleRate, 1024);
    fx.prepare(sampleRate);
    // This suite validates time-stretch loudness preservation and limiter behavior.
    // Exercise the independent loudness normalizer in its dedicated test below.
    fx.setNormalizationEnabled(false);
    proc.setParameters(tempo, pitchSt);
    fx.setReverbParams(reverbParams);

    std::vector<float> fullOut;
    fullOut.reserve(sampleRate * 2);
    std::vector<float> block(2048);

    const int totalInFrames = static_cast<int>(input.size() / 2);
    int cursor = 0;
    for (int b = 0; b < 40; ++b) {
        const int req = proc.computeRequiredInputFrames(1024);
        if (cursor + req >= totalInFrames) break;
        int consumed = 0;
        int produced = proc.processChunk(input.data() + cursor * 2, req, block.data(), 1024, &consumed);
        assert(produced > 0);
        fx.processStereoInterleaved(block.data(), produced);
        cursor += consumed;
        fullOut.insert(fullOut.end(), block.begin(), block.begin() + produced * 2);
    }

    const int outFrames = static_cast<int>(fullOut.size() / 2);
    assert(outFrames > 16384);

    // Measure steady region after initial STFT warmup (skip first 8192 frames)
    const int skipFrames = 8192;
    const auto inStats = measureStats(input.data(), 0, std::min(totalInFrames, 24000));
    const auto outStats = measureStats(fullOut.data(), skipFrames, outFrames - skipFrames);
    const double rmsDiffDb = outStats.rmsDbfs - inStats.rmsDbfs;
    const float grDb = fx.getLastLimiterGainReductionDb();

    std::cout << std::fixed << std::setprecision(2)
              << "[" << label << "] "
              << "inRMS=" << inStats.rmsDbfs << "dBFS, outRMS=" << outStats.rmsDbfs << "dBFS "
              << "(delta=" << rmsDiffDb << "dB), "
              << "peak=" << outStats.peakDbfs << "dBFS, truePeak=" << outStats.truePeakDbfs << "dBFS, "
              << "crest=" << outStats.crestFactorDb << "dB, clip=" << outStats.clippingPct << "%, "
              << "makeup=" << proc.getLastMakeupGainDb() << "dB, limiterGR=" << grDb << "dB\n";

    assert(outStats.clippingPct == 0.0);
    assert(outStats.maxAbs <= 0.996f);
    assert(rmsDiffDb >= -maxAllowedRmsDropDb);
    assert(rmsDiffDb <= 2.8);
    assert(grDb <= maxAllowedGainRedDb);
}

} // namespace

int main() {
    constexpr int kSr = 48000;
    auto monoSine = generateStereoSine(440.0, 440.0, kSr, kSr * 2, 0.5f);
    auto dualSine = generateStereoSine(440.0, 1000.0, kSr, kSr * 2, 0.5f);
    auto vocalSig = generateVocalHarmonicSignal(kSr, kSr * 3);
    auto mixSig = generateInstrumentalMixSignal(kSr, kSr * 3);
    auto bassSig = generateBassHeavySignal(kSr, kSr * 3);

    // 1. Unity playback bypass: bit-exact pass-through & stereo channel preservation
    {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, 0.0f);
        assert(proc.isUnityBypass());
        assert(proc.getLatencyFrames() == 0);

        std::vector<float> out(2048);
        int consumed = 0;
        int produced = proc.processChunk(dualSine.data(), 4096, out.data(), 1024, &consumed);
        assert(produced == 1024);
        assert(consumed == 1024);
        for (int i = 0; i < produced * 2; ++i) {
            assert(std::abs(out[i] - dualSine[i]) < 1e-6f);
        }
    }

    // 2. Signalsmith Stretch Tempo Changes (15% .. 500%)
    auto longMonoSine = generateStereoSine(440.0, 440.0, kSr, kSr * 5, 0.5f);
    const float tempos[] = {0.15f, 0.50f, 0.75f, 1.25f, 1.50f, 2.0f, 3.5f, 5.0f};
    for (float t : tempos) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(t, 0.0f);

        std::vector<float> out(2048);
        int inCursor = 0;
        int totalOut = 0;
        double energy = 0.0;
        int steadySamples = 0;
        float maxAbs = 0.0f;
        int latencySkip = 16384;

        for (int b = 0; b < 64; ++b) {
            const int req = proc.computeRequiredInputFrames(1024);
            if (inCursor + req >= kSr * 5) break;
            int consumed = 0;
            int produced = proc.processChunk(longMonoSine.data() + inCursor * 2, req, out.data(), 1024, &consumed);
            assert(produced > 0);
            assert(consumed > 0);
            inCursor += consumed;
            for (int i = 0; i < produced * 2; ++i) {
                assert(std::isfinite(out[i]));
                const float a = std::abs(out[i]);
                if (a > maxAbs) maxAbs = a;
                if (totalOut + (i / 2) >= latencySkip) {
                    energy += out[i] * out[i];
                    steadySamples++;
                }
            }
            totalOut += produced;
        }
        assert(steadySamples > 4096);
        const double rms = std::sqrt(energy / steadySamples);
        std::cout << "[Tempo " << t << "x] rms=" << rms << " maxAbs=" << maxAbs
                  << " makeupDb=" << proc.getLastMakeupGainDb()
                  << " outFrames=" << totalOut << std::endl;
        assert(rms > 0.25 && maxAbs <= 0.99f);
    }

    // 3. Signalsmith Stretch Pitch Shifts (including 0.10 precision & +-12/24 st)
    {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, 12.0f); // +1 octave: 440Hz (L) -> 880Hz, 1000Hz (R) -> 2000Hz

        std::vector<float> fullOut;
        fullOut.reserve(kSr * 2);
        std::vector<float> blockOut(2048);
        int cursor = 0;
        for (int b = 0; b < 24; ++b) {
            const int req = proc.computeRequiredInputFrames(1024);
            int consumed = 0;
            int produced = proc.processChunk(dualSine.data() + cursor * 2, req, blockOut.data(), 1024, &consumed);
            cursor += consumed;
            fullOut.insert(fullOut.end(), blockOut.begin(), blockOut.begin() + produced * 2);
        }
        const int framesOut = static_cast<int>(fullOut.size() / 2);
        assert(framesOut >= 16384);
        const int checkStart = framesOut / 2;
        const int checkLen = 4096;
        const double magL880 = measureGoertzelMagnitude(fullOut.data(), 0, checkStart, checkLen, 880.0, kSr);
        const double magL440 = measureGoertzelMagnitude(fullOut.data(), 0, checkStart, checkLen, 440.0, kSr);
        const double magR2000 = measureGoertzelMagnitude(fullOut.data(), 1, checkStart, checkLen, 2000.0, kSr);
        const double magR880 = measureGoertzelMagnitude(fullOut.data(), 1, checkStart, checkLen, 880.0, kSr);
        assert(magL880 > magL440 * 4.0);
        assert(magR2000 > magR880 * 4.0);
    }

    const float pitches[] = {-24.0f, -12.0f, -3.5f, -0.2f, -0.1f, 0.1f, 0.2f, 5.0f, 12.0f, 24.0f};
    for (float p : pitches) {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.0f, p);
        assert(!proc.isUnityBypass());
        std::vector<float> out(2048);
        int cursor = 0;
        for (int b = 0; b < 8; ++b) {
            const int req = proc.computeRequiredInputFrames(1024);
            int consumed = 0;
            int produced = proc.processChunk(monoSine.data() + cursor * 2, req, out.data(), 1024, &consumed);
            assert(produced > 0);
            cursor += consumed;
            for (int i = 0; i < produced * 2; ++i) {
                assert(std::isfinite(out[i]));
                assert(std::abs(out[i]) <= 0.99f);
            }
        }
    }

    // 4. Objective Loudness & Peak Protection Measurement Suite across signals & modes
    ReverbParams reverbOff;
    reverbOff.enabled = false;

    ReverbParams neutralReverb;
    neutralReverb.enabled = true;
    neutralReverb.wet = 0.14f;
    neutralReverb.stereoWidth = 0.65f;
    neutralReverb.damping = 0.55f;
    neutralReverb.roomSize = 0.40f;
    neutralReverb.preDelayMs = 12.0f;
    neutralReverb.lowCutHz = 180.0f;

    std::cout << "\n--- Objective Audio Loudness & Limiter Verification ---\n";
    runFullPipelineAndCheckLoudness("Mix 1.0x Unity OFF", mixSig, kSr, 1.0f, 0.0f, reverbOff, 0.25, 0.01);
    runFullPipelineAndCheckLoudness("Mix 1.25x +0.0st OFF", mixSig, kSr, 1.25f, 0.0f, reverbOff, 1.50, 0.50);
    runFullPipelineAndCheckLoudness("Mix 1.50x +0.0st OFF", mixSig, kSr, 1.50f, 0.0f, reverbOff, 1.50, 0.50);
    runFullPipelineAndCheckLoudness("Mix 2.00x +0.0st OFF", mixSig, kSr, 2.00f, 0.0f, reverbOff, 1.60, 0.50);
    runFullPipelineAndCheckLoudness("Vocal 1.0x +4.0st OFF", vocalSig, kSr, 1.0f, 4.0f, reverbOff, 1.50, 0.50);
    runFullPipelineAndCheckLoudness("Vocal 1.0x -5.0st OFF", vocalSig, kSr, 1.0f, -5.0f, reverbOff, 1.50, 0.50);
    runFullPipelineAndCheckLoudness("Bass 1.0x +0.10st OFF", bassSig, kSr, 1.0f, 0.10f, reverbOff, 1.50, 0.50);
    runFullPipelineAndCheckLoudness("Mix 1.0x NeutralReverb", mixSig, kSr, 1.0f, 0.0f, neutralReverb, 0.80, 0.60);

    // 5. 6-Control EffectsChain Real-Time Transition & Normalization Verification
    {
        EffectsChain fx;
        fx.prepare(kSr);
        fx.setNormalizationEnabled(false);
        ReverbParams offParams;
        offParams.enabled = false;
        fx.setReverbParams(offParams);

        auto clean = generateStereoSine(440.0, 660.0, kSr, 2048, 0.7f);
        auto copy = clean;
        fx.processStereoInterleaved(copy.data(), 2048);
        for (size_t i = 0; i < copy.size(); ++i) {
            assert(std::abs(copy[i] - clean[i]) < 1e-6f);
        }

        // Sweep all 6 parameters (wet, stereoWidth, damping, roomSize, preDelayMs, lowCutHz)
        ReverbParams sweep = neutralReverb;
        for (int step = 0; step < 6; ++step) {
            sweep.wet = 0.1f + step * 0.14f;
            sweep.stereoWidth = 0.0f + step * 0.20f;
            sweep.damping = 0.15f + step * 0.15f;
            sweep.roomSize = 0.20f + step * 0.15f;
            sweep.preDelayMs = step * 25.0f;
            sweep.lowCutHz = 30.0f + step * 100.0f;
            fx.setReverbParams(sweep);
            auto block = generateStereoSine(330.0, 495.0, kSr, 1024, 0.65f);
            fx.processStereoInterleaved(block.data(), 1024);
            for (float v : block) {
                assert(std::isfinite(v));
                assert(std::abs(v) <= 0.996f);
            }
        }

        // Verify transparent gated loudness normalization gently lifts quiet track (-28 dBFS) without clipping
        EffectsChain normFx;
        normFx.prepare(kSr);
        normFx.setNormalizationEnabled(true);
        normFx.setReverbParams(offParams);
        auto quietSig = generateInstrumentalMixSignal(kSr, kSr * 2, 0.12f);
        const auto quietInStats = measureStats(quietSig.data(), 0, kSr * 2);
        for (int pos = 0; pos + 1024 <= kSr * 2; pos += 1024) {
            normFx.processStereoInterleaved(quietSig.data() + pos * 2, 1024);
        }
        const auto normOutStats = measureStats(quietSig.data(), kSr, kSr);
        assert(normOutStats.rmsDbfs > quietInStats.rmsDbfs + 2.0);
        assert(normOutStats.clippingPct == 0.0);
        assert(normOutStats.maxAbs <= 0.996f);
    }

    // 6. EOF tail flush & clean reset
    {
        TimePitchProcessor proc;
        proc.prepare(kSr, 1024);
        proc.setParameters(1.25f, 2.0f);
        std::vector<float> out(2048);
        int cursor = 0;
        for (int b = 0; b < 6; ++b) {
            const int req = proc.computeRequiredInputFrames(1024);
            int consumed = 0;
            proc.processChunk(monoSine.data() + cursor * 2, req, out.data(), 1024, &consumed);
            cursor += consumed;
        }
        int totalFlushed = 0;
        for (int f = 0; f < 16; ++f) {
            int flushed = proc.flushTail(out.data(), 1024);
            if (flushed <= 0) break;
            totalFlushed += flushed;
        }
        assert(totalFlushed > 0);
        proc.reset();
        assert(proc.flushTail(out.data(), 1024) == 0);
    }

    // 7. AudioQualityMode presets (Battery Saver / Balanced / Studio) & Limiter toggle
    {
        for (int q = 0; q <= 2; ++q) {
            TimePitchProcessor proc;
            proc.prepare(kSr, 1024);
            proc.setQualityMode(q, q != 0);
            proc.setParameters(1.25f, 2.0f);
            std::vector<float> out(2048);
            int consumed = 0;
            int produced = proc.processChunk(mixSig.data(), 2048, out.data(), 1024, &consumed);
            assert(produced > 0);
            for (int i = 0; i < produced * 2; ++i) {
                assert(std::isfinite(out[i]));
            }
        }

        EffectsChain fx;
        fx.prepare(kSr);
        fx.setNormalizationEnabled(false);
        fx.setLimiterEnabled(false);
        auto clean = generateStereoSine(440.0, 440.0, kSr, 1024, 0.97f);
        auto copy = clean;
        fx.processStereoInterleaved(copy.data(), 1024);
        assert(fx.getLastLimiterGainReductionDb() == 0.0f);
        fx.setLimiterEnabled(true);
    }

    std::cout << "All C++17 Signalsmith Stretch, 6-Param Reverb & Loudness tests passed!" << std::endl;
    return 0;
}
