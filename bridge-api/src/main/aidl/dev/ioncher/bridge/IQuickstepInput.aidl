package dev.ioncher.bridge;

// Input-only capability. No task surfaces or launcher animation commands are exposed.
interface IQuickstepInput {
    int getProtocolVersion();
    // Admission runs on a SystemUI Binder thread, never waits for its main/Shell thread.
    // Zero leaves the complete gesture with stock Quickstep.
    long beginGesture(float x, float y, long eventTime, in IBinder lifetime);
    oneway void updateGesture(long id, int action, float x, float y, long eventTime);
    // Admit only a tap on a published HOME tile during the matching owned return.
    boolean beginHomeTap(long id, float x, float y, long downTime);
    oneway void overviewInput(long id, int action, float x, float y, long downTime, long eventTime);
}
