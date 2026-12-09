package com.logicblock;

/**
 * The clock a storage element accepts frames on. Slowing it down or stepping it by hand is the
 * debugging path: a bus that changes sixty four times a second cannot be read by eye, while the
 * same machine at one frame per second shows every state transition.
 */
final class StorageClock {
    public static final int MIN_DIVIDER = 1;
    public static final int MAX_DIVIDER = 40;

    private int divider;
    private int countdown;
    private boolean paused;
    private boolean singleStep;

    StorageClock(int defaultDivider) {
        divider = Math.max(MIN_DIVIDER, Math.min(MAX_DIVIDER, defaultDivider));
    }

    /** Call once per game tick; true means this tick carries a frame. */
    boolean tick() {
        if (singleStep) {
            singleStep = false;
            return true;
        }
        if (paused) {
            return false;
        }
        if (countdown > 0) {
            countdown--;
            return false;
        }
        countdown = divider - 1;
        return true;
    }

    int divider() {
        return divider;
    }

    void setDivider(int value) {
        divider = Math.max(MIN_DIVIDER, Math.min(MAX_DIVIDER, value));
        countdown = Math.min(countdown, divider - 1);
    }

    void changeDivider(int delta) {
        setDivider(divider + delta);
    }

    boolean paused() {
        return paused;
    }

    void setPaused(boolean value) {
        paused = value;
    }

    void togglePaused() {
        paused = !paused;
    }

    /** Advances exactly one frame even while paused. */
    void requestStep() {
        singleStep = true;
    }
}
