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
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Runtime controller for Block Blast patches.
 *
 * <p>The game logic of Block Blast runs in encrypted Cocos JavaScript bundles, so runtime gameplay,
 * performance and anti-annoyance features are injected through
 * {@code Cocos2dxJavascriptJavaBridge.evalString} according to the flags enabled in
 * {@link ModFlags}. Native display features (keep screen awake, hidden 5-tap overlay panel) attach
 * directly to the Cocos game {@link Activity}.</p>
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

    private static final long INJECT_INITIAL_DELAY_MS = 600;
    private static final long INJECT_RETRY_DELAY_MS = 1500;
    private static final int INJECT_TRIES = 40;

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
            MAIN.postDelayed(this, INJECT_RETRY_DELAY_MS);
        }
    };

    private ScoreMod() {
    }

    /** Called by {@link ModInit} when the app starts. */
    static void init(final Context context) {
        if (context == null || !ModFlags.needsRuntime()) return;
        final Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        appContext = app;
        if (ModFlags.scoreMultiplier()) {
            multiplier = clamp(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat(KEY_MULTIPLIER, MIN));
        } else {
            multiplier = MIN;
        }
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
                    Log.e(TAG, "Mod: resume", t);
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
        if (ModFlags.keepScreenOn() && activity.getWindow() != null) {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if (ModFlags.needsPanel()) {
            attachTrigger(activity);
        }
        boolean autoInject = ModFlags.needsAutoJs() || (ModFlags.scoreMultiplier() && multiplier != MIN);
        if (autoInject && report == null) {
            injectTries = 0;
            MAIN.removeCallbacks(INJECT_LOOP);
            MAIN.postDelayed(INJECT_LOOP, INJECT_INITIAL_DELAY_MS);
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
        if (Float.isNaN(value) || Float.isInfinite(value) || value < MIN) return MIN;
        return Math.min(value, MAX);
    }

    static String format(float value) {
        if (value == Math.rint(value)) return "x" + (long) value;
        String s = String.format(Locale.US, "%.2f", value);
        while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
        return "x" + s;
    }

    // ---- Board tools ----

    static void rerollPieces() {
        Activity activity = gameActivity.get();
        if (activity == null) return;
        eval(activity, "try{if(window.__bbmod&&window.__bbmod.reroll)window.__bbmod.reroll();}catch(e){}");
    }

    static void clearBoard() {
        Activity activity = gameActivity.get();
        if (activity == null) return;
        eval(activity, "try{if(window.__bbmod&&window.__bbmod.clearBoard)window.__bbmod.clearBoard();}catch(e){}");
    }

    // ---- JS engine ----

    @SuppressWarnings("deprecation")
    private static int targetFps(Activity activity) {
        int fps = 60;
        try {
            WindowManager wm = activity.getWindowManager();
            Display display = wm != null ? wm.getDefaultDisplay() : null;
            if (display != null) {
                int rate = Math.round(display.getRefreshRate());
                if (rate > fps) fps = rate;
            }
        } catch (Throwable ignored) {
        }
        if (fps < 60) return 60;
        if (fps > 120) return 120;
        return fps;
    }

    private static String buildConfigJson(Activity activity) {
        float activeMult = ModFlags.scoreMultiplier() ? multiplier : MIN;
        return "{\"m\":" + activeMult
                + ",\"fps\":" + targetFps(activity)
                + ",\"f\":" + ModFlags.toJsJson() + "}";
    }

    /** Installs the enabled hooks and pushes the current config to the running game. */
    static void inject() {
        if (!ModFlags.needsJs()) return;
        Activity activity = gameActivity.get();
        if (activity == null) return;
        eval(activity, HOOK_SCRIPT.replace("__BBCFG__", buildConfigJson(activity)));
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
            Log.e(TAG, "Mod: " + engineError, t);
            return false;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                try {
                    evalString.invoke(null, js);
                } catch (Throwable t) {
                    engineError = "evalString a échoué (" + t.getClass().getSimpleName() + ")";
                    Log.e(TAG, "Mod: evalString", t);
                }
            }
        };
        if (!runOnGlThread(activity, task)) {
            engineError = "thread du moteur introuvable";
            Log.e(TAG, "Mod: " + engineError);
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
                        Log.e(TAG, "Mod: panel", t);
                    }
                }
            }
            // Not consumed: the touch goes on to the views below (game, settings button...).
            return false;
        }
    }

    // ---- Script injected in the JS engine. __BBCFG__ is replaced with the JSON config. ----

    private static final String HOOK_SCRIPT =
            "(function (CFG) {\n" +
            "  try {\n" +
            "    var g = typeof window !== 'undefined' ? window : globalThis;\n" +
            "    if (typeof cc === 'undefined' && typeof g.hs === 'undefined') return;\n" +
            "    var mod = g.__bbmod;\n" +
            "    if (mod && mod.v === 7) {\n" +
            "      mod.mult = CFG.m; mod.fps = CFG.fps; mod.f = CFG.f; mod.last = ''; mod.tick(); return;\n" +
            "    }\n" +
            "    if (mod && mod.timer) clearInterval(mod.timer);\n" +
            "    var BB = '__bbModHook';\n" +
            "    mod = g.__bbmod = {\n" +
            "      v: 7, mult: CFG.m, fps: CFG.fps, fpsApplied: 0, f: CFG.f,\n" +
            "      hooks: {}, nMoves: 0, calls: [], last: '', timer: null\n" +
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
            "      if (!obj) return false;\n" +
            "      try { obj[name] = fn; } catch (e) {}\n" +
            "      if (obj[name] === fn) return true;\n" +
            "      try {\n" +
            "        Object.defineProperty(obj, name, { value: fn, writable: true, configurable: true, enumerable: true });\n" +
            "        return obj[name] === fn;\n" +
            "      } catch (e) { return false; }\n" +
            "    }\n" +
            "    function wrapMethod(obj, name, factory) {\n" +
            "      if (!obj) return false;\n" +
            "      var orig = obj[name];\n" +
            "      if (typeof orig !== 'function') return false;\n" +
            "      if (orig[BB]) return true;\n" +
            "      var wrapped = factory(orig);\n" +
            "      wrapped[BB] = true;\n" +
            "      if (orig.__original_method__) wrapped.__original_method__ = orig.__original_method__;\n" +
            "      return setMethod(obj, name, wrapped);\n" +
            "    }\n" +
            "    function wrapInstanceMethod(inst, name, factory) {\n" +
            "      if (!inst) return false;\n" +
            "      var holder = Object.prototype.hasOwnProperty.call(inst, name) ? inst : Object.getPrototypeOf(inst);\n" +
            "      return wrapMethod(holder, name, factory);\n" +
            "    }\n" +
            "    function noopFactory() { return function () { return function bbNoop() {}; }; }\n" +
            "    function constFactory(val) { return function () { return function bbConst() { return val; }; }; }\n" +
            "    function resolveFactory(val) { return function () { return function bbResolve() { return Promise.resolve(val); }; }; }\n" +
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
            "    function replaceExportFn(hsKey, reqName, expKey, fn) {\n" +
            "      var ok = false;\n" +
            "      fn[BB] = true;\n" +
            "      try {\n" +
            "        if (g.hs && typeof g.hs[hsKey] === 'function') {\n" +
            "          if (g.hs[hsKey][BB] || setMethod(g.hs, hsKey, fn)) ok = true;\n" +
            "        }\n" +
            "      } catch (e) {}\n" +
            "      try {\n" +
            "        if (typeof g.__require === 'function') {\n" +
            "          var m = g.__require(reqName);\n" +
            "          if (m && typeof m[expKey] === 'function') {\n" +
            "            if (m[expKey][BB] || setMethod(m, expKey, fn)) ok = true;\n" +
            "          }\n" +
            "        }\n" +
            "      } catch (e) {}\n" +
            "      return ok;\n" +
            "    }\n" +
            "    function isRemoteUrl(u) {\n" +
            "      if (typeof u !== 'string') return false;\n" +
            "      return /^https?:\\/\\//i.test(u) && !/^https?:\\/\\/(127\\.0\\.0\\.1|localhost|\\[::1\\])(?::|\\/|$)/i.test(u);\n" +
            "    }\n" +
            "    // ---- 1. Score multiplier ----\n" +
            "    function wrapScoreGroup(ProxyClass, hookKey, label) {\n" +
            "      var proto = ProxyClass && ProxyClass.prototype;\n" +
            "      if (!proto) return;\n" +
            "      if (wrapMethod(proto, 'increaseScoreByRound', function (orig) {\n" +
            "        return function bbIncreaseScoreByRound() {\n" +
            "          var res = orig.apply(this, arguments);\n" +
            "          try {\n" +
            "            if (mod.mult !== 1 && res && typeof res === 'object') {\n" +
            "              var raw = 0, gain = 0, ks = ['baseScore', 'comboScore', 'screenScore', 'blockScore'];\n" +
            "              for (var i = 0; i < ks.length; i++) {\n" +
            "                var k = ks[i], v = res[k];\n" +
            "                if (typeof v === 'number' && isFinite(v) && v > 0) {\n" +
            "                  var mv = Math.round(v * mod.mult);\n" +
            "                  raw += v; gain += mv; res[k] = mv;\n" +
            "                }\n" +
            "              }\n" +
            "              if (gain !== raw) {\n" +
            "                mod.nMoves++;\n" +
            "                var cur = typeof res.curScore === 'number' && isFinite(res.curScore) ? res.curScore : 0;\n" +
            "                log(label + ' +' + raw + ' \\u21d2 +' + gain + ' (total ' + (cur + gain) + ')');\n" +
            "                scheduleReport();\n" +
            "              }\n" +
            "            }\n" +
            "          } catch (e) {}\n" +
            "          return res;\n" +
            "        };\n" +
            "      })) mod.hooks[hookKey] = true;\n" +
            "    }\n" +
            "    function applyScoreMultiplier() {\n" +
            "      wrapScoreGroup(getExport('ClassScore_Proxy', 'ClassScore_Proxy', 'ClassScore_Proxy'), 'classic', 'Classique');\n" +
            "      wrapScoreGroup(getExport('MergeBlocksScore_Proxy', 'MergeBlocksScore_Proxy', 'MergeBlocksScore_Proxy'), 'merge', 'Merge');\n" +
            "      var info = getExport('chapterScoreInfo', 'ChapterScoreInfo', 'chapterScoreInfo');\n" +
            "      if (info && wrapInstanceMethod(info, 'computeAddScore', function (orig) {\n" +
            "        return function bbChapterComputeAddScore() {\n" +
            "          var res = orig.apply(this, arguments);\n" +
            "          try {\n" +
            "            if (mod.mult !== 1 && res && typeof res === 'object') {\n" +
            "              var out = copyObj(res), rawAdd = res.addScore, newAdd = rawAdd;\n" +
            "              if (typeof rawAdd === 'number' && isFinite(rawAdd) && rawAdd > 0) {\n" +
            "                newAdd = Math.round(rawAdd * mod.mult); out.addScore = newAdd;\n" +
            "              }\n" +
            "              if (typeof res.showScore === 'number' && isFinite(res.showScore) && res.showScore > 0) {\n" +
            "                out.showScore = Math.round(res.showScore * mod.mult);\n" +
            "              }\n" +
            "              if (arguments.length >= 2 && arguments[1] && newAdd !== rawAdd) {\n" +
            "                mod.nMoves++;\n" +
            "                log('Aventure +' + rawAdd + ' \\u21d2 +' + newAdd);\n" +
            "                scheduleReport();\n" +
            "              }\n" +
            "              return out;\n" +
            "            }\n" +
            "          } catch (e) {}\n" +
            "          return res;\n" +
            "        };\n" +
            "      })) mod.hooks.chapter = true;\n" +
            "      var chProxy = getExport('ChapterScore_Proxy', 'ChapterScore_Proxy', 'ChapterScore_Proxy');\n" +
            "      if (chProxy && chProxy.prototype && wrapMethod(chProxy.prototype, 'applyScoreDelta', function (orig) {\n" +
            "        return function bbChapterApplyScoreDelta(e, delta, delay) {\n" +
            "          try {\n" +
            "            if (mod.mult !== 1 && delta && typeof delta === 'object' &&\n" +
            "                typeof delta.value === 'number' && isFinite(delta.value) && delta.value > 0) {\n" +
            "              var copy = copyObj(delta);\n" +
            "              copy.value = Math.round(delta.value * mod.mult);\n" +
            "              if (typeof delta.showValue === 'number' && isFinite(delta.showValue) && delta.showValue > 0) {\n" +
            "                copy.showValue = Math.round(delta.showValue * mod.mult);\n" +
            "              }\n" +
            "              return orig.call(this, e, copy, delay);\n" +
            "            }\n" +
            "          } catch (err) {}\n" +
            "          return orig.apply(this, arguments);\n" +
            "        };\n" +
            "      })) mod.hooks.chapterDelta = true;\n" +
            "    }\n" +
            "    // ---- 2. Unlimited revives ----\n" +
            "    function applyUnlimitedRevives() {\n" +
            "      var cr = getExport('ClassRevive_Proxy', 'ClassRevive_Proxy', 'ClassRevive_Proxy');\n" +
            "      if (cr && cr.prototype) {\n" +
            "        var ok = wrapMethod(cr.prototype, 'isTriggerRevive', constFactory(true));\n" +
            "        wrapMethod(cr.prototype, 'changeLastReviveResultAsync', resolveFactory(true));\n" +
            "        wrapMethod(cr.prototype, 'changeReviveByLastResult', constFactory(true));\n" +
            "        wrapMethod(cr.prototype, 'changeCanReviveByTrait', constFactory(true));\n" +
            "        wrapMethod(cr.prototype, 'doNotReviveByTrait', constFactory(true));\n" +
            "        if (ok) mod.hooks.unlimitedRevives = true;\n" +
            "      }\n" +
            "      var chr = getExport('ChapterRevive_Proxy', 'ChapterRevive_Proxy', 'ChapterRevive_Proxy');\n" +
            "      if (chr && chr.prototype) {\n" +
            "        var ok2 = wrapMethod(chr.prototype, 'isOpenRevive', constFactory(true));\n" +
            "        wrapMethod(chr.prototype, 'changeLastReviveResultAsync', resolveFactory(true));\n" +
            "        wrapMethod(chr.prototype, 'doNotReviveByTrait', constFactory(true));\n" +
            "        if (ok2) mod.hooks.unlimitedRevives = true;\n" +
            "      }\n" +
            "      var mr = getExport('MergeBlocksRevive_Proxy', 'MergeBlocksRevive_Proxy', 'MergeBlocksRevive_Proxy');\n" +
            "      if (mr && mr.prototype) {\n" +
            "        var ok3 = wrapMethod(mr.prototype, 'isTriggerRevive', constFactory(true));\n" +
            "        wrapMethod(mr.prototype, 'changeLastReviveResultAsync', resolveFactory(true));\n" +
            "        if (ok3) mod.hooks.unlimitedRevives = true;\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 3. No revive countdown ----\n" +
            "    function applyNoReviveCountdown() {\n" +
            "      var rv = getExport('Revive', 'Revive', 'default') || getExport('Revive', 'Revive', 'Revive');\n" +
            "      if (rv && rv.prototype) {\n" +
            "        var ok = wrapMethod(rv.prototype, 'updateSprNum', noopFactory());\n" +
            "        wrapMethod(rv.prototype, 'handleNumIdExceeded', noopFactory());\n" +
            "        wrapMethod(rv.prototype, 'playNumBoneAni', noopFactory());\n" +
            "        if (ok) mod.hooks.noReviveCountdown = true;\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 4. Keep combo streak ----\n" +
            "    function applyKeepCombo() {\n" +
            "      var bpt = getExport('BlocksProducerTouch', 'BlocksProducerTouch', 'BlocksProducerTouch');\n" +
            "      if (bpt && bpt.prototype && wrapMethod(bpt.prototype, 'computeContinuousEliminateTimes', function (orig) {\n" +
            "        return function bbComputeCombo() {\n" +
            "          return orig.call(this, 1e9);\n" +
            "        };\n" +
            "      })) mod.hooks.keepCombo = true;\n" +
            "    }\n" +
            "    // ---- 5. Fair pieces (disable rigged difficulty algorithms) ----\n" +
            "    function applyFairPieces() {\n" +
            "      var refPipe = getExport('ClassAlgorithmStrategyRefactored_Pipeline_Proxy',\n" +
            "        'ClassAlgorithmStrategyRefactored_Pipeline_Proxy', 'ClassAlgorithmStrategyRefactored_Pipeline_Proxy');\n" +
            "      if (refPipe && refPipe.prototype) {\n" +
            "        wrapMethod(refPipe.prototype, 'algoStrategyRefactoredIsOpen', constFactory(false));\n" +
            "      }\n" +
            "      var dealNames = [\n" +
            "        'ClassAlgorithmStrategy_Deal_Proxy', 'ClassAlgorithmStrategyIOS_Deal_Proxy',\n" +
            "        'MergeBlocksAlgorithmStrategy_Deal_Proxy', 'MergeBlocksAlgorithmStrategyIOS_Deal_Proxy'\n" +
            "      ];\n" +
            "      for (var i = 0; i < dealNames.length; i++) {\n" +
            "        var dn = dealNames[i], dp = getExport(dn, dn, dn);\n" +
            "        if (dp && dp.prototype) {\n" +
            "          var ok = wrapMethod(dp.prototype, 'triggerAlgorithm', noopFactory());\n" +
            "          wrapMethod(dp.prototype, 'postPreprocessing', noopFactory());\n" +
            "          if (ok) mod.hooks.fairPieces = true;\n" +
            "        }\n" +
            "      }\n" +
            "      var prio = getExport('ClassAlgorithmStrategy_Priority_Proxy',\n" +
            "        'ClassAlgorithmStrategy_Priority_Proxy', 'ClassAlgorithmStrategy_Priority_Proxy');\n" +
            "      if (prio && prio.prototype) {\n" +
            "        wrapMethod(prio.prototype, 'onAlgorithmStrategyPriority', noopFactory());\n" +
            "      }\n" +
            "      var repl = getExport('ClassAlgorithmStrategy_Replace_Proxy',\n" +
            "        'ClassAlgorithmStrategy_Replace_Proxy', 'ClassAlgorithmStrategy_Replace_Proxy');\n" +
            "      if (repl && repl.prototype) {\n" +
            "        var rMethods = ['addAlgorithmStrategy', 'preprocessingBaseAlgorithm',\n" +
            "          'preprocessingBaseAlgorithmAfter', 'preprocessingShangAlgorithm',\n" +
            "          'preprocessingBlankAlgorithm', 'preprocessingDiffAlgorithm', 'preprocessingAlgorithm'];\n" +
            "        for (var j = 0; j < rMethods.length; j++) wrapMethod(repl.prototype, rMethods[j], noopFactory());\n" +
            "      }\n" +
            "      var chDeal = getExport('ChapterAlgorithmStrategy_Deal_Proxy',\n" +
            "        'ChapterAlgorithmStrategy_Deal_Proxy', 'ChapterAlgorithmStrategy_Deal_Proxy');\n" +
            "      if (chDeal && chDeal.prototype) {\n" +
            "        var okCh = wrapMethod(chDeal.prototype, 'triggerAlgorithmTrait', noopFactory());\n" +
            "        wrapMethod(chDeal.prototype, 'postPreprocessing', noopFactory());\n" +
            "        if (okCh) mod.hooks.fairPieces = true;\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 6. Early board-clear +300 bonus ----\n" +
            "    function applyEarlyClearBonus() {\n" +
            "      var targets = [\n" +
            "        'ClassScore_Proxy', 'ClassBoardSplashAnimation_Proxy', 'MergeBlocksScore_Proxy'\n" +
            "      ];\n" +
            "      for (var i = 0; i < targets.length; i++) {\n" +
            "        var t = getExport(targets[i], targets[i], targets[i]);\n" +
            "        if (t && t.prototype && wrapMethod(t.prototype, 'isUnlockClearScreenEffect', constFactory(true))) {\n" +
            "          mod.hooks.earlyClearBonus = true;\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 7. Skip tutorial ----\n" +
            "    function applySkipTutorial() {\n" +
            "      var st = g.storage || getExport('storage', 'Storage', 'storage');\n" +
            "      if (st && typeof st.getItem === 'function' && typeof st.setItem === 'function') {\n" +
            "        try {\n" +
            "          if (st.getItem('classGuideStep', 0) < 3) st.setItem('classGuideStep', 3);\n" +
            "          if (!st.getItem('isFinishedGuide', false)) st.setItem('isFinishedGuide', true);\n" +
            "          if (st.getItem('mergeBlocksGuideStep', 0) < 3) st.setItem('mergeBlocksGuideStep', 3);\n" +
            "          if (!st.getItem('mergeBlocksIsFinishedGuide', false)) st.setItem('mergeBlocksIsFinishedGuide', true);\n" +
            "          mod.hooks.skipTutorial = true;\n" +
            "        } catch (e) {}\n" +
            "      }\n" +
            "      var guides = [\n" +
            "        getExport('classGuideInfo', 'ClassGuideInfo', 'classGuideInfo'),\n" +
            "        getExport('mergeBlocksGuideInfo', 'MergeBlocksGuideInfo', 'mergeBlocksGuideInfo')\n" +
            "      ];\n" +
            "      for (var i = 0; i < guides.length; i++) {\n" +
            "        var gi = guides[i];\n" +
            "        if (gi && !gi.__bbSkipGuide) {\n" +
            "          try {\n" +
            "            Object.defineProperty(gi, 'show', { get: function () { return false; }, configurable: true });\n" +
            "            Object.defineProperty(gi, 'isFinishedGuide', { get: function () { return true; }, configurable: true });\n" +
            "            gi.__bbSkipGuide = true;\n" +
            "            mod.hooks.skipTutorial = true;\n" +
            "          } catch (e) {}\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 8. Unlock high FPS ----\n" +
            "    function applyHighFps() {\n" +
            "      var target = mod.fps >= 60 ? mod.fps : 60;\n" +
            "      var dlp = getExport('Device_Low_Proxy', 'Device_Low_Proxy', 'Device_Low_Proxy');\n" +
            "      if (dlp && dlp.prototype) {\n" +
            "        if (wrapMethod(dlp.prototype, 'setFrameRate', function () {\n" +
            "          return function bbSetFrameRate() {\n" +
            "            try { if (typeof cc !== 'undefined' && cc.game && cc.game.setFrameRate) cc.game.setFrameRate(mod.fps); } catch (e) {}\n" +
            "          };\n" +
            "        })) mod.hooks.highFps = true;\n" +
            "      }\n" +
            "      var dli = getExport('deviceLowInfo', 'DeviceLowInfo', 'deviceLowInfo');\n" +
            "      if (dli) {\n" +
            "        if (wrapInstanceMethod(dli, 'getOriginalFrameRate', function () {\n" +
            "          return function bbGetFps() { return mod.fps; };\n" +
            "        })) mod.hooks.highFps = true;\n" +
            "        wrapInstanceMethod(dli, 'isLowDevice', constFactory(false));\n" +
            "        wrapInstanceMethod(dli, 'isLowDeviceByProps', constFactory(false));\n" +
            "        wrapInstanceMethod(dli, 'setDownSampleFactor', noopFactory());\n" +
            "      }\n" +
            "      if (mod.fpsApplied !== target && typeof cc !== 'undefined' && cc.game && typeof cc.game.setFrameRate === 'function') {\n" +
            "        try { cc.game.setFrameRate(target); mod.fpsApplied = target; mod.hooks.highFps = true; } catch (e) {}\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 9. Disable nag popups ----\n" +
            "    function applyDisablePopups() {\n" +
            "      var ui = getExport('UI', 'UI', 'UI');\n" +
            "      if (ui && wrapMethod(ui, 'show', function (orig) {\n" +
            "        return function bbUiShow(cfg) {\n" +
            "          try {\n" +
            "            if (cfg && typeof cfg === 'object') {\n" +
            "              var nm = cfg.name || '', url = cfg.url || '';\n" +
            "              if (nm === 'commentSkin' || nm === 'GLHallMoreGamesPopupView' ||\n" +
            "                  url.indexOf('commentSkin') !== -1 || url.indexOf('MoreGames') !== -1) {\n" +
            "                return Promise.resolve({ active: false, getComponent: function () { return { setState: function () {} }; } });\n" +
            "              }\n" +
            "            }\n" +
            "          } catch (e) {}\n" +
            "          return orig.apply(this, arguments);\n" +
            "        };\n" +
            "      })) mod.hooks.disablePopups = true;\n" +
            "      var nc = getExport('NativeComment', 'NativeComment', 'NativeComment');\n" +
            "      if (nc && wrapMethod(nc, 'callNativeComment', noopFactory())) mod.hooks.disablePopups = true;\n" +
            "      var np = getExport('NativePush', 'NativePush', 'NativePush');\n" +
            "      if (np) {\n" +
            "        wrapMethod(np, 'addPushTask', noopFactory());\n" +
            "        wrapMethod(np, 'addPushReplace', constFactory(true));\n" +
            "        wrapMethod(np, 'addPushMore', noopFactory());\n" +
            "        wrapMethod(np, 'callNativeSetPushYAZ', noopFactory());\n" +
            "      }\n" +
            "      var cs = getExport('CommentSkin_proxy', 'CommentSkin_proxy', 'CommentSkin_proxy');\n" +
            "      if (cs && cs.prototype) {\n" +
            "        var csM = ['onResultPanelShow', 'onGameEnd', 'onEncouragePlayHighScore', 'onClassGameShow', 'onChapterGameShow'];\n" +
            "        for (var i = 0; i < csM.length; i++) wrapMethod(cs.prototype, csM[i], noopFactory());\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 10. Block hot updates ----\n" +
            "    function applyBlockHotUpdates() {\n" +
            "      var hu = getExport('HotUpdate_Proxy', 'HotUpdate_Proxy', 'HotUpdate_Proxy');\n" +
            "      if (hu && hu.prototype) {\n" +
            "        var blockHu = function () {\n" +
            "          return function bbBlockHotUpdate() {\n" +
            "            try { if (typeof this.dispatchFailEvent === 'function') this.dispatchFailEvent(0, 'blocked'); } catch (e) {}\n" +
            "            return Promise.resolve();\n" +
            "          };\n" +
            "        };\n" +
            "        if (wrapMethod(hu.prototype, 'checkUpdate', blockHu)) mod.hooks.blockHotUpdates = true;\n" +
            "        wrapMethod(hu.prototype, 'startUpdate', blockHu);\n" +
            "      }\n" +
            "      var rl = getExport('ResLoader', 'ResLoader', 'ResLoader');\n" +
            "      if (rl && wrapMethod(rl, 'setCustomRemoteBundle', noopFactory())) mod.hooks.blockHotUpdates = true;\n" +
            "    }\n" +
            "    // ---- 11. Disable ML profiling ----\n" +
            "    function applyDisableMlProfiling() {\n" +
            "      if (replaceExportFn('XGBoostRegressionPredict', 'XGBoostRegressionModel', 'XGBoostRegressionPredict', function () { return 0; })) {\n" +
            "        mod.hooks.disableMlProfiling = true;\n" +
            "      }\n" +
            "      if (replaceExportFn('XGBoostClassifyPredict', 'XGBoostRegressionModel', 'XGBoostClassifyPredict', function () { return null; })) {\n" +
            "        mod.hooks.disableMlProfiling = true;\n" +
            "      }\n" +
            "      var mlRet = getExport('mlRetentionInfo', 'MLRetentionInfo', 'mlRetentionInfo');\n" +
            "      if (mlRet && wrapInstanceMethod(mlRet, 'isCanWork', constFactory(false))) mod.hooks.disableMlProfiling = true;\n" +
            "      var mlRetP = getExport('MLRetention_Proxy', 'MLRetention_Proxy', 'MLRetention_Proxy');\n" +
            "      if (mlRetP && mlRetP.prototype) wrapMethod(mlRetP.prototype, 'receivedEvents', noopFactory());\n" +
            "      var ecpmInfo = getExport('modelServerEcpmInfo', 'ModelServerEcpmInfo', 'modelServerEcpmInfo');\n" +
            "      if (ecpmInfo && wrapInstanceMethod(ecpmInfo, 'isEnabled', constFactory(false))) mod.hooks.disableMlProfiling = true;\n" +
            "      var mlProxies = ['ModelServer_Ecpm_Proxy', 'ClassEcpmPlayer_Proxy', 'ClassGBM_Proxy'];\n" +
            "      for (var i = 0; i < mlProxies.length; i++) {\n" +
            "        var p = getExport(mlProxies[i], mlProxies[i], mlProxies[i]);\n" +
            "        if (p && p.prototype && wrapMethod(p.prototype, 'receivedEvents', noopFactory())) {\n" +
            "          mod.hooks.disableMlProfiling = true;\n" +
            "        }\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 12. Offline mode ----\n" +
            "    function applyOfflineMode() {\n" +
            "      if (typeof g.XMLHttpRequest === 'function' && g.XMLHttpRequest.prototype) {\n" +
            "        var xp = g.XMLHttpRequest.prototype;\n" +
            "        if (wrapMethod(xp, 'open', function (orig) {\n" +
            "          return function bbXhrOpen(method, url) {\n" +
            "            if (isRemoteUrl(url)) {\n" +
            "              this.__bbOff = true;\n" +
            "              this.setRequestHeader = function () {};\n" +
            "              this.abort = function () {};\n" +
            "              return;\n" +
            "            }\n" +
            "            this.__bbOff = false;\n" +
            "            return orig.apply(this, arguments);\n" +
            "          };\n" +
            "        })) mod.hooks.offlineMode = true;\n" +
            "        wrapMethod(xp, 'send', function (orig) {\n" +
            "          return function bbXhrSend() {\n" +
            "            if (this.__bbOff) {\n" +
            "              var self = this;\n" +
            "              var fail = function () {\n" +
            "                try { if (typeof self.onerror === 'function') self.onerror(new Error('offline')); } catch (e) {}\n" +
            "                try { if (typeof self.onloadend === 'function') self.onloadend(); } catch (e) {}\n" +
            "              };\n" +
            "              if (typeof setTimeout === 'function') setTimeout(fail, 0); else fail();\n" +
            "              return;\n" +
            "            }\n" +
            "            return orig.apply(this, arguments);\n" +
            "          };\n" +
            "        });\n" +
            "      }\n" +
            "      if (typeof g.fetch === 'function' && !g.fetch[BB]) {\n" +
            "        var origFetch = g.fetch;\n" +
            "        var wrappedFetch = function bbFetch(input) {\n" +
            "          var u = typeof input === 'string' ? input : (input && input.url ? input.url : '');\n" +
            "          if (isRemoteUrl(u)) return Promise.reject(new Error('offline'));\n" +
            "          return origFetch.apply(this, arguments);\n" +
            "        };\n" +
            "        wrappedFetch[BB] = true;\n" +
            "        if (setMethod(g, 'fetch', wrappedFetch)) mod.hooks.offlineMode = true;\n" +
            "      }\n" +
            "      var http = getExport('http', 'Http', 'http');\n" +
            "      if (http) {\n" +
            "        if (wrapInstanceMethod(http, 'request', function (orig) {\n" +
            "          return function bbHttpReq(url, data, onOk, onErr) {\n" +
            "            if (isRemoteUrl(url)) {\n" +
            "              if (typeof onErr === 'function') {\n" +
            "                if (typeof setTimeout === 'function') setTimeout(function () { onErr('offline'); }, 0);\n" +
            "                else onErr('offline');\n" +
            "              }\n" +
            "              return;\n" +
            "            }\n" +
            "            return orig.apply(this, arguments);\n" +
            "          };\n" +
            "        })) mod.hooks.offlineMode = true;\n" +
            "        wrapInstanceMethod(http, 'requestAsync', function (orig) {\n" +
            "          return function bbHttpReqAsync(url) {\n" +
            "            if (isRemoteUrl(url)) return Promise.reject(new Error('offline'));\n" +
            "            return orig.apply(this, arguments);\n" +
            "          };\n" +
            "        });\n" +
            "      }\n" +
            "    }\n" +
            "    // ---- 13. Board tools (reroll pieces & clear board) ----\n" +
            "    function findProxy(ProxyClass) {\n" +
            "      if (!ProxyClass) return null;\n" +
            "      var em = getExport('EventManager', 'EventManager', 'EventManager');\n" +
            "      var evs = em && (em.events || em._events);\n" +
            "      if (!evs || typeof evs.forEach !== 'function') return null;\n" +
            "      var found = null;\n" +
            "      evs.forEach(function (list) {\n" +
            "        if (found || !list) return;\n" +
            "        for (var i = 0; i < list.length; i++) {\n" +
            "          var p = list[i] && list[i].proxy;\n" +
            "          if (p && p instanceof ProxyClass) { found = p; return; }\n" +
            "        }\n" +
            "      });\n" +
            "      return found;\n" +
            "    }\n" +
            "    function activeMode() {\n" +
            "      var gi = getExport('gameInfo', 'GameInfo', 'gameInfo');\n" +
            "      return gi && gi.gameMode ? gi.gameMode : 'class';\n" +
            "    }\n" +
            "    function emptyBoard() {\n" +
            "      var b = [];\n" +
            "      for (var r = 0; r < 8; r++) {\n" +
            "        var row = [];\n" +
            "        for (var c = 0; c < 8; c++) row.push(-1);\n" +
            "        b.push(row);\n" +
            "      }\n" +
            "      return b;\n" +
            "    }\n" +
            "    mod.reroll = function () {\n" +
            "      try {\n" +
            "        if (!mod.f || !mod.f.bt) return false;\n" +
            "        var mode = activeMode();\n" +
            "        var name = mode === 'journey' ? 'ChapterBlocksProducer_Proxy'\n" +
            "          : mode === 'mergeBlocks' ? 'MergeBlocksBlocksProducer_Proxy'\n" +
            "          : 'ClassBlocksProducer_Proxy';\n" +
            "        var Cls = getExport(name, name, name);\n" +
            "        var proxy = findProxy(Cls);\n" +
            "        if (!proxy || typeof proxy.requestBlocksProducer !== 'function') {\n" +
            "          log('Reroll indisponible hors partie'); scheduleReport(); return false;\n" +
            "        }\n" +
            "        var ast = getExport('ALGO_STRATEGY_TYPE', 'AlgorithmStrategyType', 'ALGO_STRATEGY_TYPE');\n" +
            "        var def = ast && ast.DEFAULT !== undefined ? ast.DEFAULT : 0;\n" +
            "        proxy.requestBlocksProducer({ clearScreen: false, strategyState: def, needAlgorithmStrategyRequest: true });\n" +
            "        log('Nouvelles pi\\u00e8ces g\\u00e9n\\u00e9r\\u00e9es');\n" +
            "        scheduleReport();\n" +
            "        return true;\n" +
            "      } catch (e) { return false; }\n" +
            "    };\n" +
            "    mod.clearBoard = function () {\n" +
            "      try {\n" +
            "        if (!mod.f || !mod.f.bt) return false;\n" +
            "        var em = getExport('EventManager', 'EventManager', 'EventManager');\n" +
            "        var Evt = getExport('E_Board_GmRender', 'E_Board_GmRender', 'E_Board_GmRender');\n" +
            "        if (!em || typeof em.dispatchModuleEvent !== 'function' || !Evt) {\n" +
            "          log('Plateau indisponible hors partie'); scheduleReport(); return false;\n" +
            "        }\n" +
            "        em.dispatchModuleEvent(new Evt(emptyBoard()));\n" +
            "        var mode = activeMode();\n" +
            "        var valName = mode === 'journey' ? 'E_ChapterBoard_CanPutValidateStart'\n" +
            "          : mode === 'mergeBlocks' ? 'E_MergeBlocksBoard_CanPutValidateStart'\n" +
            "          : 'E_ClassBoard_CanPutValidateStart';\n" +
            "        var ValEvt = getExport(valName, valName, valName);\n" +
            "        if (ValEvt) {\n" +
            "          var fire = function () { try { em.dispatchModuleEvent(new ValEvt()); } catch (e) {} };\n" +
            "          if (typeof setTimeout === 'function') setTimeout(fire, 0); else fire();\n" +
            "        }\n" +
            "        log('Plateau vid\\u00e9');\n" +
            "        scheduleReport();\n" +
            "        return true;\n" +
            "      } catch (e) { return false; }\n" +
            "    };\n" +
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
            "        var modes = [], feats = [];\n" +
            "        if (mod.hooks.classic) modes.push('Classique');\n" +
            "        if (mod.hooks.chapter) modes.push('Aventure');\n" +
            "        if (mod.hooks.merge) modes.push('Merge');\n" +
            "        if (mod.hooks.unlimitedRevives) feats.push('Revives \\u221e');\n" +
            "        if (mod.hooks.noReviveCountdown) feats.push('Sans timer revive');\n" +
            "        if (mod.hooks.keepCombo) feats.push('Combo infini');\n" +
            "        if (mod.hooks.fairPieces) feats.push('Pi\\u00e8ces \\u00e9quitables');\n" +
            "        if (mod.hooks.boardTools) feats.push('Outils plateau');\n" +
            "        if (mod.hooks.earlyClearBonus) feats.push('Bonus +300');\n" +
            "        if (mod.hooks.skipTutorial) feats.push('Sans tuto');\n" +
            "        if (mod.hooks.highFps) feats.push(mod.fps + ' FPS');\n" +
            "        if (mod.hooks.disablePopups) feats.push('Sans popups');\n" +
            "        if (mod.hooks.blockHotUpdates) feats.push('Sans hot-update');\n" +
            "        if (mod.hooks.disableMlProfiling) feats.push('Sans ML');\n" +
            "        if (mod.hooks.offlineMode) feats.push('Hors-ligne');\n" +
            "        var sc = readScore();\n" +
            "        var msg = JSON.stringify({\n" +
            "          v: 7, m: mod.mult, h: modes, a: feats, n: mod.nMoves, s: sc[0], b: sc[1], k: mod.calls\n" +
            "        });\n" +
            "        if (msg === mod.last) return;\n" +
            "        mod.last = msg;\n" +
            "        try {\n" +
            "          jsb.reflection.callStaticMethod('app/blockblast/extension/ScoreMod', 'onJsReport', '(Ljava/lang/String;)V', msg);\n" +
            "        } catch (e) { console.log('[bbmod] ' + msg); }\n" +
            "      } catch (e) {}\n" +
            "    }\n" +
            "    mod.tick = function () {\n" +
            "      var f = mod.f || {};\n" +
            "      try { if (f.sm) applyScoreMultiplier(); } catch (e) {}\n" +
            "      try { if (f.ur) applyUnlimitedRevives(); } catch (e) {}\n" +
            "      try { if (f.nr) applyNoReviveCountdown(); } catch (e) {}\n" +
            "      try { if (f.kc) applyKeepCombo(); } catch (e) {}\n" +
            "      try { if (f.fp) applyFairPieces(); } catch (e) {}\n" +
            "      try { if (f.ec) applyEarlyClearBonus(); } catch (e) {}\n" +
            "      try { if (f.st) applySkipTutorial(); } catch (e) {}\n" +
            "      try { if (f.hf) applyHighFps(); } catch (e) {}\n" +
            "      try { if (f.dp) applyDisablePopups(); } catch (e) {}\n" +
            "      try { if (f.hu) applyBlockHotUpdates(); } catch (e) {}\n" +
            "      try { if (f.ml) applyDisableMlProfiling(); } catch (e) {}\n" +
            "      try { if (f.om) applyOfflineMode(); } catch (e) {}\n" +
            "      try {\n" +
            "        if (f.bt && getExport('EventManager', 'EventManager', 'EventManager') &&\n" +
            "            getExport('E_Board_GmRender', 'E_Board_GmRender', 'E_Board_GmRender')) {\n" +
            "          mod.hooks.boardTools = true;\n" +
            "        }\n" +
            "      } catch (e) {}\n" +
            "      report();\n" +
            "    };\n" +
            "    mod.tick();\n" +
            "    mod.timer = setInterval(mod.tick, 1500);\n" +
            "  } catch (e) { console.log('[bbmod] ' + e); }\n" +
            "})(__BBCFG__);\n";
}
