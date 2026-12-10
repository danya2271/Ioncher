#include "ioncher/motion.hpp"
#include <array>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>

static void check(bool condition, const char* message) {
    if (!condition) { std::cerr << message << '\n'; std::exit(1); }
}
template <class F> static void rejects(F action) {
    try { action(); check(false, "Malformed appearance input accepted"); }
    catch (const std::invalid_argument&) {}
}
int main() {
    for (double icon : {1., 48., 140., 200.}) {
        const ioncher::IconMorphSpec closing{1080, icon, 1080, false, 1, 0};
        double previous_alpha = 1;
        for (int i = 0; i <= 1000; ++i) {
            const double size = 1080 + (icon-1080)*i/1000;
            const auto sample = ioncher::icon_morph(closing, size);
            check(sample.alpha >= 0 && sample.alpha <= previous_alpha, "Close alpha not monotonic");
            check(sample.radius >= 0 && sample.radius <= std::min(4096., size/2), "Corner radius not bounded");
            if (size >= icon*2.4) check(sample.alpha == 1, "App faded before near-icon interval");
            const ioncher::IconMorphSpec reopening{1080, icon, size, true, sample.alpha, sample.radius};
            const auto reversed = ioncher::icon_morph(reopening, size);
            check(reversed.alpha == sample.alpha && reversed.radius == sample.radius, "Reversal jumped");
            const auto opened = ioncher::icon_morph(reopening, 1080);
            check(opened.alpha == 1 && opened.radius == 0, "Opening endpoint changed");
            previous_alpha = sample.alpha;
        }
        const auto end = ioncher::icon_morph(closing, icon);
        check(end.alpha == 0 && end.radius == icon*static_cast<double>(.22f), "Icon endpoint changed");
    }
    std::array<double, 5> state{0, 0, 0, -1, 1};
    ioncher::backdrop_frame(state, 0, .15, 950, 140, false, false, false);
    check(std::abs(state[0]-1)<1e-12 && state[4]==1, "Short gesture did not blur HOME");
    ioncher::backdrop_frame(state, 1, .15, 950, 140, false, false, false);
    const double inherited = state[0];
    ioncher::backdrop_frame(state, 1, 0, 600, 140, false, false, false);
    check(state[0]==inherited, "HOME depth erased blur too early");
    for (int size = 600; size >= 140; --size) {
        const double before = state[0];
        ioncher::backdrop_frame(state, 1, 0, size, 140, false, false, false);
        check(state[0]>=0 && state[0]<=before, "Blur fade is not monotonic");
    }
    check(state[0]==0, "Endpoint left HOME blurred");
    for (int destination = 0; destination <= 3; ++destination) for (bool joined : {false,true}) {
        state = {0, 0, 0, -1, 1};
        ioncher::backdrop_frame(state,destination,.3,1000,140,false,false,joined);
        check(state[4]==((destination>=2 && !joined)?-1:1), "Overview cards would be blurred");
    }
    state = {0, 0, 0, -1, 1};
    ioncher::backdrop_frame(state,3,.8,1000,140,true,true,true);
    check(state[0]==.8,"Working window opening blur changed");
    ioncher::backdrop_frame(state,1,.8,1000,140,true,false,true);
    ioncher::backdrop_frame(state,1,0,600,140,true,false,true);
    check(state[0]==.8,"Reversed window lost inherited blur");
    ioncher::backdrop_frame(state,1,0,140,140,true,false,true);
    check(state[0]==0,"Window left HOME blurred");
    state = {0, 0, 0, -1, 1};
    ioncher::backdrop_frame(state,1,.4,800,140,false,false,false);
    ioncher::backdrop_frame(state,1,.05,280,140,false,false,false);
    const double caught = state[0];
    ioncher::backdrop_frame(state,0,.05,280,140,false,false,false);
    check(state[0]==caught,"Re-catch lost the presented blur");
    ioncher::backdrop_frame(state,0,.08,300,140,false,false,false);
    check(state[0]>=caught,"Re-caught drag lost blur");
    const double reversed = state[0];
    ioncher::backdrop_frame(state,3,.08,300,140,true,true,true);
    check(state[0]==reversed,"Reopening lost inherited blur");
    ioncher::backdrop_frame(state,3,1,1080,140,true,true,true);
    check(state[0]==1,"Reopening missed full blur endpoint");
    const double nan = std::numeric_limits<double>::quiet_NaN();
    rejects([&]{ioncher::icon_morph({1080,140,1080,false,1,0},nan);});
    rejects([]{ioncher::icon_morph({1080,0,1080,false,1,0},140);});
    rejects([]{ioncher::icon_morph({1080,140,1080,false,2,0},140);});
    const auto untouched = state;
    rejects([&]{ioncher::backdrop_frame(state,4,0,600,140,false,false,false);});
    rejects([&]{ioncher::backdrop_frame(state,0,nan,600,140,false,false,false);});
    rejects([&]{ioncher::backdrop_frame(state,0,0,600,0,false,false,false);});
    rejects([&]{ioncher::backdrop_frame(std::span<double>(state.data(),4),0,0,600,140,false,false,false);});
    check(state==untouched,"Rejected backdrop input partially wrote state");
    state[3]=1.5;
    rejects([&]{ioncher::backdrop_frame(state,0,0,600,140,false,false,false);});
}
