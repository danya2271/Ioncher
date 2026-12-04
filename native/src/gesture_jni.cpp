#include "ioncher/gesture.hpp"
#include <jni.h>
#include <exception>

namespace {
void fail(JNIEnv* env, const char* message) {
    jclass type = env->FindClass("java/lang/IllegalArgumentException");
    if (type) env->ThrowNew(type, message);
}
bool read(JNIEnv* env, jdoubleArray input, ioncher::GestureState& state) {
    if (!input || env->GetArrayLength(input) != static_cast<jsize>(state.size())) {
        fail(env, "Invalid gesture state array"); return false;
    }
    env->GetDoubleArrayRegion(input, 0, static_cast<jsize>(state.size()), state.data());
    return !env->ExceptionCheck();
}
void write(JNIEnv* env, jdoubleArray output, const ioncher::GestureState& state) {
    env->SetDoubleArrayRegion(output, 0, static_cast<jsize>(state.size()), state.data());
}
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeGestureBegin(JNIEnv* env, jclass, jdoubleArray input,
        jfloat x, jfloat y, jlong time, jfloat height, jfloat slop) {
    ioncher::GestureState state{};
    if (!input || env->GetArrayLength(input) != static_cast<jsize>(state.size())) {
        fail(env, "Invalid gesture state array"); return;
    }
    try {
        ioncher::gesture_begin(state, x, y, time, height, slop);
        write(env, input, state);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeGestureMove(JNIEnv* env, jclass, jdoubleArray input,
        jfloat x, jfloat y, jlong time) {
    ioncher::GestureState state{};
    if (!read(env, input, state)) return;
    try {
        ioncher::gesture_move(state, x, y, time);
        write(env, input, state);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT jint JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeGestureEnd(JNIEnv* env, jclass, jdoubleArray input,
        jfloat x, jfloat y, jlong time, jboolean cancelled) {
    ioncher::GestureState state{};
    if (!read(env, input, state)) return static_cast<jint>(ioncher::Destination::cancel);
    try {
        const auto destination = ioncher::gesture_end(state, x, y, time, cancelled);
        write(env, input, state);
        return static_cast<jint>(destination);
    } catch (const std::exception& error) {
        fail(env, error.what()); return static_cast<jint>(ioncher::Destination::cancel);
    }
}
