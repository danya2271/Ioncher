#include "ioncher/motion.hpp"
#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace ioncher {
namespace {
double unit(double value) {
    if (!std::isfinite(value)) throw std::invalid_argument("Non-finite motion input");
    return std::clamp(value, 0.0, 1.0);
}
void validate(Rect rect) {
    if (!std::isfinite(rect.left) || !std::isfinite(rect.top) ||
        !std::isfinite(rect.right) || !std::isfinite(rect.bottom) ||
        rect.width() <= 0 || rect.height() <= 0 ||
        std::abs(rect.left) > 32768 || std::abs(rect.top) > 32768 ||
        std::abs(rect.right) > 32768 || std::abs(rect.bottom) > 32768)
        throw std::invalid_argument("Invalid motion rectangle");
}
double cubic(double t, double a, double b) {
    const double u = 1.0 - t;
    return 3 * u * u * t * a + 3 * u * t * t * b + t * t * t;
}
double reveal(double p, double begin, double end) {
    const double t = unit((p - begin) / (end - begin));
    return t * t * (3 - 2 * t);
}
}
double window_curve(double time) {
    const double x = unit(time);
    if (x == 0 || x == 1) return x;
    double lo = 0, hi = 1;
    for (int i = 0; i < 24; ++i) {
        const double t = (lo + hi) / 2;
        if (cubic(t, .22, .12) < x) lo = t; else hi = t;
    }
    return cubic((lo + hi) / 2, 0, 1);
}
double settle_curve(double time, double initial_speed) {
    const double t = unit(time);
    if (!std::isfinite(initial_speed)) throw std::invalid_argument("Invalid release speed");
    const double speed = std::clamp(initial_speed, 0.0, 3.0);
    return unit((speed - 2) * t * t * t + (3 - 2 * speed) * t * t + speed * t);
}
Rect between(Rect from, Rect to, double progress) {
    validate(from); validate(to);
    const double p = unit(progress);
    if (p == 0) return from;
    if (p == 1) return to;
    return {from.left + (to.left - from.left) * p, from.top + (to.top - from.top) * p,
            from.right + (to.right - from.right) * p, from.bottom + (to.bottom - from.bottom) * p};
}
Rect follow_finger(Rect source, double progress, double horizontal) {
    validate(source);
    const double p = unit(progress);
    if (!std::isfinite(horizontal)) throw std::invalid_argument("Invalid horizontal travel");
    const double scale = 1 - .65 * p;
    const double w = source.width() * scale, h = source.height() * scale;
    const double bottom = source.bottom - source.height() * .55 * p;
    const double x = (source.left + source.right) / 2 +
        std::clamp(horizontal, -1.0, 1.0) * source.height() * .35;
    return {x - w / 2, bottom - h, x + w / 2, bottom};
}
Pose cover(double source_width, double source_height, Rect frame) {
    validate(frame);
    if (!std::isfinite(source_width) || !std::isfinite(source_height) ||
        source_width < 1 || source_height < 1 || source_width > 32768 || source_height > 32768)
        throw std::invalid_argument("Invalid source dimensions");
    const double scale = std::max(frame.width() / source_width, frame.height() / source_height);
    const double w = std::min(frame.width() / scale, source_width);
    const double h = std::min(frame.height() / scale, source_height);
    const double left = (source_width - w) / 2;
    const double top = (source_height - h) / 2;
    return {scale, frame.left - left * scale, frame.top - top * scale,
            left, top, left + w, top + h};
}
WindowFrame window_frame(Rect source, Rect icon, bool opening, double time) {
    const double p = opening ? window_curve(time) : 1 - window_curve(1 - unit(time));
    const Rect bounds = between(opening ? icon : source, opening ? source : icon, p);
    const double alpha = opening ? reveal(p, 0, .12) : 1 - reveal(p, .65, .97);
    return {bounds, alpha, opening ? p : 1 - p,
            std::min(bounds.width(), bounds.height()) * .22 * (opening ? 1 - p : p)};
}
}
