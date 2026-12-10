/*
 * Block Blast patches (Morphe). Licensed under the GNU General Public License v3.0.
 */
package app.blockblast.extension;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Hidden settings and rescue tools panel, drawn over the game after 5 top-right taps. */
final class ScorePanel {
    private static final Object PANEL_TAG = "blockblast_patches_panel";
    private static final float[] PRESETS = {1f, 2f, 5f, 10f};
    private static final int SLIDER_MAX = 100;

    private static final int COLOR_CARD = 0xF0202233;
    private static final int COLOR_BUTTON = 0xFF3B6FE0;
    private static final int COLOR_TOOL = 0xFF2B8A6E;
    private static final int COLOR_DANGER = 0xFFC0392B;
    private static final int COLOR_SELECTED = 0xFFFFB300;
    private static final int COLOR_SECONDARY = 0xFF4A4D63;

    private static final String PAUSE_JS =
            "try{if(typeof cc!=='undefined'){window.__bbmodPaused=cc.director.isPaused();cc.director.pause();}}catch(e){}";
    private static final String RESUME_JS =
            "try{if(typeof cc!=='undefined'&&!window.__bbmodPaused){cc.director.resume();}}catch(e){}";

    private final Activity activity;
    private final FrameLayout root;
    private final boolean hasScore;
    private final boolean hasBoardTools;
    private final TextView value;
    private final TextView[] presetButtons;
    private final SeekBar slider;
    private final EditText input;
    private final TextView status;
    private boolean updating;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            updateStatus();
            if (root.getParent() != null) root.postDelayed(this, 1000);
        }
    };

    static void show(Activity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(PANEL_TAG) != null) return;
        new ScorePanel(activity).open(decor);
    }

    private ScorePanel(Activity activity) {
        this.activity = activity;
        this.hasScore = ModFlags.scoreMultiplier();
        this.hasBoardTools = ModFlags.boardTools();

        root = new FrameLayout(activity) {
            @Override
            public boolean dispatchKeyEvent(KeyEvent event) {
                if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP) close();
                    return true;
                }
                return super.dispatchKeyEvent(event);
            }

            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                removeCallbacks(refresh);
            }
        };
        root.setTag(PANEL_TAG);
        root.setBackgroundColor(0x99000000);
        root.setClickable(true); // The game gets no touch while the panel is open.
        root.setFocusableInTouchMode(true);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        card.setBackgroundDrawable(rounded(COLOR_CARD, 16));
        card.setClickable(true);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(dp(304),
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(card, cardParams);

        String titleText = hasScore && hasBoardTools
                ? "Block Blast Mod"
                : hasBoardTools ? "Outils de plateau" : "Multiplicateur de score";
        TextView title = text(titleText, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        if (hasScore) {
            value = text("", 30);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setGravity(Gravity.CENTER);
            card.addView(value, matchWidth(dp(8)));

            presetButtons = new TextView[PRESETS.length];
            LinearLayout presets = new LinearLayout(activity);
            presets.setOrientation(LinearLayout.HORIZONTAL);
            for (int i = 0; i < PRESETS.length; i++) {
                final float preset = PRESETS[i];
                TextView button = button(ScoreMod.format(preset), COLOR_BUTTON);
                button.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        apply(preset);
                    }
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1f);
                if (i > 0) params.leftMargin = dp(6);
                presets.addView(button, params);
                presetButtons[i] = button;
            }
            card.addView(presets, matchWidth(dp(8)));

            slider = new SeekBar(activity);
            slider.setMax(SLIDER_MAX - 1);
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && !updating) apply(progress + 1);
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                }
            });
            card.addView(slider, matchWidth(dp(12)));

            LinearLayout free = new LinearLayout(activity);
            free.setOrientation(LinearLayout.HORIZONTAL);
            free.setGravity(Gravity.CENTER_VERTICAL);
            input = new EditText(activity);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            input.setImeOptions(EditorInfo.IME_ACTION_DONE);
            input.setSingleLine(true);
            input.setHint("1 à " + (int) ScoreMod.MAX);
            input.setTextColor(Color.WHITE);
            input.setHintTextColor(0xFF9EA2B8);
            input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                @Override
                public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                    applyInput();
                    return true;
                }
            });
            free.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView ok = button("OK", COLOR_BUTTON);
            ok.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyInput();
                }
            });
            LinearLayout.LayoutParams okParams = new LinearLayout.LayoutParams(dp(56), dp(40));
            okParams.leftMargin = dp(6);
            free.addView(ok, okParams);
            card.addView(free, matchWidth(dp(4)));
        } else {
            value = null;
            presetButtons = null;
            slider = null;
            input = null;
        }

        if (hasBoardTools) {
            LinearLayout tools = new LinearLayout(activity);
            tools.setOrientation(LinearLayout.HORIZONTAL);
            TextView reroll = button("Nouvelles pièces", COLOR_TOOL);
            reroll.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            reroll.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                    ScoreMod.rerollPieces();
                }
            });
            tools.addView(reroll, new LinearLayout.LayoutParams(0, dp(42), 1f));
            TextView clear = button("Vider plateau", COLOR_DANGER);
            clear.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    close();
                    ScoreMod.clearBoard();
                }
            });
            LinearLayout.LayoutParams clearParams = new LinearLayout.LayoutParams(0, dp(42), 1f);
            clearParams.leftMargin = dp(8);
            tools.addView(clear, clearParams);
            card.addView(tools, matchWidth(dp(10)));
        }

        status = text("", 12);
        status.setTextColor(0xFFB8BCD0);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(status);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        scrollParams.topMargin = dp(10);
        card.addView(scroll, scrollParams);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        if (hasScore) {
            TextView reset = button("Reset", COLOR_SECONDARY);
            reset.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    apply(ScoreMod.MIN);
                }
            });
            actions.addView(reset, new LinearLayout.LayoutParams(0, dp(44), 1f));
        }
        TextView close = button("Fermer", COLOR_BUTTON);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
        if (hasScore) closeParams.leftMargin = dp(8);
        actions.addView(close, closeParams);
        card.addView(actions, matchWidth(dp(12)));
    }

    private void open(ViewGroup decor) {
        decor.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.bringToFront();
        root.requestFocus();
        updateValue();
        ScoreMod.eval(activity, PAUSE_JS);
        ScoreMod.inject();
        root.post(refresh);
    }

    private void close() {
        hideKeyboard();
        root.removeCallbacks(refresh);
        ViewGroup parent = (ViewGroup) root.getParent();
        if (parent != null) parent.removeView(root);
        ScoreMod.eval(activity, RESUME_JS);
    }

    private void apply(float multiplier) {
        ScoreMod.set(multiplier);
        updateValue();
    }

    private void applyInput() {
        if (input == null) return;
        String raw = input.getText().toString().trim().replace(',', '.');
        if (raw.length() == 0) return;
        try {
            apply(Float.parseFloat(raw));
            input.setText("");
            hideKeyboard();
        } catch (NumberFormatException e) {
            input.setError("Nombre invalide");
        }
    }

    private void updateValue() {
        if (hasScore) {
            float m = ScoreMod.get();
            value.setText(ScoreMod.format(m));
            updating = true;
            slider.setProgress(Math.max(0, Math.min(SLIDER_MAX, Math.round(m))) - 1);
            updating = false;
            for (int i = 0; i < PRESETS.length; i++) {
                presetButtons[i].setBackgroundDrawable(rounded(PRESETS[i] == m ? COLOR_SELECTED : COLOR_BUTTON, 10));
            }
        }
        updateStatus();
    }

    private void updateStatus() {
        status.setText(buildReport());
    }

    private String buildReport() {
        StringBuilder sb = new StringBuilder();
        String error = ScoreMod.engineError;
        String report = ScoreMod.report;
        if (error != null) return sb.append("Moteur : ").append(error).toString();
        if (report == null) return sb.append("Moteur : en attente du jeu").toString();
        try {
            JSONObject json = new JSONObject(report);
            sb.append("Moteur OK");
            if (hasScore) {
                float mult = (float) json.optDouble("m", 1);
                sb.append(" · ").append(ScoreMod.format(mult));
            }
            sb.append(" (v").append(json.optInt("v", 0)).append(')');

            if (hasScore) {
                JSONArray modes = json.optJSONArray("h");
                if (modes != null && modes.length() > 0) {
                    sb.append("\nScore : ");
                    for (int i = 0; i < modes.length(); i++) {
                        if (i > 0) sb.append(", ");
                        sb.append(modes.getString(i));
                    }
                } else {
                    sb.append("\nScore : en attente d'une partie");
                }
                float mult = (float) json.optDouble("m", 1);
                if (mult == ScoreMod.MIN) {
                    sb.append("\nInactif à x1 (choisis un multiplicateur)");
                }
            }

            JSONArray feats = json.optJSONArray("a");
            if (feats != null && feats.length() > 0) {
                sb.append("\nMods : ");
                for (int i = 0; i < feats.length(); i++) {
                    if (i > 0) sb.append(", ");
                    sb.append(feats.getString(i));
                }
            }

            if (!json.isNull("s") && json.has("s")) {
                sb.append("\nPoints : ").append(json.opt("s"));
                if (!json.isNull("b") && json.has("b")) {
                    sb.append(" · Meilleur : ").append(json.opt("b"));
                }
            }

            int moves = json.optInt("n", 0);
            if (moves > 0) {
                sb.append("\nCoups multipliés : ").append(moves);
            }

            JSONArray calls = json.optJSONArray("k");
            if (calls != null && calls.length() > 0) {
                for (int i = calls.length() - 1; i >= 0; i--) {
                    sb.append("\n• ").append(calls.getString(i));
                }
            }
        } catch (Exception e) {
            sb.append("Rapport illisible");
        }
        return sb.toString();
    }

    private void hideKeyboard() {
        if (input == null) return;
        InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
    }

    // ---- View helpers ----

    private int dp(float value) {
        return ScoreMod.dp(activity, value);
    }

    private TextView text(String s, float sp) {
        TextView view = new TextView(activity);
        view.setText(s);
        view.setTextColor(Color.WHITE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return view;
    }

    private TextView button(String label, int color) {
        TextView view = text(label, 15);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundDrawable(rounded(color, 10));
        view.setClickable(true);
        return view;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radiusDp));
        return drawable;
    }

    private static LinearLayout.LayoutParams matchWidth(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        return params;
    }
}
