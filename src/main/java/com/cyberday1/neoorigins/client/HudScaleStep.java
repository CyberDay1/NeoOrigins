package com.cyberday1.neoorigins.client;

/** The HUD editor's +/- and scroll step for bar, cluster and slot sizes. */
public final class HudScaleStep {

    public static final float MIN = 0.5f;
    public static final float MAX = 2.0f;
    public static final float STEP = 0.25f;

    /** A size this close to a grid point, in steps, counts as on it. */
    private static final float ON_GRID = 0.02f;

    private HudScaleStep() {}

    /**
     * The next 25% grid point above {@code current} when {@code delta} is
     * positive, else the next one below, clamped to 50-200%. A slider-set 137%
     * goes to 150% or 125%.
     */
    public static float step(float current, float delta) {
        float steps = current / STEP;
        float next = delta > 0
            ? ((float) Math.floor(steps + ON_GRID) + 1) * STEP
            : ((float) Math.ceil(steps - ON_GRID) - 1) * STEP;
        return Math.max(MIN, Math.min(MAX, next));
    }
}
