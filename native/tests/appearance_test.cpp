#include "ioncher/motion.hpp"
#include <array>
#include <algorithm>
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
// Exercise the applied region opacity, not just the intermediate strength.
static void smooth_close() {
    for (double hz : {60., 90., 120.}) for (double duration : {.14, .26})
    for (double start : {1080., 800., 360., 141.}) for (double speed : {0., 2., 3.}) {
        const double icon = 140, gap = start-icon;
        const std::array<double, 3> initial{start, -speed*gap/duration, icon};
        std::array<double, 3> pose{};
        std::array<double, 5> state{0, 0, 0, -1, 1};
        ioncher::backdrop_frame(state,1,1,start,icon,true,false,true);
        double previous = 1, time = 0;
        while (time < duration) {
            time = std::min(duration, time+1/hz);
            ioncher::quadratic_frame(initial,time,duration,true,pose);
            ioncher::backdrop_frame(state,1,0,pose[0],icon,true,false,true);
            const double opacity = ioncher::reveal_curve(state[0],0,1);
            check(opacity>=0 && opacity<=previous, "Applied blur fade is not monotonic");
            check(previous-opacity < .25*60/hz, "Blur fade concentrated into too few frames");
            previous = opacity;
        }
        check(previous==0, "Closing endpoint retained blur");
        state = {0, 0, 0, -1, 1};
        ioncher::backdrop_frame(state,1,1,start,icon,true,false,true);
        ioncher::quadratic_frame(initial,duration/2,duration,true,pose);
        ioncher::backdrop_frame(state,1,0,pose[0],icon,true,false,true);
        const double midpoint = ioncher::reveal_curve(state[0],0,1);
        check(midpoint>.25 && midpoint<.81, "Blur did not fade through the middle of closing");
    }
    // Baseline quadratic close should yield one temporal smoothstep, not nested late fades.
    std::array<double, 5> state{0, 0, 0, -1, 1};
    ioncher::backdrop_frame(state,1,1,1080,140,true,false,true);
    for (int i=0; i<=100; ++i) {
        const double t=i/100., remaining=1-t;
        ioncher::backdrop_frame(state,1,0,140+940*remaining*remaining,140,true,false,true);
        check(std::abs(ioncher::reveal_curve(state[0],0,1)-ioncher::reveal_curve(remaining,0,1))<1e-12,
              "Quadratic close opacity is not the broad smoothstep");
    }
}
// Window and gesture backdrop clocks sample the same native curve once per frame.
static void ease_out_backdrop() {
    for (int hz : {60, 90, 120}) for (double duration : {.14, .26, .38}) {
        double previous = 0;
        for (int i = 0; i <= std::ceil(duration * hz); ++i) {
            const double t = std::min(1., i / (duration * hz));
            const double opening = ioncher::quadratic_curve(t);
            const double closing = 1 - opening;
            check(std::abs(opening + closing - 1) < 1e-12, "Zoom/blur amplitudes lost the same normalized clock");
            check(opening >= previous && opening - previous <= 2 / (duration * hz), "Backdrop jumped");
            if (t < 1) check(opening < 1 && closing > 0, "Backdrop reached its endpoint early");
            previous = opening;
        }
        check(previous == 1, "Opening missed its endpoint");
    }
    check(ioncher::quadratic_curve(.5) == .75, "Backdrop is not front-loaded");
    check(ioncher::quadratic_curve(.99) > .999 && ioncher::quadratic_curve(.99) < 1,
          "Backdrop must brake without plateauing before completion");
}
int main() {
    smooth_close();
    ease_out_backdrop();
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
    check(state[0]>inherited*.5 && state[0]<inherited, "Blur did not fade across the remaining close");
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
    check(state[0]>0 && state[0]<.8,"Reversed window did not fade inherited blur");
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
