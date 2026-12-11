#include "ioncher/motion.hpp"
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <array>
#include <algorithm>

static void check(bool condition, const char* message) {
    if (!condition) { std::cerr << message << '\n'; std::exit(1); }
}
int main() {
    check(ioncher::settlement_millis(.1, 0) < ioncher::settlement_millis(1, 0), "Short return was not faster");
    check(ioncher::settlement_millis(.5, 5) < ioncher::settlement_millis(.5, 0), "Fling did not shorten return");
    for (double remaining : {0., .1, .5, 1.}) for (double speed : {0., 1., 4., 8.}) {
        double duration = ioncher::settlement_millis(remaining, speed);
        check(duration >= 140 && duration <= 260, "Settlement budget exceeded");
    }
    check(ioncher::quadratic_curve(.5) == .75, "Close is not quadratic ease-out");
    const std::array<double, 3> closing{1, -1.3, 0};
    std::array<double, 3> closed{};
    ioncher::quadratic_frame(closing, 0, .34, true, closed);
    check(closed[0] == closing[0] && std::abs(closed[1] - closing[1]) < 1e-10,
          "Quadratic retarget lost initial velocity");
    ioncher::quadratic_frame(closing, .17, .34, false, closed);
    check(closed[0] == .25, "Quadratic close midpoint changed");
    ioncher::quadratic_frame(closing, .34, .34, true, closed);
    check(closed[0] == 0 && closed[1] == 0, "Fast close missed exact endpoint");
    // The close and backdrop trajectories are sampled in parallel for the overlap.
    constexpr double overlap_time = .064;
    const std::array<double, 6> brake{600, 720, 600+720*overlap_time/3, .34, 1.2, .34+1.2*overlap_time/3};
    const std::array<double, 6> follower{560, -1000, 140, .28, -.4, 0};
    auto blended = follower;
    ioncher::overlap_frame(brake, 0, overlap_time, blended);
    check(blended[0] == brake[0] && std::abs(blended[1]-brake[1]) < 1e-10, "Overlap reset outgoing window momentum");
    check(blended[3] == brake[3] && std::abs(blended[4]-brake[4]) < 1e-10, "Overlap reset outgoing wallpaper momentum");
    blended = follower;
    ioncher::overlap_frame(brake, overlap_time - 1e-8, overlap_time, blended);
    check(std::abs(blended[0]-follower[0]) < 1e-8 && std::abs(blended[1]-follower[1]) < .01,
          "Overlap did not join incoming position and velocity");
    blended = follower;
    ioncher::overlap_frame(brake, overlap_time, overlap_time, blended);
    check(blended == follower, "Overlap changed the settled incoming frame");
    // Retarget after a partial open: zero-time reversal must preserve pose AND speed.
    for (double hz : {60., 90., 120.}) {
        std::array<double, 3> sample{0, 0, 1}, reference = sample;
        for (int i = 0; i < 12; ++i) ioncher::spring_step(sample, 1 / hz, 3.5);
        ioncher::spring_step(reference, 12 / hz, 3.5);
        check(std::abs(sample[0] - reference[0]) < 1e-10 &&
              std::abs(sample[1] - reference[1]) < 1e-10, "Spring depends on frame rate");
        sample[2] = 0;
        const auto before = sample;
        ioncher::spring_step(sample, 0, 3.5);
        check(sample == before, "Retarget reset position or velocity");
        ioncher::spring_step(sample, .8, 3.5);
        check(std::abs(sample[0]) < .001, "Reversed spring missed target");
    }
    std::array<double, 6> malformed{1, 2, 3, 4, 5, std::numeric_limits<double>::quiet_NaN()};
    const auto untouched = malformed;
    try { ioncher::spring_step(malformed, .016, 3); check(false, "Invalid spring accepted"); }
    catch (const std::invalid_argument&) {}
    check(malformed[0] == untouched[0] && malformed[1] == untouched[1], "Partial spring write");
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
    {
        constexpr double duration = .064;
        const std::array<double, 6> start{150, 900, 150 + 900 * duration / 3,
                                         .30, -2, .30 - 2 * duration / 3};
        std::array<double, 6> result{};
        ioncher::brake_frame(start, 0, duration, result);
        check(result[0] == start[0] && std::abs(result[1] - start[1]) < 1e-8 &&
              result[3] == start[3] && std::abs(result[4] - start[4]) < 1e-8,
              "Return brake changed the presented pose/velocity");
        for (const double hz : {60., 90., 120.}) {
            auto previous = result;
            for (double time = 1 / hz; time < duration * 1.5; time += 1 / hz) {
                ioncher::brake_frame(start, time, duration, result);
                check(result[0] >= previous[0] && result[0] <= start[2] &&
                      result[1] >= 0 && result[1] <= previous[1] &&
                      result[3] <= previous[3] && result[3] >= start[5], "Return brake accelerated or overshot");
                previous = result;
            }
            ioncher::brake_frame(start, 0, duration, result);
        }
        ioncher::brake_frame(start, duration, duration, result);
        check(result[0] == start[2] && result[1] == 0 && result[3] == start[5] && result[4] == 0,
              "Return brake did not reach exact rest");
        const auto before = result;
        try { ioncher::brake_frame(start, -1, duration, result); check(false, "Negative brake time accepted"); }
        catch (const std::invalid_argument&) {}
        check(result == before, "Invalid brake time partially changed pose");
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
    const auto card = ioncher::overview_card({0, 0, 1080, 2412}, source);
    check(std::abs(card.width() / card.height() - source.width() / source.height()) < 1e-8,
          "Overview card distorted source aspect");
    check(card.left > 0 && card.right < 1080, "Overview card escaped viewport");
    const auto curved = ioncher::between(source, icon, .5, true);
    const auto straight = ioncher::between(source, icon, .5);
    check(curved.left == straight.left && curved.top != straight.top, "Arc missing or moved sideways");
    check(ioncher::between(source, icon, 1, true).bottom == icon.bottom, "Arc missed endpoint");
    using D = ioncher::Destination;
    std::array<float, 24> geometry{
        0, 80, 1080, 1820, 130, 280, 950, 1680, 50, 1850, 150, 1950,
        0, 80, 1080, 1820, 1210, 280, 2030, 1680, 0, 80, 1080, 1820
    };
    std::array<float, 14> output{};
    for (const double hz : {60., 90., 120.}) {
        const int frames = static_cast<int>(hz * .42);
        for (const auto d : {D::drag, D::home, D::overview, D::cancel}) {
            for (int i = 0; i <= frames; ++i) {
                const double p = static_cast<double>(i) / frames;
                ioncher::recents_frame(geometry, p, d, 0, .1, .53, .41, output);
                for (const float value : output) check(std::isfinite(value), "Non-finite batch channel");
                check(output[4] >= 0 && output[4] <= 1 && output[10] >= 0 && output[10] <= 1 &&
                    output[12] >= 0 && output[12] <= 1 && output[13] >= 0 && output[13] <= 1,
                    "Batch channels out of range");
                if (d == D::cancel)
                    check(output[6] == geometry[16] && output[7] == geometry[17] &&
                          output[8] == geometry[18] && output[9] == geometry[19],
                          "Unselected card expanded during task selection");
            }
        }
    }
    ioncher::recents_frame(geometry, 1, D::home, 0, 0, .53, .41, output);
    check(output[0] == 50 && output[1] == 1850 && output[2] == 150 && output[3] == 1950 &&
        output[4] == 0 && output[12] == 0 && output[13] == 0, "Batch HOME missed icon/depth endpoint");
    ioncher::recents_frame(geometry, .53, D::drag, 0, .1, 0, 0, output);
    const auto finger_before_release = output;
    // Freeze the presented frame before changing destination.
    for (std::size_t i = 0; i < 2; ++i)
        std::copy_n(output.begin() + i * 6, 4, geometry.begin() + i * 12 + 4);
    ioncher::recents_frame(geometry, 0, D::home, 0, .1, .53, .53, output);
    for (std::size_t i = 0; i < 2; ++i)
        for (std::size_t j = 0; j < 4; ++j)
            check(output[i * 6 + j] == finger_before_release[i * 6 + j],
                  "Finger-up jumped to a different frame");
    const auto unmodified = output;
    geometry[23] = std::numeric_limits<float>::quiet_NaN();
    try {
        ioncher::recents_frame(geometry, .5, D::home, 0, 0, .5, .5, output);
        check(false, "Invalid batch accepted");
    } catch (const std::invalid_argument&) {}
    check(output == unmodified, "Invalid batch partially wrote output");
    try {
        ioncher::recents_frame(std::span<const float>{}, .5, D::home, 0, 0, .5, .5, output);
        check(false, "Empty batch accepted");
    } catch (const std::invalid_argument&) {}
    std::cout << "Motion: frame-rate independence, exact endpoints, crop, finger travel, invalid inputs OK\n";
}
