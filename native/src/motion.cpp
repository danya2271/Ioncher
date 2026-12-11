#include "ioncher/motion.hpp"
#include "ioncher/spring.hpp"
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
void spring_step(std::span<double> state, double seconds, double frequency) {
    if (state.empty() || state.size() > 24 || state.size() % 3 ||
        !std::isfinite(seconds) || seconds < 0 || seconds > 10 ||
        !std::isfinite(frequency) || frequency < 1 || frequency > 12)
        throw std::invalid_argument("Invalid spring sample");
    for (std::size_t i = 0; i < state.size(); ++i)
        if (!std::isfinite(state[i]) || std::abs(state[i]) > (i % 3 == 1 ? 1000000 : 32768))
            throw std::invalid_argument("Invalid spring channel");
    for (std::size_t i = 0; i < state.size(); i += 3) {
        Spring spring(frequency, 1);
        spring.reset(state[i], state[i + 1]);
        spring.target(state[i + 2]);
        state[i] = spring.step(seconds);
        state[i + 1] = spring.velocity();
    }
}
double settlement_millis(double remaining, double speed) {
    if (!std::isfinite(remaining) || remaining < 0 || remaining > 1 ||
        !std::isfinite(speed) || speed < 0 || speed > 8)
        throw std::invalid_argument("Invalid settlement timing");
    double milliseconds = 160 + 100 * std::sqrt(remaining);
    if (speed > .1) milliseconds = std::min(milliseconds, 1800 * remaining / speed);
    return std::clamp(milliseconds, 140.0, 260.0);
}
double quadratic_curve(double time) {
    const double t = unit(time);
    return t * (2 - t);
}
void quadratic_frame(std::span<const double> initial, double seconds, double duration,
                     bool carry_velocity, std::span<double> output) {
    if (initial.empty() || initial.size() > 24 || initial.size() % 3 || output.size() != initial.size() ||
        !std::isfinite(seconds) || seconds < 0 || !std::isfinite(duration) ||
        duration < .1 || duration > 1)
        throw std::invalid_argument("Invalid quadratic sample");
    for (std::size_t i = 0; i < initial.size(); ++i)
        if (!std::isfinite(initial[i]) || std::abs(initial[i]) > (i % 3 == 1 ? 1000000 : 32768))
            throw std::invalid_argument("Invalid quadratic channel");
    const double t = seconds >= duration ? 1 : seconds / duration, u = 1 - t;
    for (std::size_t i = 0; i < initial.size(); i += 3) {
        const double delta = initial[i + 2] - initial[i];
        const double correction = carry_velocity ? initial[i + 1] * duration - 2 * delta : 0;
        output[i] = t == 1 ? initial[i + 2] :
            initial[i] + delta * quadratic_curve(t) + correction * t * u * u;
        output[i + 1] = t == 1 ? 0 :
            (2 * delta * u + correction * u * (1 - 3 * t)) / duration;
        output[i + 2] = initial[i + 2];
    }
}

