/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.extension;

/**
 * Compile-time feature flags flipped to {@code return true} by the individual Morphe patches.
 *
 * <p>ProGuard is configured with {@code -dontoptimize}, so these getters are never inlined into
 * their callers and each patch can toggle its own flag independently without conflicts.</p>
 */
@SuppressWarnings("unused")
public final class ModFlags {
    private ModFlags() {
    }

    /** Score multiplier patch. */
    public static boolean scoreMultiplier() {
        return false;
    }

    /** Unlimited revives patch. */
    public static boolean unlimitedRevives() {
        return false;
    }

    /** No revive countdown patch. */
    public static boolean noReviveCountdown() {
        return false;
    }

    /** Keep combo streak patch. */
    public static boolean keepCombo() {
        return false;
    }

    /** Fair pieces patch. */
    public static boolean fairPieces() {
        return false;
    }

    /** Board tools (reroll pieces & clear board) patch. */
    public static boolean boardTools() {
        return false;
    }

    /** Early board-clear +300 bonus patch. */
    public static boolean earlyClearBonus() {
        return false;
    }

    /** Skip forced onboarding tutorial patch. */
    public static boolean skipTutorial() {
        return false;
    }

    /** Unlock high FPS & disable low-device throttling patch. */
    public static boolean highFps() {
        return false;
    }

    /** Keep screen awake while playing patch. */
    public static boolean keepScreenOn() {
        return false;
    }

    /** Disable review, more-games and push-notification nag popups patch. */
    public static boolean disablePopups() {
        return false;
    }

    /** Block silent remote JS hot-updates and remote trait bundles patch. */
    public static boolean blockHotUpdates() {
        return false;
    }

    /** Disable on-device ML profiling (XGBoost / LightGBM / retention / eCPM) patch. */
    public static boolean disableMlProfiling() {
        return false;
    }

    /** Full offline mode patch. */
    public static boolean offlineMode() {
        return false;
    }

    /** Whether the hidden 5-tap overlay panel has at least one control to show. */
    static boolean needsPanel() {
        return scoreMultiplier() || boardTools();
    }

    /** Whether any JS feature must inject automatically at startup without waiting for x1 -> xN. */
    static boolean needsAutoJs() {
        return unlimitedRevives()
                || noReviveCountdown()
                || keepCombo()
                || fairPieces()
                || boardTools()
                || earlyClearBonus()
                || skipTutorial()
                || highFps()
                || disablePopups()
                || blockHotUpdates()
                || disableMlProfiling()
                || offlineMode();
    }

    /** Whether any enabled patch needs the Cocos JS hook script. */
    static boolean needsJs() {
        return scoreMultiplier() || needsAutoJs();
    }

    /** Whether the ModInit lifecycle hook has anything to do at runtime. */
    static boolean needsRuntime() {
        return needsJs() || keepScreenOn();
    }

    /** Compact JSON object of all JS feature booleans embedded into the injected script. */
    static String toJsJson() {
        StringBuilder sb = new StringBuilder(160);
        sb.append('{');
        sb.append("\"sm\":").append(scoreMultiplier());
        sb.append(",\"ur\":").append(unlimitedRevives());
        sb.append(",\"nr\":").append(noReviveCountdown());
        sb.append(",\"kc\":").append(keepCombo());
        sb.append(",\"fp\":").append(fairPieces());
        sb.append(",\"bt\":").append(boardTools());
        sb.append(",\"ec\":").append(earlyClearBonus());
        sb.append(",\"st\":").append(skipTutorial());
        sb.append(",\"hf\":").append(highFps());
        sb.append(",\"dp\":").append(disablePopups());
        sb.append(",\"hu\":").append(blockHotUpdates());
        sb.append(",\"ml\":").append(disableMlProfiling());
        sb.append(",\"om\":").append(offlineMode());
        sb.append('}');
        return sb.toString();
    }
}
