#include "ioncher/spring.hpp"
#include <jni.h>
#include <cstdint>

namespace {
ioncher::Spring* spring(jlong handle) {
    return reinterpret_cast<ioncher::Spring*>(static_cast<intptr_t>(handle));
}
}
extern "C" JNIEXPORT jlong JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_create(JNIEnv*, jobject) {
    return static_cast<jlong>(reinterpret_cast<intptr_t>(new ioncher::Spring()));
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_reset(JNIEnv*, jobject, jlong h, jdouble x, jdouble velocity) {
    if (h) spring(h)->reset(x, velocity);
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_target(JNIEnv*, jobject, jlong h, jdouble x) {
    if (h) spring(h)->target(x);
}
extern "C" JNIEXPORT jdouble JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_step(JNIEnv*, jobject, jlong h, jdouble dt) {
    return h ? spring(h)->step(dt) : 0.0;
}
extern "C" JNIEXPORT jboolean JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_settled(JNIEnv*, jobject, jlong h) {
    return !h || spring(h)->settled();
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_launcher_motion_NativeSpring_destroy(JNIEnv*, jobject, jlong h) {
    delete spring(h);
}
