#include "ioncher/spring.hpp"
#include <cmath>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <cstdlib>

static void check(bool condition, const char* message) {
    if (!condition) { std::cerr << message << '\n'; std::exit(1); }
}
int main() {
    // The UI default must not visibly bounce past a page/sheet endpoint.
    for (double hz : {60.0, 90.0, 120.0}) {
        ioncher::Spring spring;
        spring.target(1.0);
        double previous = 0;
        for (int i = 0; i < hz; ++i) {
            const double value = spring.step(1.0 / hz);
            check(value >= previous && value <= 1.0, "UI default bounced past its endpoint");
            previous = value;
        }
        check(spring.settled(), "UI default took over one second to settle");
    }
    for (double damping : {0.65, 1.0, 1.4}) {
        ioncher::Spring a(5.5, damping), b(5.5, damping);
        a.target(1.0); b.target(1.0);
        for (int i = 0; i < 12; ++i) a.step(1.0 / 120.0);
        for (int i = 0; i < 6; ++i) b.step(1.0 / 60.0);
        check(std::abs(a.value() - b.value()) < 1e-9, "Refresh-rate dependence");
        check(std::abs(a.velocity() - b.velocity()) < 1e-8, "Velocity dependence");
        const auto velocity = a.velocity();
        a.target(-1.0);
        check(a.velocity() == velocity, "Retarget lost momentum");
        for (int i = 0; i < 600; ++i) a.step(1.0 / 120.0);
        check(a.settled() && a.value() == -1.0, "Spring did not settle");
        const auto value = a.value();
        a.step(-1.0); a.step(std::numeric_limits<double>::quiet_NaN());
        a.target(std::numeric_limits<double>::infinity());
        check(a.value() == value, "Non-finite input corrupted spring");
        b.step(1000.0);
        check(b.settled(), "Resume after long pause failed");
    }
    try {
        ioncher::Spring invalid(-1.0);
        check(false, "Invalid configuration accepted");
    } catch (const std::invalid_argument&) {}
    std::cout << "Physics: refresh rates, interruption, damping, pause, invalid input OK\n";
}
