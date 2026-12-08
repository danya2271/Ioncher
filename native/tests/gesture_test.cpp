#include "ioncher/gesture.hpp"
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>

static void check(bool condition, const char* message) {
    if (!condition) { std::cerr << message << '\n'; std::exit(1); }
}
static ioncher::GestureState begin() {
    ioncher::GestureState state{};
    ioncher::gesture_begin(state, 500, 2390, 1000, 2400, 20);
    return state;
}
int main() {
    using D = ioncher::Destination;
    auto s = begin();
    check(ioncher::gesture_end(s, 501, 2385, 1080, false) == D::cancel, "Tap committed");
    s = begin();
    ioncher::gesture_move(s, 500, 2220, 1040);
    check(s[10] == 1 && s[11] == 1, "Vertical capture missing");
    check(ioncher::gesture_end(s, 500, 1960, 1100, false) == D::home, "Fling did not go HOME");
    s = begin();
    ioncher::gesture_move(s, 500, 1850, 1300);
    check(ioncher::gesture_end(s, 500, 1850, 1500, false) == D::overview, "Pause did not go Overview");
    check(std::abs(s[13]) < .001, "Pause retained stale velocity");
    for (const double hz : {60., 90., 120.}) {
        s = begin();
        ioncher::gesture_move(s, 500, 2090, 1100);
        for (int n = 1; n <= static_cast<int>(hz * .12); ++n)
            ioncher::gesture_move(s, 500, 2090 + (n % 2 ? 2 : -2), 1100 + static_cast<std::int64_t>(n * 1000 / hz));
        check(ioncher::gesture_end(s, 500, 2090, 1230, false) == D::overview,
              "Hold jitter fell through to HOME");
    }
    s = begin();
    for (int n = 1; n <= 12; ++n) ioncher::gesture_move(s, 500, 2390 - n * 40, 1000 + n * 100);
    check(ioncher::gesture_end(s, 500, 1910, 2200, false) == D::overview, "Deliberate slow drag did not open overview");
    s = begin();
    ioncher::gesture_move(s, 500, 2200, 1200);
    ioncher::gesture_move(s, 500, 2000, 1400);
    check(ioncher::gesture_end(s, 500, 1800, 1600, false) == D::home, "Long moving swipe confused with pause");
    s = begin();
    ioncher::gesture_move(s, 500, 1700, 1200);
    ioncher::gesture_move(s, 500, 2100, 1320);
    check(ioncher::gesture_end(s, 500, 2380, 1400, false) == D::cancel, "Reverse did not cancel");
    s = begin();
    ioncher::gesture_move(s, 50, 2340, 1200);
    check(!s[11] && ioncher::gesture_end(s, 50, 2340, 1250, false) == D::cancel, "Horizontal claimed");
    for (const double hz : {60., 90., 120.}) {
        s = begin();
        for (int i = 1; i <= static_cast<int>(hz / 4); ++i) {
            const double t = i / hz;
            ioncher::gesture_move(s, 500 + 100 * t, 2390 - 2400 * t,
                                  1000 + static_cast<std::int64_t>(t * 1000));
            check(s[12] >= 0 && s[12] <= 1 && std::abs(s[13]) <= 8 &&
                std::abs(s[14]) <= 1, "Unbounded published state");
        }
        check(ioncher::gesture_end(s, 525, 1790, 1300, true) == D::cancel, "Input CANCEL committed");
    }
    s = begin();
    ioncher::gesture_move(s, 600, 1800, 1200);
    const auto previous = s;
    ioncher::gesture_move(s, 800, 900, 1100);
    check(s == previous, "Out-of-order MOVE changed state");
    check(ioncher::gesture_end(s, 600, 1800, 1100, false) == D::cancel, "Stale UP committed");
    check(ioncher::gesture_end(s, 600, 1800, 1400, false) == D::cancel, "Duplicate UP committed");
    for (double bad : {std::numeric_limits<double>::quiet_NaN(), std::numeric_limits<double>::infinity()}) {
        s = begin();
        try { ioncher::gesture_begin(s, 500, 2000, 1000, bad, 20); check(false, "Invalid geometry accepted"); }
        catch (const std::invalid_argument&) {}
        s[8] = bad;
        try { ioncher::gesture_move(s, 500, 1800, 1200); check(false, "Poisoned state accepted"); }
        catch (const std::invalid_argument&) {}
    }
    std::cout << "Gesture: tap, HOME, pause, reverse, CANCEL, ordering, bounded state OK\n";
}
