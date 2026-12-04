package dev.ioncher.bridge;

/** Locks ownership once the stock input consumer's squared touch slop is crossed. */
public final class GestureDirection {
    public enum Owner { PENDING, STOCK, VERTICAL }
    private final float x, y, squaredSlop;
    private Owner owner = Owner.PENDING;

    public GestureDirection(float x, float y, float squaredSlop) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(squaredSlop) || squaredSlop <= 0)
            throw new IllegalArgumentException("Invalid direction geometry");
        this.x = x; this.y = y; this.squaredSlop = squaredSlop;
    }
    public Owner move(float currentX, float currentY) {
        if (owner != Owner.PENDING) return owner;
        if (!Float.isFinite(currentX) || !Float.isFinite(currentY)) return owner = Owner.STOCK;
        float dx = currentX - x, up = y - currentY;
        if (dx * dx + up * up < squaredSlop) return owner;
        owner = up > Math.abs(dx) * 1.3f ? Owner.VERTICAL : Owner.STOCK;
        return owner;
    }
}
