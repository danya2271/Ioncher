#include "ioncher/quickstep_handoff.hpp"
#include <cstdlib>
#include <iostream>
#include <limits>
#include <stdexcept>

using namespace ioncher;
using E = HandoffEvent;
using A = HandoffAction;
using P = HandoffPhase;
static void check(bool ok, const char* message) {
    if (!ok) { std::cerr << message << '\n'; std::exit(1); }
}
static HandoffRequirements ready() { return {true, true, true, true, true, true}; }
static std::uint64_t activate(QuickstepHandoff& gate, std::int64_t time) {
    auto request = gate.advance(E::request, 0, time, ready());
    check(request.action == A::stop_stock && !gate.owns_input(), "Claimed before stock teardown");
    auto generation = request.generation;
    check(gate.advance(E::stock_monitor_released, generation, time + 1).action == A::start_client,
          "No client start after teardown");
    check(!gate.owns_input(), "Claimed before client readiness");
    gate.advance(E::client_ready, generation, time + 2);
    check(gate.owns_input(), "Valid client never became active");
    return generation;
}
int main() {
    // Missing any proof must leave stock alone, including unknown Android/OEM contracts.
    for (int missing = 0; missing < 6; ++missing) {
        QuickstepHandoff gate;
        auto r = ready();
        switch (missing) {
        case 0: r.client_authenticated = false; break;
        case 1: r.home_selected = false; break;
        case 2: r.gesture_navigation = false; break;
        case 3: r.version_contract = false; break;
        case 4: r.stock_disposal_ack = false; break;
        case 5: r.watchdog_installed = false; break;
        }
        check(gate.advance(E::request, 0, 100, r).action == A::none &&
              gate.phase() == P::stock, "Missing preflight proof stopped stock");
    }
    QuickstepHandoff gate;
    auto gen = activate(gate, 100);
    check(gate.advance(E::request, 0, 110, ready()).action == A::none, "Duplicate start");
    check(gate.advance(E::rollback, gen, 120).action == A::drain_client &&
          !gate.owns_input(), "Death retained input");
    check(gate.advance(E::client_monitor_released, gen, 121).action == A::none,
          "Disposed before Shell drain");
    check(gate.advance(E::session_drained, gen, 122).action == A::dispose_client,
          "Drain did not dispose monitor");
    check(gate.advance(E::stock_ready, gen, 123).action == A::none, "Premature stock ack");
    check(gate.advance(E::client_monitor_released, gen, 124).action == A::restore_stock,
          "Stock restored before monitor disposal");
    gate.advance(E::stock_ready, gen, 125);
    check(gate.phase() == P::stock, "Rollback never returned stock");
    auto next = activate(gate, 200);
    check(next > gen, "Generation reused");
    check(gate.advance(E::rollback, gen, 999999).action == A::none && gate.owns_input(),
          "Stale death stole new input or clock");
    check(gate.advance(E::rollback, next, 201).action == A::none && gate.owns_input(),
          "Out-of-order event changed owner");
    check(gate.advance(E::rollback, next, 210).action == A::drain_client,
          "Stale callback advanced clock");
    check(gate.advance(E::tick, next, 1710).action == A::block_recovery &&
          gate.phase() == P::recovery_blocked, "Unconfirmed drain restored stock");
    gate.advance(E::session_drained, next, 1720);
    check(gate.phase() == P::recovery_blocked && !gate.owns_input(), "Late ack revived owner");
    {
        QuickstepHandoff refused;
        auto g = refused.advance(E::request, 0, 100, ready()).generation;
        refused.advance(E::stock_retained, g, 110);
        check(refused.phase() == P::stock && !refused.owns_input(), "Refused teardown lost stock");
        check(refused.advance(E::stock_monitor_released, g, 111).action == A::none,
              "Late release after refusal acquired client input");
    }
    {
        QuickstepHandoff pending;
        auto g = pending.advance(E::request, 0, 100, ready()).generation;
        pending.advance(E::rollback, g, 110);
        check(pending.advance(E::stock_monitor_released, g, 120).action == A::restore_stock,
              "Cancelled teardown still started client");
    }
    {
        QuickstepHandoff pending;
        auto g = pending.advance(E::request, 0, 100, ready()).generation;
        check(pending.advance(E::stock_monitor_released, g, 1600).action == A::block_recovery,
              "Timeout ack started competing monitor");
    }
    {
        QuickstepHandoff pending;
        auto g = pending.advance(E::request, 0, 100, ready()).generation;
        pending.advance(E::stock_monitor_released, g, 110);
        check(pending.advance(E::client_ready, g, 1610).action == A::drain_client,
              "Late ready became active");
        pending.advance(E::session_drained, g, 1611);
        check(pending.advance(E::tick, g, 3111).action == A::block_recovery,
              "Disposal timeout restored stock");
    }
    for (auto bad : {-1LL, std::numeric_limits<long long>::max()}) {
        try { QuickstepHandoff invalid; invalid.advance(E::request, 0, bad, ready());
              check(false, "Invalid clock accepted"); }
        catch (const std::invalid_argument&) {}
    }
    std::cout << "Quickstep handoff: proofs, single owner, death, rollback, stale callbacks, timeouts OK\n";
}
