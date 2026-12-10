/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Score multiplier.
 *
 * <p>The game logic of Block Blast runs in encrypted Cocos JavaScript bundles, so it is hooked at
 * runtime via {@code Cocos2dxJavascriptJavaBridge.evalString}. Each mode bundle exports its score
 * classes onto {@code window.hs} (and {@code window.__require}):
 *
 * <ul>
 *   <li>Classic ({@code ClassScore_Proxy.prototype.increaseScoreByRound}) and MergeBlocks
 *       ({@code MergeBlocksScore_Proxy.prototype.increaseScoreByRound}) compute each move's points
 *       in a {@code scoreGroup} ({@code baseScore}, {@code comboScore}, {@code screenScore},
 *       {@code blockScore}) right before saving to {@code Storage} and triggering the score
 *       animations and high-score update.</li>
 *   <li>Adventure ({@code chapterScoreInfo.computeAddScore} and
 *       {@code ChapterScore_Proxy.prototype.applyScoreDelta}) computes each move's
 *       {@code addScore}/{@code showScore} before saving and animating.</li>
 * </ul>
 *
 * <p>Multiplying those per-move gains keeps the saved score, displayed roll-up animations, floating
 * combo popups and best score in sync, without affecting resumed games or new-game resets.</p>
 *
 * <p>A hidden zone in the top right corner opens {@link ScorePanel} after 5 taps within 2 seconds.
 * The zone never consumes touches: the game still gets them.</p>
 */
@SuppressWarnings("unused")
public final class ScoreMod {
    static final String TAG = "BlockBlastPatches";

    private static final String GAME_ACTIVITY = "org.cocos2dx.javascript.AppActivity";
    private static final String PREFS = "blockblast_patches";
    private static final String KEY_MULTIPLIER = "score_multiplier";
    private static final Object TRIGGER_TAG = "blockblast_patches_trigger";

    static final float MIN = 1f;
    static final float MAX = 1000f;

    private static final int TRIGGER_DP = 60;
    private static final int TRIGGER_TAPS = 5;
    private static final long TRIGGER_WINDOW_MS = 2000;

    private static final long INJECT_DELAY_MS = 2000;
    private static final int INJECT_TRIES = 30;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<Application, Boolean> REGISTERED =
            Collections.synchronizedMap(new WeakHashMap<Application, Boolean>());

    private static Context appContext;
    private static float multiplier = MIN;
    private static WeakReference<Activity> gameActivity = new WeakReference<Activity>(null);
    private static int injectTries;

    /** Last state sent by the script (JSON), null until the script ran once. */
    static volatile String report;
    /** Why the engine could not be reached, null when it could. */
    static volatile String engineError;

    private static final Runnable INJECT_LOOP = new Runnable() {
        @Override
        public void run() {
            if (report != null || injectTries++ >= INJECT_TRIES) return;
            inject();
            MAIN.postDelayed(this, INJECT_DELAY_MS);
        }
    };

    private ScoreMod() {
    }

