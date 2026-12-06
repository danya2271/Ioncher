#include "ioncher/quickstep_handoff.hpp"
#include <jni.h>
#include <map>
#include <mutex>
#include <limits>
#include <stdexcept>

namespace {
std::mutex lock;
std::map<jlong, ioncher::QuickstepHandoff> gates;
jlong next_id = 0;
void fail(JNIEnv* env, const char* message) {
    jclass type = env->FindClass("java/lang/IllegalStateException");
    if (type) env->ThrowNew(type, message);
}
}
extern "C" JNIEXPORT jlong JNICALL
Java_dev_ioncher_bridge_QuickstepHandoff_create(JNIEnv* env, jclass) {
    std::lock_guard guard(lock);
    if (gates.size() >= 64 || next_id == std::numeric_limits<jlong>::max()) {
        fail(env, "Quickstep policy capacity exhausted"); return 0;
    }
    try { gates.try_emplace(++next_id); return next_id; }
    catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_QuickstepHandoff_destroy(JNIEnv*, jclass, jlong id) {
    std::lock_guard guard(lock);
    gates.erase(id);
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_QuickstepHandoff_step(JNIEnv* env, jclass, jlong id,
        jint event, jlong generation, jlong uptime, jint proofs, jlongArray output) {
    std::lock_guard guard(lock);
    const auto entry = gates.find(id);
    if (entry == gates.end() || event < 0 || event > 8 || generation < 0 || proofs < 0 ||
        proofs > 63 || !output || env->GetArrayLength(output) != 3) {
        fail(env, "Invalid Quickstep policy request"); return;
    }
    try {
        const auto effect = entry->second.advance(static_cast<ioncher::HandoffEvent>(event),
            static_cast<std::uint64_t>(generation), uptime,
            {(proofs & 1) != 0, (proofs & 2) != 0, (proofs & 4) != 0,
             (proofs & 8) != 0, (proofs & 16) != 0, (proofs & 32) != 0});
        const jlong values[] = {static_cast<jlong>(effect.action),
            static_cast<jlong>(entry->second.phase()), static_cast<jlong>(entry->second.generation())};
        env->SetLongArrayRegion(output, 0, 3, values);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
