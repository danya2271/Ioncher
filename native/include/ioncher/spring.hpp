#pragma once

namespace ioncher {
// Analytic damped harmonic oscillator. No Euler integration: stable at 60/90/120 Hz
// and after missed frames. Retargeting preserves velocity.
class Spring {
public:
    Spring(double frequency_hz = 5.5, double damping_ratio = 0.82);
    void reset(double value, double velocity = 0.0);
    void target(double value);
    double step(double seconds);
    double value() const { return value_; }
    double velocity() const { return velocity_; }
    bool settled(double tolerance = 0.001) const;
private:
    double omega_;
    double damping_;
    double value_ = 0.0;
    double velocity_ = 0.0;
    double target_ = 0.0;
};
}
