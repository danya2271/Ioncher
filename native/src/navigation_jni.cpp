#include "ioncher/navigation.hpp"
#include <jni.h>
#include <exception>

namespace {
void fail(JNIEnv* env, const char* text) {
    jclass type = env->FindClass("java/lang/IllegalArgumentException");
    if (type) env->ThrowNew(type, text);
}
bool read(JNIEnv* env, jdoubleArray input, ioncher::NavigationState& state) {
    if (!input || env->GetArrayLength(input) != static_cast<jsize>(state.size())) {
        fail(env, "Invalid navigation state length"); return false;
    }
    env->GetDoubleArrayRegion(input, 0, static_cast<jsize>(state.size()), state.data());
    return !env->ExceptionCheck();
}
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NavigationGesture_beginNative(JNIEnv* env, jclass, jdoubleArray input,
        jfloat x, jfloat y, jlong time, jfloat width, jfloat slop) {
    ioncher::NavigationState state{};
    if (!input || env->GetArrayLength(input) != static_cast<jsize>(state.size())) {
        fail(env, "Invalid navigation state length"); return;
    }
    try {
        ioncher::navigation_begin(state, x, y, time, width, slop);
        env->SetDoubleArrayRegion(input, 0, state.size(), state.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_ioncher_bridge_NavigationGesture_updateNative(JNIEnv* env, jclass, jdoubleArray input,
        jfloat x, jfloat y, jlong time, jboolean terminal, jboolean cancelled) {
    ioncher::NavigationState state{};
    if (!read(env, input, state)) return 0;
    try {
        const int result = terminal ? ioncher::navigation_end(state, x, y, time, cancelled)
            : static_cast<int>(ioncher::navigation_move(state, x, y, time));
        env->SetDoubleArrayRegion(input, 0, state.size(), state.data());
        return result;
    } catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