void overlap_frame(std::span<const double> brake, double seconds, double duration,
                   std::span<double> frame) {
    if (brake.empty() || brake.size() > 27 || brake.size() % 3 || frame.size() != brake.size() ||
        !std::isfinite(seconds) || seconds < 0 || !std::isfinite(duration) || duration < .016 || duration > .1)
        throw std::invalid_argument("Invalid motion overlap");
    for (std::size_t i = 0; i < brake.size(); ++i) {
        const double limit = i % 3 == 1 ? 1000000 : 32768;
        if (!std::isfinite(brake[i]) || !std::isfinite(frame[i]) ||
            std::abs(brake[i]) > limit || std::abs(frame[i]) > limit)
            throw std::invalid_argument("Invalid overlap channel");
    }
    if (seconds >= duration) return;
    const double t = seconds / duration, u = 1 - t;
    const double weight = t*t*(3-2*t), slope = 6*t*u/duration;
    const double travel = t*(3+t*(t-3)), speed = 3*u*u/duration;
    for (std::size_t i = 0; i < brake.size(); i += 3) {
        const double delta = brake[i+2] - brake[i];
        const double from = brake[i] + delta*travel, toward = frame[i] - from;
        frame[i] = from + weight*toward;
        frame[i+1] = (1-weight)*delta*speed + weight*frame[i+1] + slope*toward;
    }
}
void brake_frame(std::span<const double> anchor, double seconds, double duration,
                 std::span<double> output) {
    if (anchor.empty() || anchor.size() > 27 || anchor.size() % 3 || output.size() != anchor.size() ||
        !std::isfinite(seconds) || seconds < 0 || !std::isfinite(duration) || duration < .016 || duration > .1)
        throw std::invalid_argument("Invalid motion brake");
    for (std::size_t i = 0; i < anchor.size(); ++i)
        if (!std::isfinite(anchor[i]) || std::abs(anchor[i]) > (i % 3 == 1 ? 1000000 : 32768))
            throw std::invalid_argument("Invalid brake channel");
    const double u = 1 - std::clamp(seconds / duration, 0.0, 1.0);
    for (std::size_t i = 0; i < anchor.size(); i += 3) {
        const double delta = anchor[i+2] - anchor[i];
        output[i] = u == 0 ? anchor[i+2] : anchor[i] + delta * (1 - u*u*u);
        output[i+1] = 3 * delta * u*u / duration;
        output[i+2] = anchor[i+2];
    }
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
        const auto finger = follow_finger(source, p, horizontal);
        const auto primary_end = rect(static_cast<std::size_t>(selected) * 12 + 8);
        const double card_offset = (end_rect.left + end_rect.right - primary_end.left - primary_end.right) / 2;
        const Rect bounds = dragging ?
            (static_cast<int>(i) == selected ? finger : Rect{
                finger.left + card_offset, finger.top, finger.right + card_offset, finger.bottom}) :
            destination == Destination::cancel && static_cast<int>(i) != selected ? start :
            between(start, end_rect, p);
        const double alpha = dragging && static_cast<int>(i) != selected ? reveal_curve(p, .15, .5) :
            destination == Destination::home ? 1 - reveal_curve(p, .65, .97) :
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

namespace {
double smooth_unit(double v) { const double t = std::clamp(v, 0.0, 1.0); return t*t*(3-2*t); }
double morph_shape(IconMorphSpec s, double size) {
    const double contraction = s.full == s.icon ? 1 : std::clamp((s.full-size)/(s.full-s.icon), 0.0, 1.0);
    const double near = 1-smooth_unit((size/s.icon-1)/2.5);
    // .22f matches the public screen-space target used by Java/SurfaceControl.
    return size*(.04+(static_cast<double>(.22f)-.04)*near)*smooth_unit(contraction/.18);
}
}
IconMorphSample icon_morph(IconMorphSpec s, double size) {
    for (double v : {s.full,s.icon,s.from,s.alpha,s.radius,size})
        if (!std::isfinite(v)) throw std::invalid_argument("Non-finite morph");
    if (s.full<1 || s.icon<1 || s.from<1 || size<1 || s.full>32768 || s.icon>32768 ||
        s.from>32768 || size>32768 || s.alpha<0 || s.alpha>1 || s.radius<0 || s.radius>4096)
        throw std::invalid_argument("Invalid morph");
    const double to = s.opening ? s.full : s.icon;
    const double p = s.from == to ? 1 : std::clamp((size-s.from)/(to-s.from),0.0,1.0);
    if (p==0) return {s.alpha,s.radius};
    if (p==1) return {s.opening?1.0:0.0, s.opening?0.0:std::min(4096.0,s.icon*static_cast<double>(.22f))};
    const double base = smooth_unit((size/s.icon-1)/1.4), start = smooth_unit((s.from/s.icon-1)/1.4);
    double alpha;
    if (s.opening) {
        const double blend = start<.999999 ? std::clamp((base-start)/(1-start),0.0,1.0) : smooth_unit(p/.18);
        alpha = s.alpha+(1-s.alpha)*blend;
    } else alpha = s.alpha*(start>1e-6 ? std::min(1.0,base/start) : 1-smooth_unit(p));
    const double anchored = morph_shape(s,size)+(s.radius-morph_shape(s,s.from))*(1-smooth_unit(p));
    return {alpha,std::clamp(anchored,0.0,std::min(4096.0,size/2))};
}
void backdrop_frame(std::span<double> state, int destination, double depth, double size,
                    double icon_size, bool window, bool opening, bool joined) {
    if (state.size()!=5 || destination<0 || destination>3 || !std::isfinite(depth) || depth<0 || depth>1 ||
        !std::isfinite(size) || size<1 || size>32768 || !std::isfinite(icon_size) || icon_size<1 || icon_size>32768)
        throw std::invalid_argument("Invalid backdrop input");
    for (double v : state) if (!std::isfinite(v)) throw std::invalid_argument("Invalid backdrop state");
    if (state[0]<0 || state[0]>1 || state[1]<0 || state[1]>1 || state[2]<0 ||
        state[2]>(state[3]==1 ? 32768 : 1) ||
        state[3]<-1 || state[3]>3 || std::floor(state[3])!=state[3] || (state[4]!=-1 && state[4]!=1))
        throw std::invalid_argument("Unbounded backdrop state");
    const bool home = window ? !opening : destination==1;
    const double remaining_size = std::max(0.0, size-icon_size);
    const double strength = window ? depth : smooth_unit(depth/.15f);
    if (home) {
        if (state[3]!=1) { state[1] = state[3]<0 ? strength : state[0]; state[2] = remaining_size; }
        // Spread blur over the whole remaining close, not the last few icon-sized frames.
        // Quadratic ease-out leaves (1-t)^2 of the size gap: sqrt restores a broad fade.
        // BackdropBlur applies the single opacity smoothstep, with flat endpoint slopes.
        const double remaining = state[2]>0 ? std::clamp(remaining_size/state[2],0.0,1.0) : 0;
        state[0] = state[1]*std::sqrt(remaining);
        state[3] = 1;
    } else if (window && opening) {
        if (state[3]!=3) { state[1]=state[3]<0?depth:state[0]; state[2]=depth; }
        const double progress=state[2]<1 ? std::clamp((depth-state[2])/(1-state[2]),0.0,1.0) : 1;
        state[0]=state[1]+(1-state[1])*progress;
        state[3]=3;
    } else if (destination==0) {
        // Re-catch starts at the inherited pose/depth, not at an unblurred desktop.
        if (state[3]!=0) { state[1]=state[3]<0?0:state[0]; state[2]=state[3]<0?0:depth; }
        const double progress=state[2]<1 ? std::clamp((depth-state[2])/(1-state[2]),0.0,1.0) : 0;
        state[0]=state[1]+(1-state[1])*smooth_unit(progress/.15f);
        state[3]=0;
    } else { state[0]=strength; state[3]=destination; }
    state[4] = (destination==2 || destination==3) && !joined ? -1 : 1;
}
}
