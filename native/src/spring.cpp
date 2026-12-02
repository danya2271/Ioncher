#include "ioncher/spring.hpp"
#include <algorithm>
#include <cmath>
#include <numbers>
#include <stdexcept>

namespace ioncher {
Spring::Spring(double frequency_hz, double damping_ratio)
    : omega_(2.0 * std::numbers::pi * frequency_hz), damping_(damping_ratio) {
    if (!std::isfinite(frequency_hz) || !std::isfinite(damping_ratio) ||
        frequency_hz <= 0.0 || damping_ratio < 0.0)
        throw std::invalid_argument("Invalid spring configuration");
}
void Spring::reset(double value, double velocity) {
    if (!std::isfinite(value) || !std::isfinite(velocity)) return;
    value_ = target_ = value;
    velocity_ = velocity;
}
void Spring::target(double value) {
    if (std::isfinite(value)) target_ = value;
}
bool Spring::settled(double tolerance) const {
    return std::abs(value_ - target_) < tolerance &&
        std::abs(velocity_) < tolerance * omega_;
}
double Spring::step(double seconds) {
    if (!std::isfinite(seconds) || seconds <= 0.0) return value_;
    // Long pauses settle, instead of replaying minutes of animation after resume.
    const double dt = std::min(seconds, 10.0);
    const double x = value_ - target_;
    if (std::abs(damping_ - 1.0) < 1e-6) {
        const double b = velocity_ + omega_ * x;
        const double decay = std::exp(-omega_ * dt);
        value_ = target_ + (x + b * dt) * decay;
        velocity_ = (velocity_ - omega_ * b * dt) * decay;
    } else if (damping_ < 1.0) {
        const double a = damping_ * omega_;
        const double w = omega_ * std::sqrt(1.0 - damping_ * damping_);
        const double b = (velocity_ + a * x) / w;
        const double c = std::cos(w * dt), s = std::sin(w * dt);
        const double decay = std::exp(-a * dt);
        value_ = target_ + decay * (x * c + b * s);
        velocity_ = decay * ((b * w - a * x) * c - (x * w + a * b) * s);
    } else {
        const double r = std::sqrt(damping_ * damping_ - 1.0);
        const double r1 = -omega_ * (damping_ - r);
        const double r2 = -omega_ * (damping_ + r);
        const double c1 = (velocity_ - r2 * x) / (r1 - r2);
        const double c2 = x - c1;
        const double a = c1 * std::exp(r1 * dt), b = c2 * std::exp(r2 * dt);
        value_ = target_ + a + b;
        velocity_ = r1 * a + r2 * b;
    }
    if (settled()) { value_ = target_; velocity_ = 0.0; }
    return value_;
}
}
