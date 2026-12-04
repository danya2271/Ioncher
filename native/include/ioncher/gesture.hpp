#pragma once
#include <array>
#include <cstdint>
#include "ioncher/motion.hpp"

namespace ioncher {
// Value state, not a pointer/registry handle. JNI shares the same bounded layout
// with the Java fallback, so a linkage failure can continue an in-flight gesture.
using GestureState = std::array<double, 15>;
void gesture_begin(GestureState& state, double x, double y, std::int64_t time,
                   double display_height, double slop);
void gesture_move(GestureState& state, double x, double y, std::int64_t time);
Destination gesture_end(GestureState& state, double x, double y, std::int64_t time, bool cancelled);
}
