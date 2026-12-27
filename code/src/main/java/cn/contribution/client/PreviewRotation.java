package cn.contribution.client;

/**
 * Coordinates are scaled GUI positions. Both mouseMoved and mouseDragged can report the same
 * pointer motion, so measure from the press, not from per-callback deltas.
 */
final class PreviewRotation {
    private final float initial;
    private float yaw, pitch, startYaw, startPitch;
    private double originX, originY;
    private boolean dragging, spinning = true;

    PreviewRotation(boolean headOrArmor) {
        initial = headOrArmor ? -20 : -90;
        yaw = initial;
    }

    boolean spinning() {
        return spinning;
    }

    boolean dragging() {
        return dragging;
    }

    float yaw(float partialTick) {
        return yaw + (spinning ? 1.8f * partialTick : 0);
    }

    float pitch() {
        return pitch;
    }

    boolean facing(float target) {
        return !spinning && pitch == 0 && (yaw - target) % 360 == 0;
    }

    void tick() {
        if (spinning) yaw = (yaw + 1.8f) % 360f;
    }

    void toggle() {
        dragging = false;
        spinning = !spinning;
    }

    void reset() {
        face(initial);
    }

    void face(float degrees) {
        spinning = dragging = false;
        yaw = degrees;
        pitch = 0;
    }

    void press(double x, double y) {
        originX = x;
        originY = y;
        startYaw = yaw;
        startPitch = pitch;
        spinning = false;
        dragging = true;
    }

    void move(double x, double y) {
        if (!dragging) return;
        yaw = (startYaw - (float) (x - originX) * 1.6f) % 360f;
        pitch = Math.clamp(startPitch + (float) (y - originY) * .75f, -60f, 60f);
    }

    void release() {
        dragging = false;
    }
}
