#pragma once
#include <array>
#include <cstdint>

namespace ioncher {
// Value state only: x/y origin, previous x/time, dx, velocity, width, slop,
// direction, pressed, last sample time. No Android handles or allocations.
using NavigationState = std::array<double, 11>;
enum class NavigationDirection { pending = 0, vertical = 1, horizontal = 2, rejected = 3 };
void navigation_begin(NavigationState& state, double x, double y, std::int64_t time,
                      double width, double slop);
NavigationDirection navigation_move(NavigationState& state, double x, double y, std::int64_t time);
// +1 selects the older task, -1 selects the newer task, 0 cancels.
int navigation_end(NavigationState& state, double x, double y, std::int64_t time, bool cancelled);
}
