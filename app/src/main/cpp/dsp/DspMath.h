#pragma once

#include <algorithm>
#include <cmath>

namespace musicspeed {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kTwoPi = 6.28318530717958647692f;

inline float clampf(float v, float lo, float hi) {
    return std::max(lo, std::min(hi, v));
}

// Completely linear below [threshold] (-0.3 dBFS by default) so normal audio passes with 0 dB
// loss and zero harmonic distortion; smoothly limits peaks into [ceiling] without hard clipping.
inline float softLimitCeiling(float x, float threshold = 0.966f, float ceiling = 0.992f) {
    const float ax = std::abs(x);
    if (ax <= threshold) return x;
    const float headroom = std::max(1e-4f, ceiling - threshold);
    const float excess = (ax - threshold) / headroom;
    const float limited = threshold + headroom * std::tanh(excess);
    return (x >= 0.0f) ? limited : -limited;
}

} // namespace musicspeed
