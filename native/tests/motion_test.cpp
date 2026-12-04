#include "ioncher/motion.hpp"
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>

static void check(bool condition, const char* message) {
    if (!condition) { std::cerr << message << '\n'; std::exit(1); }
}
int main() {
    const ioncher::Rect source{0, 80, 1080, 1820}, icon{50, 1850, 150, 1950};
    for (const bool opening : {false, true}) {
        for (const double hz : {60.0, 90.0, 120.0}) {
            double previous = -1;
            const int frames = static_cast<int>(hz * .42);
            for (int i = 0; i <= frames; ++i) {
                const double time = i == frames ? 1.0 : static_cast<double>(i) / frames;
                const double p = ioncher::window_curve(time);
                check(p >= previous && p >= 0 && p <= 1, "Window easing is not monotonic");
                previous = p;
                const auto f = ioncher::window_frame(source, icon, opening, time);
                check(f.alpha >= 0 && f.alpha <= 1 && f.depth >= 0 && f.depth <= 1, "Invalid frame channels");
                const auto pose = ioncher::cover(source.width(), source.height(), f.bounds);
                check(pose.scale > 0 && pose.crop_right > pose.crop_left &&
                    pose.crop_bottom > pose.crop_top, "Empty or stretched crop");
                const auto repeated = ioncher::window_frame(source, icon, opening, time);
                check(std::abs(repeated.bounds.left - f.bounds.left) < 1e-10,
                      "Same timestamp produced different geometry");
            }
        }
        const auto last = ioncher::window_frame(source, icon, opening, 1);
        check(last.bounds.left == (opening ? source.left : icon.left), "Wrong exact terminal position");
        check(last.alpha == (opening ? 1 : 0) && last.depth == (opening ? 1 : 0), "Endpoints disagree");
    }
    for (int i = 0; i <= 1000; ++i) {
        const double time = i / 1000.0;
        const auto opening = ioncher::window_frame(source, icon, true, time).bounds;
        const auto closing = ioncher::window_frame(source, icon, false, 1 - time).bounds;
        check(std::abs(opening.left - closing.left) < 1e-8 &&
              std::abs(opening.top - closing.top) < 1e-8 &&
              std::abs(opening.right - closing.right) < 1e-8 &&
              std::abs(opening.bottom - closing.bottom) < 1e-8,
              "Opening and closing are not geometric reverses");
    }
    check(ioncher::window_curve(.001) < .0001, "Resting start injected velocity");
    for (const double speed : {0.0, 1.0, 3.0}) {
        double previous = -1;
        for (int i = 0; i <= 100; ++i) {
            const double p = ioncher::settle_curve(i / 100.0, speed);
            check(p >= previous && p <= 1, "Settlement overshot destination");
            previous = p;
        }
    }
    const auto finger = ioncher::follow_finger(source, .4, 0);
    check(std::abs(finger.bottom - (source.bottom - source.height() * .55 * .4)) < 1e-8,
          "Window bottom does not follow finger");
    check(std::abs(finger.width() / finger.height() - source.width() / source.height()) < 1e-8,
          "Finger tracking distorted content");
    for (const double invalid : {std::numeric_limits<double>::quiet_NaN(),
                                std::numeric_limits<double>::infinity()}) {
        try { (void)ioncher::window_curve(invalid); check(false, "Non-finite time accepted"); }
        catch (const std::invalid_argument&) {}
    }
    try { (void)ioncher::cover(0, 100, icon); check(false, "Empty source accepted"); }
    catch (const std::invalid_argument&) {}
    std::cout << "Motion: frame-rate independence, exact endpoints, crop, finger travel, invalid inputs OK\n";
}
