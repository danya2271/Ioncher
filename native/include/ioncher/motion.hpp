#pragma once
#include <span>

namespace ioncher {
struct Rect {
    double left, top, right, bottom;
    double width() const { return right - left; }
    double height() const { return bottom - top; }
};
struct Pose {
    double scale, x, y;
    double crop_left, crop_top, crop_right, crop_bottom;
};
struct WindowFrame {
    Rect bounds;
    double alpha, depth, radius;
};

// No Android types or clock state: the same time/sample gives the same frame.
double window_curve(double time);
double bezier_curve(double time, double x1, double y1, double x2, double y2);
double reveal_curve(double value, double begin, double end);
double settle_curve(double time, double initial_speed);
Rect between(Rect from, Rect to, double progress, bool arc = false);
Rect follow_finger(Rect source, double progress, double horizontal);
Rect overview_card(Rect viewport, Rect source);
Pose cover(double source_width, double source_height, Rect frame);
WindowFrame window_frame(Rect source, Rect icon, bool opening, double time);
// In-place triples {value, velocity, target}; retargeting changes only target.
// Analytic critically damped samples, independent of the frame rate.
void spring_step(std::span<double> state, double seconds, double frequency);
double settlement_millis(double remaining, double speed);
double quadratic_curve(double time);
// Finite ease-out closure, with optional endpoint-flat momentum correction at retarget.
void quadratic_frame(std::span<const double> initial, double seconds, double duration,
                     bool carry_velocity, std::span<double> output);

// Blend a braking pose (start, velocity, stop) into a live target sample in place.
// The first and last derivatives match the outgoing and incoming motion respectively.
void overlap_frame(std::span<const double> brake, double seconds, double duration,
                   std::span<double> frame);

// Bounded numerical braking anchors {value, velocity, stop}, sampled without allocation.
void brake_frame(std::span<const double> anchor, double seconds, double duration,
                 std::span<double> output);

enum class Destination { drag = 0, home = 1, overview = 2, cancel = 3 };
// Per task: source[4], settlement start[4], destination[4].
// Output: bounds[4], alpha, radius per task; then depth and panel progress.
// Caller owns buffers; no heap allocation, Android objects or native handles.
void recents_frame(std::span<const float> geometry, double progress, Destination destination,
                   int selected, double horizontal, double start_depth, double start_panel,
                   std::span<float> output);

struct IconMorphSpec { double full, icon, from; bool opening; double alpha, radius; };
struct IconMorphSample { double alpha, radius; };
IconMorphSample icon_morph(IconMorphSpec spec, double size);
// {strength, inherited strength, initial remaining size/depth, previous destination, layer}
// Caller-owned numeric state; no Android objects/handles, no allocation per frame.
void backdrop_frame(std::span<double> state, int destination, double depth, double size,
                    double icon_size, bool window, bool opening, bool joined);
}
