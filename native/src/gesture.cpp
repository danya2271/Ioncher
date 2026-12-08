#include "ioncher/gesture.hpp"
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace ioncher {
namespace {
enum Slot { start_x, start_y, previous_y, displacement, horizontal, velocity,
            previous_time, last_motion, height, slop, down, dragging,
            progress, release_velocity, offset_x };
constexpr std::int64_t max_time = 9007199254740991LL;
bool coordinate(double value) { return std::isfinite(value) && std::abs(value) <= 32768; }
void validate(const GestureState& s) {
    for (double value : s)
        if (!std::isfinite(value)) throw std::invalid_argument("Non-finite gesture state");
    if ((s[down] != 0 && s[down] != 1) || (s[dragging] != 0 && s[dragging] != 1) ||
        s[previous_time] < 0 || s[previous_time] > max_time ||
        s[last_motion] < 0 || s[last_motion] > s[previous_time] ||
        s[progress] < 0 || s[progress] > 1 || std::abs(s[release_velocity]) > 8 ||
        std::abs(s[offset_x]) > 1 ||
        (s[down] && (s[height] <= 0 || s[height] > 32768 || s[slop] <= 0 || s[slop] > 32768)))
        throw std::invalid_argument("Invalid gesture state");
}
void publish(GestureState& s) {
    s[progress] = std::clamp((s[displacement] - s[slop]) / (s[height] * .55), 0.0, 1.0);
    s[release_velocity] = std::clamp(s[velocity] / .55, -8.0, 8.0);
    s[offset_x] = std::clamp(s[horizontal], -1.0, 1.0);
}
}
void gesture_begin(GestureState& s, double x, double y, std::int64_t time,
                   double display_height, double touch_slop) {
    if (!coordinate(x) || !coordinate(y) || time < 0 || time > max_time ||
        !std::isfinite(display_height) || display_height <= 0 || display_height > 32768 ||
        !std::isfinite(touch_slop) || touch_slop <= 0 || touch_slop > 32768)
        throw std::invalid_argument("Invalid gesture geometry");
    s = {};
    s[start_x] = x; s[start_y] = s[previous_y] = y;
    s[previous_time] = s[last_motion] = static_cast<double>(time);
    s[height] = display_height; s[slop] = touch_slop; s[down] = 1;
}
void gesture_move(GestureState& s, double x, double y, std::int64_t time) {
    validate(s);
    if (!s[down] || !coordinate(x) || !coordinate(y) || time < 0 || time > max_time ||
        static_cast<double>(time) < s[previous_time]) return;
    s[displacement] = s[start_y] - y;
    s[horizontal] = (x - s[start_x]) / s[height];
    const double dt = static_cast<double>(time) - s[previous_time];
    if (dt > 0) {
        const double sample = (s[previous_y] - y) * 1000 / dt / s[height];
        const double weight = 1 - std::exp(-dt / 24);
        s[velocity] += (sample - s[velocity]) * weight;
    }
    // Track the last deliberate fast movement, not subpixel hand tremor during a hold.
    if (dt > 0 && std::abs((s[previous_y] - y) * 1000 / dt / s[height]) > .32)
        s[last_motion] = static_cast<double>(time);
    s[previous_y] = y; s[previous_time] = static_cast<double>(time);
    if (!s[dragging] && s[displacement] > s[slop] &&
        s[displacement] > std::abs(x - s[start_x]) * 1.3) s[dragging] = 1;
    publish(s);
}
Destination gesture_end(GestureState& s, double x, double y, std::int64_t time, bool cancelled) {
    validate(s);
    if (!s[down]) return Destination::cancel;
    // Invalid terminal events must not commit a stale HOME/overview decision.
    if (!coordinate(x) || !coordinate(y) || time < 0 || time > max_time ||
        static_cast<double>(time) < s[previous_time]) {
        s[down] = 0;
        return Destination::cancel;
    }
    gesture_move(s, x, y, time);
    s[down] = 0;
    if (cancelled || !s[dragging] || s[progress] < .04 || s[velocity] < -.35)
        return Destination::cancel;
    if (s[progress] >= .10 && std::abs(s[velocity]) <= .32 &&
        (static_cast<double>(time) - s[last_motion] >= 90 ||
         (s[progress] >= .22 && std::abs(s[velocity]) <= .22)))
        return Destination::overview;
    if (s[progress] >= .16 || s[velocity] > .45) return Destination::home;
    return Destination::cancel;
}
}
