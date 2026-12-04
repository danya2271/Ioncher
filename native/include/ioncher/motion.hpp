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

enum class Destination { drag = 0, home = 1, overview = 2, cancel = 3 };
// Per task: source[4], settlement start[4], destination[4].
// Output: bounds[4], alpha, radius per task; then depth and panel progress.
// Caller owns buffers; no heap allocation, Android objects or native handles.
void recents_frame(std::span<const float> geometry, double progress, Destination destination,
                   int selected, double horizontal, double start_depth, double start_panel,
                   std::span<float> output);
}