    /** Called by {@link ModInit} when the app starts. */
    static void init(final Context context) {
        if (context == null) return;
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        appContext = app;
        multiplier = clamp(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_MULTIPLIER, MIN));
        register(app);
        // The NetEase wrapper swaps the Application object during startup: register on the active
        // Application once startup finishes too.
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                register(context.getApplicationContext());
                register(currentApplication());
            }
        });
    }

    private static Application currentApplication() {
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            return app instanceof Application ? (Application) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void register(Context context) {
        if (!(context instanceof Application)) return;
        Application application = (Application) context;
        if (REGISTERED.put(application, Boolean.TRUE) != null) return;
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(Activity activity) {
                try {
                    onGameResumed(activity);
                } catch (Throwable t) {
                    Log.e(TAG, "Score multiplier: resume", t);
                }
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    private static boolean isGameActivity(Activity activity) {
        for (Class<?> c = activity.getClass(); c != null; c = c.getSuperclass()) {
            String name = c.getName();
            if (GAME_ACTIVITY.equals(name)
                    || "org.cocos2dx.lib.Cocos2dxActivity".equals(name)
                    || "com.cocos.lib.CocosActivity".equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void onGameResumed(Activity activity) {
        if (!isGameActivity(activity)) return;
        if (gameActivity.get() != activity) {
            gameActivity = new WeakReference<Activity>(activity);
            report = null;
            engineError = null;
        }
        attachTrigger(activity);
        if (multiplier != MIN && report == null) {
            injectTries = 0;
            MAIN.removeCallbacks(INJECT_LOOP);
            MAIN.postDelayed(INJECT_LOOP, INJECT_DELAY_MS);
        }
    }

    // ---- Multiplier ----

    static float get() {
        return multiplier;
    }

    static void set(float value) {
        multiplier = clamp(value);
        if (appContext != null) {
            appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putFloat(KEY_MULTIPLIER, multiplier).apply();
        }
        inject();
    }

    static float clamp(float value) {
        if (Float.isNaN(value) || value < MIN) return MIN;
        return Math.min(value, MAX);
    }

    static String format(float value) {
        if (value == Math.rint(value)) return "x" + (long) value;
        String s = String.format(Locale.US, "%.2f", value);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return "x" + s;
    }

    // ---- JS engine ----

    /** Installs the hooks if needed and sets the multiplier in the running game. */
    static void inject() {
        Activity activity = gameActivity.get();
        if (activity == null) return;
        eval(activity, HOOK_SCRIPT.replace("__BBM__", String.valueOf(multiplier)));
    }

    /** Called by the script, on the GL thread, through jsb.reflection.callStaticMethod. */
    public static void onJsReport(String json) {
        report = json;
    }

    /** Evaluates JS on the engine thread. Returns false if the engine bridge was not found. */
    static boolean eval(Activity activity, final String js) {
        final Method evalString;
        try {
            Class<?> bridge = Class.forName("org.cocos2dx.lib.Cocos2dxJavascriptJavaBridge", true,
                    activity.getClassLoader());
            evalString = bridge.getMethod("evalString", String.class);
        } catch (Throwable t) {
            engineError = "pont JS introuvable (" + t.getClass().getSimpleName() + ")";
            Log.e(TAG, "Score multiplier: " + engineError, t);
            return false;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    evalString.invoke(null, js);
                } catch (Throwable t) {
                    engineError = "evalString a échoué (" + t.getClass().getSimpleName() + ")";
                    Log.e(TAG, "Score multiplier: evalString", t);
                }
            }
        };
        if (!runOnGlThread(activity, task)) {
            engineError = "thread du moteur introuvable";
            Log.e(TAG, "Score multiplier: " + engineError);
            return false;
        }
        engineError = null;
        return true;
    }

    private static boolean runOnGlThread(Activity activity, Runnable task) {
        try {
            activity.getClass().getMethod("runOnGLThread", Runnable.class).invoke(activity, task);
            return true;
        } catch (Throwable ignored) {
        }
        try {
            Class.forName("org.cocos2dx.lib.Cocos2dxHelper", true, activity.getClassLoader())
                    .getMethod("runOnGLThread", Runnable.class).invoke(null, task);
            return true;
        } catch (Throwable ignored) {
        }
        try {
            Object view = Class.forName("org.cocos2dx.lib.Cocos2dxGLSurfaceView", true,
                    activity.getClassLoader()).getMethod("getInstance").invoke(null);
            if (view instanceof GLSurfaceView) {
                ((GLSurfaceView) view).queueEvent(task);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    // ---- Hidden trigger ----

    static int dp(Context context, float value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics());
    }

    private static void attachTrigger(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        View trigger = decor.findViewWithTag(TRIGGER_TAG);
        if (trigger == null) {
            trigger = new Trigger(activity);
            trigger.setTag(TRIGGER_TAG);
            int size = dp(activity, TRIGGER_DP);
            decor.addView(trigger, new FrameLayout.LayoutParams(size, size, Gravity.TOP | Gravity.RIGHT));
        }
        // Last child gets touches first.
        trigger.bringToFront();
    }

    /** Invisible zone that counts taps and lets every touch through to the game. */
    private static final class Trigger extends View {
        private final Activity activity;
        private long firstTap;
        private int taps;

        Trigger(Activity activity) {
            super(activity);
            this.activity = activity;
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                long now = SystemClock.uptimeMillis();
                if (taps == 0 || now - firstTap > TRIGGER_WINDOW_MS) {
                    firstTap = now;
                    taps = 1;
                } else if (++taps >= TRIGGER_TAPS) {
                    taps = 0;
                    try {
                        ScorePanel.show(activity);
                    } catch (Throwable t) {
                        Log.e(TAG, "Score multiplier: panel", t);
                    }
                }
            }
            // Not consumed: the touch goes on to the views below (game, settings button...).
            return false;
        }
    }

    // ---- Script injected in the JS engine. __BBM__ is replaced with the multiplier. ----

    private static final String HOOK_SCRIPT =
            "(function (M) {\n" +
            "  try {\n" +
            "    var g = typeof window !== 'undefined' ? window : globalThis;\n" +
            "    if (typeof cc === 'undefined' || !cc.director || !cc.director.getScene || !cc.director.getScene()) return;\n" +
            "    var mod = g.__bbmod;\n" +
            "    if (mod && mod.v === 6) { mod.mult = M; mod.last = ''; mod.tick(); return; }\n" +
            "    if (mod && mod.timer) clearInterval(mod.timer);\n" +
            "    var BB = '__bbScoreHook';\n" +
            "    mod = g.__bbmod = {\n" +
            "      v: 6, mult: M, hooks: {}, nMoves: 0, calls: [], last: '', timer: null\n" +
            "    };\n" +
            "    function copyObj(o) {\n" +
            "      var c = {};\n" +
            "      for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) c[k] = o[k];\n" +
            "      return c;\n" +
            "    }\n" +
            "    function scheduleReport() {\n" +
            "      if (typeof setTimeout === 'function') setTimeout(report, 0);\n" +
            "      else report();\n" +
            "    }\n" +
            "    function log(msg) {\n" +
            "      mod.calls.push(msg);\n" +
            "      if (mod.calls.length > 8) mod.calls.shift();\n" +
            "    }\n" +
            "    function setMethod(obj, name, fn) {\n" +
            "      try { obj[name] = fn; } catch (e) {}\n" +
            "      if (obj[name] === fn) return true;\n" +
            "      try {\n" +
            "        Object.defineProperty(obj, name, { value: fn, writable: true, configurable: true, enumerable: true });\n" +
            "        return obj[name] === fn;\n" +
            "      } catch (e) { return false; }\n" +
            "    }\n" +
            "    function getExport(hsKey, reqName, expKey) {\n" +
            "      try { if (g.hs && g.hs[hsKey]) return g.hs[hsKey]; } catch (e) {}\n" +
            "      try {\n" +
            "        if (typeof g.__require === 'function') {\n" +
            "          var m = g.__require(reqName);\n" +
            "          if (m && m[expKey]) return m[expKey];\n" +
            "        }\n" +
            "      } catch (e) {}\n" +
            "      return null;\n" +
            "    }\n" +
            "    // Classic & MergeBlocks: multiply the per-move scoreGroup components before Storage save\n" +
            "    // and score animations/high-score update run.\n" +
            "    function wrapScoreGroup(ProxyClass, hookKey, label) {\n" +
            "      if (mod.hooks[hookKey]) return;\n" +
            "      var proto = ProxyClass && ProxyClass.prototype;\n" +
            "      if (!proto) return;\n" +
            "      var orig = proto.increaseScoreByRound;\n" +
            "      if (typeof orig !== 'function') return;\n" +
            "      if (orig[BB]) { mod.hooks[hookKey] = true; return; }\n" +
            "      var wrapped = function bbIncreaseScoreByRound() {\n" +
            "        var res = orig.apply(this, arguments);\n" +
            "        try {\n" +
            "          if (mod.mult !== 1 && res && typeof res === 'object') {\n" +
            "            var raw = 0, gain = 0, ks = ['baseScore', 'comboScore', 'screenScore', 'blockScore'];\n" +
            "            for (var i = 0; i < ks.length; i++) {\n" +
            "              var k = ks[i], v = res[k];\n" +
            "              if (typeof v === 'number' && isFinite(v) && v > 0) {\n" +
            "                var mv = Math.round(v * mod.mult);\n" +
            "                raw += v;\n" +
            "                gain += mv;\n" +
            "                res[k] = mv;\n" +
            "              }\n" +
            "            }\n" +
            "            if (gain !== raw) {\n" +
            "              mod.nMoves++;\n" +
            "              var cur = typeof res.curScore === 'number' && isFinite(res.curScore) ? res.curScore : 0;\n" +
            "              log(label + ' +' + raw + ' \\u21d2 +' + gain + ' (total ' + (cur + gain) + ')');\n" +
            "              scheduleReport();\n" +
            "            }\n" +
            "          }\n" +
            "        } catch (e) {}\n" +
            "        return res;\n" +
            "      };\n" +
            "      wrapped[BB] = true;\n" +
            "      if (orig.__original_method__) wrapped.__original_method__ = orig.__original_method__;\n" +
            "      if (setMethod(proto, 'increaseScoreByRound', wrapped)) mod.hooks[hookKey] = true;\n" +
            "    }\n" +
            "    // Adventure (Chapter): multiply computeAddScore and any extra score deltas.\n" +
            "    function wrapChapter() {\n" +
            "      var info = getExport('chapterScoreInfo', 'ChapterScoreInfo', 'chapterScoreInfo');\n" +
            "      if (info && !mod.hooks.chapter) {\n" +
            "        var holder = Object.prototype.hasOwnProperty.call(info, 'computeAddScore')\n" +
            "          ? info : Object.getPrototypeOf(info);\n" +
            "        var orig = holder && holder.computeAddScore;\n" +
            "        if (typeof orig === 'function') {\n" +
            "          if (orig[BB]) {\n" +
            "            mod.hooks.chapter = true;\n" +
            "          } else {\n" +
            "            var wrapped = function bbChapterComputeAddScore() {\n" +
            "              var res = orig.apply(this, arguments);\n" +
            "              try {\n" +
            "                if (mod.mult !== 1 && res && typeof res === 'object') {\n" +
            "                  var out = copyObj(res);\n" +
            "                  var rawAdd = res.addScore, newAdd = rawAdd;\n" +
            "                  if (typeof rawAdd === 'number' && isFinite(rawAdd) && rawAdd > 0) {\n" +
            "                    newAdd = Math.round(rawAdd * mod.mult);\n" +
            "                    out.addScore = newAdd;\n" +
            "                  }\n" +
            "                  if (typeof res.showScore === 'number' && isFinite(res.showScore) && res.showScore > 0) {\n" +
            "                    out.showScore = Math.round(res.showScore * mod.mult);\n" +
            "                  }\n" +
            "                  if (arguments.length >= 2 && arguments[1] && newAdd !== rawAdd) {\n" +
            "                    mod.nMoves++;\n" +
            "                    log('Aventure +' + rawAdd + ' \\u21d2 +' + newAdd);\n" +
            "                    scheduleReport();\n" +
            "                  }\n" +
            "                  return out;\n" +
            "                }\n" +
            "              } catch (e) {}\n" +
            "              return res;\n" +
            "            };\n" +
            "            wrapped[BB] = true;\n" +
            "            if (orig.__original_method__) wrapped.__original_method__ = orig.__original_method__;\n" +
            "            if (setMethod(holder, 'computeAddScore', wrapped)) mod.hooks.chapter = true;\n" +
            "          }\n" +
            "        }\n" +
            "      }\n" +
            "      var ProxyClass = getExport('ChapterScore_Proxy', 'ChapterScore_Proxy', 'ChapterScore_Proxy');\n" +
            "      if (ProxyClass && ProxyClass.prototype && !mod.hooks.chapterDelta) {\n" +
            "        var proto = ProxyClass.prototype;\n" +
            "        var origDelta = proto.applyScoreDelta;\n" +
            "        if (typeof origDelta === 'function') {\n" +
            "          if (origDelta[BB]) {\n" +
            "            mod.hooks.chapterDelta = true;\n" +
            "          } else {\n" +
            "            var wrappedDelta = function bbChapterApplyScoreDelta(e, delta, delay) {\n" +
            "              try {\n" +
            "                if (mod.mult !== 1 && delta && typeof delta === 'object' &&\n" +
            "                    typeof delta.value === 'number' && isFinite(delta.value) && delta.value > 0) {\n" +
            "                  var copy = copyObj(delta);\n" +
            "                  copy.value = Math.round(delta.value * mod.mult);\n" +
            "                  if (typeof delta.showValue === 'number' && isFinite(delta.showValue) && delta.showValue > 0) {\n" +
            "                    copy.showValue = Math.round(delta.showValue * mod.mult);\n" +
            "                  }\n" +
            "                  return origDelta.call(this, e, copy, delay);\n" +
            "                }\n" +
            "              } catch (err) {}\n" +
            "              return origDelta.apply(this, arguments);\n" +
            "            };\n" +
            "            wrappedDelta[BB] = true;\n" +
            "            if (origDelta.__original_method__) wrappedDelta.__original_method__ = origDelta.__original_method__;\n" +
            "            if (setMethod(proto, 'applyScoreDelta', wrappedDelta)) mod.hooks.chapterDelta = true;\n" +
            "          }\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "    function readScore() {\n" +
            "      var cur = null, best = null;\n" +
            "      try {\n" +
            "        var si = getExport('scoreInfo', 'ScoreInfo', 'scoreInfo');\n" +
            "        if (si) {\n" +
            "          if (typeof si.score === 'number' && isFinite(si.score)) cur = si.score;\n" +
            "          if (typeof si.highScore === 'number' && isFinite(si.highScore)) best = si.highScore;\n" +
            "        }\n" +
            "      } catch (e) {}\n" +
            "      if (cur === null) {\n" +
            "        try {\n" +
            "          var st = g.storage || (g.hs && g.hs.storage);\n" +
            "          if (st && typeof st.getItem === 'function') {\n" +
            "            cur = st.getItem('classScore', 0);\n" +
            "            best = st.getItem('classHighScore', 0);\n" +
            "          }\n" +
            "        } catch (e) {}\n" +
            "      }\n" +
            "      return [cur, best];\n" +
            "    }\n" +
            "    function report() {\n" +
            "      try {\n" +
            "        var modes = [];\n" +
            "        if (mod.hooks.classic) modes.push('Classique');\n" +
            "        if (mod.hooks.chapter) modes.push('Aventure');\n" +
            "        if (mod.hooks.merge) modes.push('Merge');\n" +
            "        var sc = readScore();\n" +
            "        var msg = JSON.stringify({\n" +
            "          v: 6, m: mod.mult, h: modes, n: mod.nMoves, s: sc[0], b: sc[1], k: mod.calls\n" +
            "        });\n" +
            "        if (msg === mod.last) return;\n" +
            "        mod.last = msg;\n" +
            "        try {\n" +
            "          jsb.reflection.callStaticMethod('app/blockblast/extension/ScoreMod', 'onJsReport', '(Ljava/lang/String;)V', msg);\n" +
            "        } catch (e) { console.log('[bbmod] ' + msg); }\n" +
            "      } catch (e) {}\n" +
            "    }\n" +
            "    mod.tick = function () {\n" +
            "      try {\n" +
            "        if (!mod.hooks.classic) wrapScoreGroup(getExport('ClassScore_Proxy', 'ClassScore_Proxy', 'ClassScore_Proxy'), 'classic', 'Classique');\n" +
            "        if (!mod.hooks.chapter || !mod.hooks.chapterDelta) wrapChapter();\n" +
            "        if (!mod.hooks.merge) wrapScoreGroup(getExport('MergeBlocksScore_Proxy', 'MergeBlocksScore_Proxy', 'MergeBlocksScore_Proxy'), 'merge', 'Merge');\n" +
            "      } catch (e) {}\n" +
            "      report();\n" +
            "    };\n" +
            "    mod.tick();\n" +
            "    mod.timer = setInterval(mod.tick, 2000);\n" +
            "  } catch (e) { console.log('[bbmod] ' + e); }\n" +
            "})(__BBM__);\n";
}
