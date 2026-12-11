#include "ioncher/motion.hpp"
#include <jni.h>
#include <exception>
#include <array>

namespace {
void fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), message);
}
}
extern "C" JNIEXPORT jlong JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeSettlementMillis(JNIEnv* env, jclass, jfloat remaining, jfloat speed) {
    try { return static_cast<jlong>(ioncher::settlement_millis(remaining, speed)); }
    catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeQuadraticFrame(JNIEnv* env, jclass, jdoubleArray initial,
        jdouble seconds, jdouble duration, jboolean carry_velocity, jdoubleArray output) {
    if (!initial || !output || env->GetArrayLength(initial) < 3 || env->GetArrayLength(initial) > 24 ||
        env->GetArrayLength(initial) % 3 || env->GetArrayLength(output) != env->GetArrayLength(initial)) {
        fail(env, "Invalid quadratic state"); return;
    }
    std::array<jdouble, 24> values{}, result{};
    const auto count = env->GetArrayLength(initial);
    env->GetDoubleArrayRegion(initial, 0, count, values.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::quadratic_frame(std::span<const double>(values.data(), count), seconds, duration,
            carry_velocity, std::span<double>(result.data(), count));
        env->SetDoubleArrayRegion(output, 0, count, result.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeOverlapFrame(JNIEnv* env, jclass, jdoubleArray brake,
        jdouble seconds, jdouble duration, jdoubleArray frame) {
    if (!brake || !frame || env->GetArrayLength(brake) < 3 || env->GetArrayLength(brake) > 27 ||
        env->GetArrayLength(brake) % 3 || env->GetArrayLength(frame) != env->GetArrayLength(brake)) {
        fail(env, "Invalid motion overlap"); return;
    }
    std::array<jdouble, 27> anchor{}, sample{};
    const auto count = env->GetArrayLength(brake);
    env->GetDoubleArrayRegion(brake, 0, count, anchor.data());
    if (env->ExceptionCheck()) return;
    env->GetDoubleArrayRegion(frame, 0, count, sample.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::overlap_frame(std::span<const double>(anchor.data(), count), seconds, duration,
            std::span<double>(sample.data(), count));
        env->SetDoubleArrayRegion(frame, 0, count, sample.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeBrakeFrame(JNIEnv* env, jclass, jdoubleArray anchor,
        jdouble seconds, jdouble duration, jdoubleArray output) {
    if (!anchor || !output || env->GetArrayLength(anchor) < 3 || env->GetArrayLength(anchor) > 27 ||
        env->GetArrayLength(anchor) % 3 || env->GetArrayLength(output) != env->GetArrayLength(anchor)) {
        fail(env, "Invalid motion brake"); return;
    }
    std::array<jdouble, 27> initial{}, sample{};
    const auto count = env->GetArrayLength(anchor);
    env->GetDoubleArrayRegion(anchor, 0, count, initial.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::brake_frame(std::span<const double>(initial.data(), count), seconds, duration,
            std::span<double>(sample.data(), count));
        env->SetDoubleArrayRegion(output, 0, count, sample.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeSpringStep(JNIEnv* env, jclass, jdoubleArray state,
                                                     jdouble seconds, jdouble frequency) {
    if (!state || env->GetArrayLength(state) < 3 || env->GetArrayLength(state) > 24 ||
        env->GetArrayLength(state) % 3) { fail(env, "Invalid spring state"); return; }
    std::array<jdouble, 24> values{};
    const auto count = env->GetArrayLength(state);
    env->GetDoubleArrayRegion(state, 0, count, values.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::spring_step(std::span<double>(values.data(), count), seconds, frequency);
        env->SetDoubleArrayRegion(state, 0, count, values.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeWindow(JNIEnv* env, jclass, jfloatArray input,
                                          jboolean opening, jdouble time, jfloatArray output) {
    if (!input || !output || env->GetArrayLength(input) != 8 || env->GetArrayLength(output) != 7) {
        fail(env, "Invalid window frame arrays"); return;
    }
    jfloat values[8];
    env->GetFloatArrayRegion(input, 0, 8, values);
    if (env->ExceptionCheck()) return;
    try {
        const auto frame = ioncher::window_frame({values[0], values[1], values[2], values[3]},
            {values[4], values[5], values[6], values[7]}, opening, time);
        const jfloat result[] = {static_cast<float>(frame.bounds.left), static_cast<float>(frame.bounds.top),
            static_cast<float>(frame.bounds.right), static_cast<float>(frame.bounds.bottom),
            static_cast<float>(frame.alpha), static_cast<float>(frame.depth), static_cast<float>(frame.radius)};
        env->SetFloatArrayRegion(output, 0, 7, result);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativePose(JNIEnv* env, jclass, jfloat width, jfloat height,
                                         jfloat left, jfloat top, jfloat right, jfloat bottom,
                                         jfloatArray output) {
    if (!output || env->GetArrayLength(output) != 7) { fail(env, "Invalid pose array"); return; }
    try {
        const auto pose = ioncher::cover(width, height, {left, top, right, bottom});
        const jfloat result[] = {static_cast<float>(pose.scale), static_cast<float>(pose.x),
            static_cast<float>(pose.y), static_cast<float>(pose.crop_left), static_cast<float>(pose.crop_top),
            static_cast<float>(pose.crop_right), static_cast<float>(pose.crop_bottom)};
        env->SetFloatArrayRegion(output, 0, 7, result);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeRect(JNIEnv* env, jclass, jfloatArray input, jfloat progress,
                                        jboolean finger, jfloat horizontal, jfloatArray output) {
    if (!input || !output || env->GetArrayLength(input) != 8 || env->GetArrayLength(output) != 4) {
        fail(env, "Invalid rectangle arrays"); return;
    }
    jfloat values[8];
    env->GetFloatArrayRegion(input, 0, 8, values);
    if (env->ExceptionCheck()) return;
    try {
        const ioncher::Rect from{values[0], values[1], values[2], values[3]};
        const auto frame = finger ? ioncher::follow_finger(from, progress, horizontal) :
            ioncher::between(from, {values[4], values[5], values[6], values[7]}, progress);
        const jfloat result[] = {static_cast<float>(frame.left), static_cast<float>(frame.top),
            static_cast<float>(frame.right), static_cast<float>(frame.bottom)};
        env->SetFloatArrayRegion(output, 0, 4, result);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT jfloat JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeSettle(JNIEnv* env, jclass, jfloat time, jfloat speed) {
    try { return static_cast<jfloat>(ioncher::settle_curve(time, speed)); }
    catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
extern "C" JNIEXPORT jfloat JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeBezier(JNIEnv* env, jclass, jfloat time,
                                                jfloat x1, jfloat y1, jfloat x2, jfloat y2) {
    try { return static_cast<jfloat>(ioncher::bezier_curve(time, x1, y1, x2, y2)); }
    catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
extern "C" JNIEXPORT jfloat JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeReveal(JNIEnv* env, jclass, jfloat value, jfloat start, jfloat end) {
    try { return static_cast<jfloat>(ioncher::reveal_curve(value, start, end)); }
    catch (const std::exception& error) { fail(env, error.what()); return 0; }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeBetween(JNIEnv* env, jclass, jfloatArray input,
                                                 jfloat progress, jboolean arc, jfloatArray output) {
    if (!input || !output || env->GetArrayLength(input) != 8 || env->GetArrayLength(output) != 4) {
        fail(env, "Invalid interpolation arrays"); return;
    }
    jfloat values[8];
    env->GetFloatArrayRegion(input, 0, 8, values);
    if (env->ExceptionCheck()) return;
    try {
        const auto frame = ioncher::between({values[0], values[1], values[2], values[3]},
            {values[4], values[5], values[6], values[7]}, progress, arc);
        const jfloat result[] = {static_cast<float>(frame.left), static_cast<float>(frame.top),
            static_cast<float>(frame.right), static_cast<float>(frame.bottom)};
        env->SetFloatArrayRegion(output, 0, 4, result);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeOverview(JNIEnv* env, jclass, jfloatArray input, jfloatArray output) {
    if (!input || !output || env->GetArrayLength(input) != 8 || env->GetArrayLength(output) != 4) {
        fail(env, "Invalid overview arrays"); return;
    }
    jfloat values[8];
    env->GetFloatArrayRegion(input, 0, 8, values);
    if (env->ExceptionCheck()) return;
    try {
        const auto frame = ioncher::overview_card({values[0], values[1], values[2], values[3]},
            {values[4], values[5], values[6], values[7]});
        const jfloat result[] = {static_cast<float>(frame.left), static_cast<float>(frame.top),
            static_cast<float>(frame.right), static_cast<float>(frame.bottom)};
        env->SetFloatArrayRegion(output, 0, 4, result);
    } catch (const std::exception& error) { fail(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeRecentsFrame(JNIEnv* env, jclass, jfloatArray input,
        jint count, jfloat progress, jint destination, jint selected, jfloat horizontal,
        jfloat start_depth, jfloat start_panel, jfloatArray output) {
    if (!input || !output || count < 1 || count > 32 ||
        env->GetArrayLength(input) != count * 12 || env->GetArrayLength(output) != count * 6 + 2) {
        fail(env, "Invalid recents batch arrays"); return;
    }
    std::array<jfloat, 32 * 12> values{};
    std::array<jfloat, 32 * 6 + 2> result{};
    env->GetFloatArrayRegion(input, 0, count * 12, values.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::recents_frame(std::span<const float>(values.data(), count * 12), progress,
            static_cast<ioncher::Destination>(destination), selected, horizontal, start_depth, start_panel,
            std::span<float>(result.data(), count * 6 + 2));
        env->SetFloatArrayRegion(output, 0, count * 6 + 2, result.data());
    } catch (const std::exception& error) { fail(env, error.what()); }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeIconMorph(JNIEnv* env, jclass, jdoubleArray spec,
        jdouble size, jdoubleArray output) {
    if (!spec || !output || env->GetArrayLength(spec)!=6 || env->GetArrayLength(output)!=2) {
        fail(env,"Invalid morph buffers"); return;
    }
    std::array<jdouble,6> values{};
    env->GetDoubleArrayRegion(spec,0,6,values.data());
    if (env->ExceptionCheck()) return;
    if (values[3]!=0 && values[3]!=1) { fail(env,"Invalid morph direction"); return; }
    try {
        auto sample=ioncher::icon_morph({values[0],values[1],values[2],values[3]==1,values[4],values[5]},size);
        const jdouble out[]{sample.alpha,sample.radius};
        env->SetDoubleArrayRegion(output,0,2,out);
    } catch (const std::exception& e) { fail(env,e.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_ioncher_bridge_NativeMotion_nativeBackdropFrame(JNIEnv* env, jclass, jdoubleArray state,
        jint destination, jfloat depth, jfloat size, jfloat icon, jboolean window, jboolean opening, jboolean joined) {
    if (!state || env->GetArrayLength(state)!=5) { fail(env,"Invalid backdrop buffer"); return; }
    std::array<jdouble,5> values{};
    env->GetDoubleArrayRegion(state,0,5,values.data());
    if (env->ExceptionCheck()) return;
    try {
        ioncher::backdrop_frame(values,destination,depth,size,icon,window,opening,joined);
        env->SetDoubleArrayRegion(state,0,5,values.data());
    } catch (const std::exception& e) { fail(env,e.what()); }
}
