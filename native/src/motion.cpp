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
}
double bezier_curve(double time, double x1, double y1, double x2, double y2) {
    for (double control : {x1, y1, x2, y2})
        if (!std::isfinite(control) || control < 0 || control > 1)
            throw std::invalid_argument("Invalid Bezier controls");
    const double x = unit(time);
    if (x == 0 || x == 1) return x;
    double lo = 0, hi = 1;
    for (int i = 0; i < 24; ++i) {
        const double t = (lo + hi) / 2;
        if (cubic(t, x1, x2) < x) lo = t; else hi = t;
    }
    return cubic((lo + hi) / 2, y1, y2);
}
double window_curve(double time) {
    return bezier_curve(time, .22, 0, .12, 1);
}
double reveal_curve(double value, double begin, double end) {
    if (!std::isfinite(value) || !std::isfinite(begin) || !std::isfinite(end) || end <= begin)
        throw std::invalid_argument("Invalid reveal interval");
    const double t = unit((value - begin) / (end - begin));
    return t * t * (3 - 2 * t);
}
double settle_curve(double time, double initial_speed) {
    const double t = unit(time);
    if (!std::isfinite(initial_speed)) throw std::invalid_argument("Invalid release speed");
    const double speed = std::clamp(initial_speed, 0.0, 3.0);
    return unit((speed - 2) * t * t * t + (3 - 2 * speed) * t * t + speed * t);
}
Rect between(Rect from, Rect to, double progress, bool arc) {
    validate(from); validate(to);
    const double p = unit(progress);
    if (p == 0) return from;
    if (p == 1) return to;
    const double offset = arc ? (to.top - from.top) * -.12 * 4 * p * (1 - p) : 0;
    return {from.left + (to.left - from.left) * p, from.top + (to.top - from.top) * p + offset,
            from.right + (to.right - from.right) * p, from.bottom + (to.bottom - from.bottom) * p + offset};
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
Rect overview_card(Rect viewport, Rect source) {
    validate(viewport); validate(source);
    const double scale = std::min(viewport.width() * .76 / source.width(),
                                  viewport.height() * .68 / source.height());
    const double x = (viewport.left + viewport.right) / 2;
    const double y = viewport.top + viewport.height() * .48;
    const double w = source.width() * scale, h = source.height() * scale;
    return {x - w / 2, y - h / 2, x + w / 2, y + h / 2};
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
    const double alpha = opening ? reveal_curve(p, 0, .12) : 1 - reveal_curve(p, .65, .97);
    return {bounds, alpha, opening ? p : 1 - p,
            std::min(bounds.width(), bounds.height()) * .22 * (opening ? 1 - p : p)};
}
void recents_frame(std::span<const float> geometry, double progress, Destination destination,
                   int selected, double horizontal, double start_depth, double start_panel,
                   std::span<float> output) {
    const auto count = geometry.size() / 12;
    if (count < 1 || count > 32 || geometry.size() != count * 12 || output.size() != count * 6 + 2 ||
        selected < 0 || selected >= static_cast<int>(count) ||
        destination < Destination::drag || destination > Destination::cancel ||
        !std::isfinite(horizontal) || std::abs(horizontal) > 1 ||
        !std::isfinite(start_depth) || start_depth < 0 || start_depth > 1 ||
        !std::isfinite(start_panel) || start_panel < 0 || start_panel > 1)
        throw std::invalid_argument("Invalid recents batch");
    const double p = unit(progress);
    const bool dragging = destination == Destination::drag;
    const double end = destination == Destination::overview ? 1 : 0;
    const double depth = dragging ? p : start_depth + (end - start_depth) * p;
    const double panel = dragging ? p : start_panel + (end - start_panel) * p;
    auto rect = [&](std::size_t offset) {
        return Rect{geometry[offset], geometry[offset + 1], geometry[offset + 2], geometry[offset + 3]};
    };
    // Reject the complete input before touching output.
    for (std::size_t i = 0; i < count * 12; i += 4) validate(rect(i));
    for (std::size_t i = 0; i < count; ++i) {
        const Rect source = rect(i * 12);
        const Rect start = rect(i * 12 + 4);
        const Rect end_rect = rect(i * 12 + 8);
        const Rect bounds = dragging ? follow_finger(source, p, horizontal) :
            destination == Destination::cancel && static_cast<int>(i) != selected ? start :
            between(start, end_rect, p);
        const double alpha = destination == Destination::home ? 1 - reveal_curve(p, .65, .97) :
            destination == Destination::cancel && static_cast<int>(i) != selected ? 1 - p : 1;
        const double radius = std::clamp(std::min(bounds.width(), bounds.height()) *
            (destination == Destination::home ? .045 + .175 * p : .045 * depth), 0.0, 4096.0);
        const std::size_t j = i * 6;
        output[j] = static_cast<float>(bounds.left); output[j + 1] = static_cast<float>(bounds.top);
        output[j + 2] = static_cast<float>(bounds.right); output[j + 3] = static_cast<float>(bounds.bottom);
        output[j + 4] = static_cast<float>(alpha); output[j + 5] = static_cast<float>(radius);
    }
    output[count * 6] = static_cast<float>(depth);
    output[count * 6 + 1] = static_cast<float>(panel);
}
}
