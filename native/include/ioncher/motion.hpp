#pragma once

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
double settle_curve(double time, double initial_speed);
Rect between(Rect from, Rect to, double progress);
Rect follow_finger(Rect source, double progress, double horizontal);
Pose cover(double source_width, double source_height, Rect frame);
WindowFrame window_frame(Rect source, Rect icon, bool opening, double time);
}
