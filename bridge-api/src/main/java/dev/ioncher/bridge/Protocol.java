package dev.ioncher.bridge;

public final class Protocol {
    public static final int VERSION = 16;
    public static final int CAP_OBSERVE = 1;
    // Client capability only; the hook attach continues to advertise observation.
    public static final int CAP_OWN_TRANSITION = 1 << 1;
    public static final int CAP_INTERACTIVE_RECENTS = 1 << 2;
    public static final int CAP_RECENTS_CLIENT = 1 << 3;
    public static final int CAP_STANDALONE_REQUEST = 1 << 4;
    public static final int GESTURE_DRAG = 0;
    public static final int GESTURE_HOME = 1;
    public static final int GESTURE_RECENTS = 2;
    public static final int GESTURE_CANCEL = 3;
    public static final String LAUNCHER_PACKAGE = "dev.ioncher.launcher";
    public static final String SYSTEM_UI_PACKAGE = "com.android.systemui";
    public static final String QUICKSTEP_PACKAGE = "com.android.launcher3";
    public static final String INPUT_SERVICE_CLASS = "dev.ioncher.launcher.bridge.QuickstepRelayService";
    public static final String SERVICE_CLASS = "dev.ioncher.launcher.bridge.SystemUiBridgeService";
    private Protocol() {}

    public static boolean compatible(int version, int capabilities) {
        return version == VERSION && (capabilities & CAP_OBSERVE) != 0
            && (capabilities & CAP_OWN_TRANSITION) == 0;
    }
    public static void validateNotice(long sequence, int changes) {
        if (sequence < 1 || changes < 0 || changes > 512)
            throw new IllegalArgumentException("Invalid transition notice");
    }
    public static String bounded(String text, int max) {
        if (text == null || text.length() > max)
            throw new IllegalArgumentException("Invalid adapter metadata");
        return text;
    }
}
