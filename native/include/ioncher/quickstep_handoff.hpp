#pragma once
#include <cstdint>

namespace ioncher {
// Policy only. Android owns Binder, monitor disposal and Shell completion. A ROM
// adapter must acknowledge those operations, not infer them from service binding.
enum class HandoffPhase {
    stock, stopping_stock, starting_client, active, draining_client,
    disposing_client, restoring_stock, recovery_blocked
};
enum class HandoffEvent {
    request, stock_monitor_released, client_ready, rollback, session_drained,
    client_monitor_released, stock_ready, tick, stock_retained
};
enum class HandoffAction {
    none, stop_stock, start_client, drain_client, dispose_client,
    restore_stock, block_recovery
};
struct HandoffRequirements {
    bool client_authenticated{};
    bool home_selected{};
    bool gesture_navigation{};
    bool version_contract{};
    bool stock_disposal_ack{};
    bool watchdog_installed{};
};
struct HandoffEffect {
    HandoffAction action{HandoffAction::none};
    std::uint64_t generation{};
};

class QuickstepHandoff {
public:
    explicit QuickstepHandoff(std::int64_t timeout_ms = 1500);
    HandoffEffect advance(HandoffEvent event, std::uint64_t generation,
                          std::int64_t uptime_ms, HandoffRequirements requirements = {});
    HandoffPhase phase() const { return phase_; }
    std::uint64_t generation() const { return generation_; }
    bool owns_input() const { return phase_ == HandoffPhase::active; }
private:
    HandoffEffect enter(HandoffPhase phase, HandoffAction action, std::int64_t now);
    HandoffPhase phase_{HandoffPhase::stock};
    std::uint64_t generation_{};
    std::int64_t timeout_ms_;
    std::int64_t deadline_{};
    std::int64_t last_time_{};
    bool abort_requested_{};
};
}
