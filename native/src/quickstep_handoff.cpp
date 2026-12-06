#include "ioncher/quickstep_handoff.hpp"
#include <limits>
#include <stdexcept>

namespace ioncher {
QuickstepHandoff::QuickstepHandoff(std::int64_t timeout_ms) : timeout_ms_(timeout_ms) {
    if (timeout_ms < 100 || timeout_ms > 15000)
        throw std::invalid_argument("Invalid Quickstep handoff timeout");
}
HandoffEffect QuickstepHandoff::enter(HandoffPhase phase, HandoffAction action, std::int64_t now) {
    phase_ = phase;
    deadline_ = phase == HandoffPhase::stock || phase == HandoffPhase::active ||
        phase == HandoffPhase::recovery_blocked ? 0 : now + timeout_ms_;
    return {action, generation_};
}
HandoffEffect QuickstepHandoff::advance(HandoffEvent event, std::uint64_t generation,
                                      std::int64_t now, HandoffRequirements r) {
    if (now < 0 || now > std::numeric_limits<std::int64_t>::max() - timeout_ms_ ||
        static_cast<unsigned>(event) > static_cast<unsigned>(HandoffEvent::stock_retained))
        throw std::invalid_argument("Invalid Quickstep handoff event/time");
    if (now < last_time_) return {}; // Out-of-order callbacks cannot revive ownership.
    // Stale generations must not advance the clock or acknowledge a new monitor.
    if (event != HandoffEvent::request && generation != generation_) return {};
    last_time_ = now;
    if (event == HandoffEvent::stock_retained && phase_ == HandoffPhase::stopping_stock)
        return enter(HandoffPhase::stock, HandoffAction::none, now);
    if (event == HandoffEvent::request) {
        if (phase_ != HandoffPhase::stock || !r.client_authenticated || !r.home_selected ||
            !r.gesture_navigation || !r.version_contract || !r.stock_disposal_ack ||
            !r.watchdog_installed) return {};
        if (generation_ == std::numeric_limits<std::uint64_t>::max())
            throw std::overflow_error("Quickstep generation exhausted");
        ++generation_;
        abort_requested_ = false;
        return enter(HandoffPhase::stopping_stock, HandoffAction::stop_stock, now);
    }
    if (deadline_ != 0 && now >= deadline_) {
        // A late stop/dispose/drain ack is not proof of timely completion. Do not
        // create a second monitor or restore stock while our monitor may survive.
        if (phase_ == HandoffPhase::stopping_stock || phase_ == HandoffPhase::restoring_stock ||
            phase_ == HandoffPhase::draining_client || phase_ == HandoffPhase::disposing_client)
            return enter(HandoffPhase::recovery_blocked, HandoffAction::block_recovery, now);
        if (phase_ == HandoffPhase::starting_client)
            return enter(HandoffPhase::draining_client, HandoffAction::drain_client, now);
    }
    if (event == HandoffEvent::rollback) {
        if (phase_ == HandoffPhase::active || phase_ == HandoffPhase::starting_client)
            return enter(HandoffPhase::draining_client, HandoffAction::drain_client, now);
        // Cancellation during stock teardown does NOT restore it without an ack.
        if (phase_ == HandoffPhase::stopping_stock)
            abort_requested_ = true;
        return {};
    }
    switch (phase_) {
    case HandoffPhase::stopping_stock:
        if (event == HandoffEvent::stock_monitor_released)
            return abort_requested_
                ? enter(HandoffPhase::restoring_stock, HandoffAction::restore_stock, now)
                : enter(HandoffPhase::starting_client, HandoffAction::start_client, now);
        break;
    case HandoffPhase::starting_client:
        if (event == HandoffEvent::client_ready)
            return enter(HandoffPhase::active, HandoffAction::none, now);
        break;
    case HandoffPhase::draining_client:
        if (event == HandoffEvent::session_drained)
            return enter(HandoffPhase::disposing_client, HandoffAction::dispose_client, now);
        break;
    case HandoffPhase::disposing_client:
        if (event == HandoffEvent::client_monitor_released)
            return enter(HandoffPhase::restoring_stock, HandoffAction::restore_stock, now);
        break;
    case HandoffPhase::restoring_stock:
        if (event == HandoffEvent::stock_ready)
            return enter(HandoffPhase::stock, HandoffAction::none, now);
        break;
    default: break;
    }
    return {};
}
}
