#include "ioncher/navigation.hpp"
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>
using namespace ioncher;
static void check(bool value, const char* text) {
    if (!value) { std::cerr << text << '\n'; std::exit(1); }
}
int main() {
    NavigationState s{};
    navigation_begin(s, 500, 1910, 100, 1080, 20);
    check(navigation_move(s, 505, 1906, 110) == NavigationDirection::pending, "Tap exceeded slop");
    check(navigation_move(s, 500, 1850, 130) == NavigationDirection::vertical, "Vertical not recognized");
    check(navigation_move(s, 800, 1850, 160) == NavigationDirection::vertical, "Direction changed after lock");
    check(navigation_end(s, 850, 1850, 170, false) == 0, "Vertical committed switch");
    for (int sign : {-1, 1}) {
        navigation_begin(s, 500, 1910, 100, 1080, 20);
        navigation_move(s, 500 + sign * 50, 1908, 130);
        check(navigation_move(s, 500 + sign * 250, 1900, 300) == NavigationDirection::horizontal, "No horizontal lock");
        check(navigation_end(s, 500 + sign * 250, 1900, 500, false) == sign, "Stationary long switch failed");
        check(navigation_end(s, 500 + sign * 250, 1900, 501, false) == 0, "Double release");
    }
    navigation_begin(s, 500, 1910, 100, 1080, 20);
    navigation_move(s, 700, 1910, 250);
    navigation_move(s, 660, 1910, 270);
    check(navigation_end(s, 600, 1910, 290, false) == 0, "Reversal committed switch");
    navigation_begin(s, 500, 1910, 100, 1080, 20);
    navigation_move(s, 550, 1910, 125);
    check(navigation_end(s, 560, 1910, 135, false) == 1, "Short fast fling rejected");
    navigation_begin(s, 500, 1910, 100, 1080, 20);
    navigation_move(s, 550, 1910, 125);
    check(navigation_end(s, 550, 1910, 400, false) == 0, "Stale velocity committed");
    for (bool cancel : {false, true}) {
        navigation_begin(s, 500, 1910, 100, 1080, 20);
        navigation_move(s, 800, 1910, 200);
        check(navigation_end(s, 800, 1910, cancel ? 210 : 150, cancel) == 0, "Cancel or stale input committed");
    }
    navigation_begin(s, 500, 1910, 100, 1080, 20);
    check(navigation_move(s, 540, 1870, 120) == NavigationDirection::rejected, "Diagonal falsely captured");
    for (double bad : {0.0, -1.0, std::numeric_limits<double>::infinity()}) {
        try { navigation_begin(s, 0, 0, 100, bad, 20); check(false, "Invalid geometry accepted"); }
        catch (const std::invalid_argument&) {}
    }
    std::cout << "Navigation: direction lock, both switch directions, fling, pause, reverse, cancel OK\n";
}
