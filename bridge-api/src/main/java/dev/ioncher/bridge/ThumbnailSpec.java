package dev.ioncher.bridge;

/** Shared upper bounds for immutable snapshot bitmaps sent over Binder shared memory. */
public final class ThumbnailSpec {
    public static final int MAX_EDGE = 2048;
    public static final int MAX_PIXELS = 2_097_152;
    public static final int MAX_BYTES = MAX_PIXELS * 4;
    public static final int CACHE_BYTES = MAX_BYTES * 4;
    private ThumbnailSpec() {}
    public static boolean dimensions(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_EDGE && height <= MAX_EDGE &&
            (long) width * height <= MAX_PIXELS;
    }
    public static double scale(int width, int height, int targetWidth, int targetHeight) {
        if (width <= 0 || height <= 0 || targetWidth <= 0 || targetHeight <= 0)
            throw new IllegalArgumentException("Invalid thumbnail dimensions");
        double cover = Math.max((double) targetWidth / width, (double) targetHeight / height);
        return Math.min(Math.min(1, cover), Math.min((double) MAX_EDGE / Math.max(width, height),
            Math.sqrt((double) MAX_PIXELS / ((long) width * height))));
    }
}
