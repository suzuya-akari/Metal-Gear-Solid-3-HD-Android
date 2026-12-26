package com.nvidia.forge;

/**
 * Turns the raw, jittery reading of MedidorFps.estadoJogo() into a stable HUD state.
 *
 * The game's "menu / codec" flag also blips while playing (area loads, item and weapon
 * windows, camera changes), and the old filter believed any reading seen three times in a
 * row (about 0.36 s). That is short enough for a blip to swap the gameplay layout for the
 * codec one in the middle of a fight. Three rules fix that:
 *
 *  1. Asymmetric delays. Leaving gameplay for the codec/menu layout needs a long, steady
 *     reading (CODEC_MS). Coming back to gameplay is quick (BACK_MS). A real codec call lasts
 *     many seconds, so the extra delay is not noticeable, a blip is.
 *  2. Fingers win. While a finger is driving gameplay (stick, buttons, camera swipe) a codec
 *     reading is ignored, up to HOLD_CAP_MS.
 *  3. Intent. Pressing the Codec button on screen is proof the player wants the codec, so for a
 *     moment the delay drops to CODEC_INTENT_MS and rule 2 is skipped.
 *
 * Main-thread only.
 */
final class HudEstado {
    static final int FREE = 0, CODEC = 3, CUT = 4;

    /** a steady reading this long brings gameplay back */
    private static final long BACK_MS = 240;
    /** a steady reading this long is believed as a cutscene (the cutscene flag is reliable) */
    private static final long CUT_MS = 360;
    /** a steady reading this long moves gameplay to the codec/menu layout */
    private static final long CODEC_MS = 1200;
    /** same, right after the player pressed the on-screen Codec button */
    private static final long CODEC_INTENT_MS = 240;
    /** how long the Codec button press counts as intent */
    private static final long INTENT_WINDOW_MS = 2500;
    /** a codec reading held this long wins even while the fingers are busy */
    private static final long HOLD_CAP_MS = 6000;

    private int stable = FREE;   // what the HUD should show
    private int cand = FREE;     // what the game reports right now
    private long candSince;      // when that reading started
    private long intentUntil;    // end of the Codec-button grace window

    /** the player pressed the on-screen Codec button */
    void intentCodec(long now) { intentUntil = now + INTENT_WINDOW_MS; }

    int stable() { return stable; }

    /**
     * @param raw        value from estadoJogo() (anything unknown counts as gameplay)
     * @param now        SystemClock.uptimeMillis()
     * @param fingersBusy true while the stick, camera swipe or a gameplay button is held
     * @return the state to show: FREE, CODEC or CUT
     */
    int update(int raw, long now, boolean fingersBusy) {
        if (raw != CODEC && raw != CUT) raw = FREE;     // 1 (armed) and 2 (first person) are the Free layout here
        if (raw != cand) { cand = raw; candSince = now; }
        if (cand == stable) return stable;

        long held = now - candSince;
        long need;
        if (cand == FREE) {
            need = BACK_MS;
        } else if (cand == CUT) {
            need = CUT_MS;
        } else { // CODEC
            boolean intent = now < intentUntil;
            if (stable == FREE && !intent) {
                if (fingersBusy && held < HOLD_CAP_MS) return stable; // a blip under the player's thumb
                need = CODEC_MS;
            } else {
                need = intent ? CODEC_INTENT_MS : CUT_MS;
            }
        }
        if (held >= need) stable = cand;
        return stable;
    }
}
