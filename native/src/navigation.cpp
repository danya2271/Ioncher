#include "ioncher/navigation.hpp"
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace ioncher {
namespace {
enum Slot { origin_x, origin_y, previous_x, previous_time, dx, velocity, width, slop,
            direction, pressed, last_motion };
constexpr double max_time = 9007199254740991.0;
bool coordinate(double v) { return std::isfinite(v) && std::abs(v) <= 16384; }
void validate(const NavigationState& s) {
    for (double v : s) if (!std::isfinite(v)) throw std::invalid_argument("Non-finite navigation state");
    if (s[width] <= 0 || s[width] > 16384 || s[slop] <= 0 || s[slop] > s[width] ||
        s[direction] < 0 || s[direction] > 3 || std::floor(s[direction]) != s[direction] ||
        (s[pressed] != 0 && s[pressed] != 1) || s[previous_time] < 1 || s[previous_time] > max_time ||
        s[last_motion] < 1 || s[last_motion] > s[previous_time])
        throw std::invalid_argument("Invalid navigation state");
}
}
void navigation_begin(NavigationState& s, double x, double y, std::int64_t time,
                      double display_width, double touch_slop) {
    if (!coordinate(x) || !coordinate(y) || time < 1 || time > max_time ||
        !std::isfinite(display_width) || display_width <= 0 || display_width > 16384 ||
        !std::isfinite(touch_slop) || touch_slop <= 0 || touch_slop > display_width)
        throw std::invalid_argument("Invalid navigation geometry");
    s = {};
    s[origin_x] = s[previous_x] = x; s[origin_y] = y;
    s[previous_time] = s[last_motion] = static_cast<double>(time);
    s[width] = display_width; s[slop] = touch_slop; s[pressed] = 1;
}
NavigationDirection navigation_move(NavigationState& s, double x, double y, std::int64_t time) {
    validate(s);
    if (!s[pressed] || !coordinate(x) || !coordinate(y) || time < s[previous_time] || time > max_time)
        return static_cast<NavigationDirection>(s[direction]);
    const double dt = static_cast<double>(time) - s[previous_time];
    const double delta = x - s[previous_x];
    if (dt > 0) {
        const double sample = std::clamp(delta * 1000 / dt / s[width], -8.0, 8.0);
        s[velocity] += (sample - s[velocity]) * (1 - std::exp(-dt / 24));
    }
    if (std::abs(delta) > s[slop] * .08) s[last_motion] = static_cast<double>(time);
    s[dx] = x - s[origin_x];
    const double up = s[origin_y] - y;
    if (s[direction] == 0 && s[dx] * s[dx] + up * up >= s[slop] * s[slop]) {
        if (up > std::abs(s[dx]) * 1.3) s[direction] = 1;
        else if (std::abs(s[dx]) > std::abs(up) * 1.3) s[direction] = 2;
        else s[direction] = 3;
    }
    s[previous_x] = x; s[previous_time] = static_cast<double>(time);
    return static_cast<NavigationDirection>(s[direction]);
}
int navigation_end(NavigationState& s, double x, double y, std::int64_t time, bool cancelled) {
    validate(s);
    if (!s[pressed]) return 0;
    if (!coordinate(x) || !coordinate(y) || time < s[previous_time] || time > max_time) {
        s[pressed] = 0; return 0;
    }
    navigation_move(s, x, y, time);
    s[pressed] = 0;
    if (cancelled || s[direction] != 2) return 0;
    // A stationary finger cannot reuse a stale fling. Reverse velocity cancels rather
    // than selecting an older task solely because displacement once crossed a threshold.
    const double speed = time - s[last_motion] >= 140 ? 0 : s[velocity];
    const double distance = s[dx] / s[width];
    if (distance * speed < 0 && std::abs(speed) > .35) return 0;
    if (std::abs(distance) < .12 &&
        !(std::abs(distance) >= .035 && std::abs(speed) >= .65)) return 0;
    return distance > 0 ? 1 : -1;
}
}
