package com.tridev.liveweather.ui.gl;

/** Advances wave phase continuously while the weather changes the speed and amplitude. */
final class WallpaperLakeMotion {
    private static final float TAU = (float) (2 * Math.PI);

    private float phase;
    private float crossPhase;
    private float amplitude = 0.66f;

    void advance(float wind, float rain, float drizzle, float storm, float elapsedSeconds) {
        float breeze = smooth(0.10f, 0.56f, wind);
        float wet = smooth(0.01f, 0.33f, Math.max(rain, drizzle * 0.65f));
        float thunder = smooth(0.08f, 0.75f, storm);
        float strength = mix(mix(mix(0.66f, 2.10f, breeze), 1.65f, wet), 4.20f, thunder);
        float rate = mix(mix(1f, 2f, Math.max(breeze, wet)), 3f, thunder);
        float dt = Math.min(0.10f, Math.max(0f, elapsedSeconds));

        amplitude = mix(amplitude, strength, 1f - (float) Math.exp(-dt * 2f));
        phase = (phase + dt * rate * TAU / 8f) % TAU;
        crossPhase = (crossPhase + dt * (rate + 1f) * TAU / 8f) % TAU;
    }

    float phase() {
        return phase;
    }

    float crossPhase() {
        return crossPhase;
    }

    float amplitude() {
        return amplitude;
    }

    private static float smooth(float start, float end, float value) {
        float x = Math.max(0f, Math.min(1f, (value - start) / (end - start)));
        return x * x * (3f - 2f * x);
    }

    private static float mix(float from, float to, float amount) {
        return from + (to - from) * amount;
    }
}
