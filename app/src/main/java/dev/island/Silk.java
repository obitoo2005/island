package dev.island;

import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;

/** Shared chrome for the application only. Nothing here runs in the overlay service. */
public final class Silk {
    public static final int PAPER = 0xfff8f7f5,
            INK = 0xff101010,
            BODY = 0xff555352,
            RED = 0xffe52613,
            LINK = 0xffb42010,
            BLUSH = 0xffffe1dd,
            RULE = 0xffdfddda;

    private Silk() {}

    static int dp(Context c, float d) {
        return Math.round(c.getResources().getDisplayMetrics().density * d);
    }

    static boolean motion(Context c) {
        return ValueAnimator.areAnimatorsEnabled()
                && !IslandConfig.prefs(c).getBoolean(MotionStyle.REDUCE, false)
                && IslandConfig.prefs(c).getInt(MotionStyle.SPEED, 1) != 3;
    }

    static GradientDrawable shape(Context c, int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        return d;
    }

    static Drawable icon(Context c, int res, int color, int size) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(c, size), dp(c, size));
        return d;
    }

    static TextView label(Context c, String s, int size, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        v.setLetterSpacing(-.022f);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static LinearLayout.LayoutParams share() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    public static void press(View v) {
        if (!motion(v.getContext())) {
            v.setStateListAnimator(null);
            return;
        }
        StateListAnimator list = new StateListAnimator();
        for (boolean down : new boolean[] {true, false}) {
            float s = down ? .96f : 1;
            list.addState(
                    down ? new int[] {android.R.attr.state_pressed} : new int[] {},
                    ObjectAnimator.ofPropertyValuesHolder(
                                    v,
                                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, s),
                                    android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, s))
                            .setDuration(down ? 75 : 145));
        }
        v.setStateListAnimator(list);
    }

    public static void enter(View v) {
        if (!motion(v.getContext())) return;
        v.setAlpha(.35f);
        v.setTranslationY(dp(v.getContext(), 10));
        v.animate()
                .translationY(0)
                .alpha(1)
                .setDuration(205)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    static void disclose(View v, boolean open) {
        if (((View) v.getParent()).isLaidOut() && motion(v.getContext())) {
            android.transition.TransitionManager.beginDelayedTransition(
                    (ViewGroup) v.getParent(),
                    new android.transition.AutoTransition().setDuration(80));
        }
        v.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) enter(v);
    }

    public static void toggle(Switch v, boolean large) {
        Context c = v.getContext();
        int h = dp(c, large ? 32 : 26);
        GradientDrawable track = shape(c, 0xffffffff, 40);
        track.setSize(h * 2, h);
        v.setTrackDrawable(track);
        v.setTrackTintList(
                new ColorStateList(
                        new int[][] {{android.R.attr.state_checked}, {}},
                        new int[] {RED, 0xffbcbcb9}));
        GradientDrawable knob = shape(c, 0xffffffff, 40);
        knob.setSize(h - dp(c, 6), h - dp(c, 6));
        LayerDrawable thumb = new LayerDrawable(new Drawable[] {knob});
        int inset = dp(c, 3);
        thumb.setLayerInset(0, inset, inset, inset, inset);
        v.setThumbDrawable(thumb);
        v.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        v.setSplitTrack(false);
        v.setSwitchMinWidth(h * 2);
        v.setShowText(false);
        v.setOnClickListener(
                b -> {
                    if (!motion(c)) b.jumpDrawablesToCurrentState();
                });
    }

    public static android.app.AlertDialog.Builder sheet(Activity a) {
        return new android.app.AlertDialog.Builder(
                a, motion(a) ? R.style.SilkDialog : R.style.SilkDialogStill) {
            @Override
            public android.app.AlertDialog create() {
                android.app.AlertDialog dialog = super.create();
                if (a.getResources().getConfiguration().orientation
                        == android.content.res.Configuration.ORIENTATION_PORTRAIT) {
                    Window window = dialog.getWindow();
                    window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    WindowManager.LayoutParams position = window.getAttributes();
                    position.y = dp(a, 14);
                    window.setAttributes(position);
                }
                return dialog;
            }
        };
    }

    static void slide(View v, boolean tracking) {
        if (!motion(v.getContext())) return;
        v.animate()
                .scaleX(tracking ? 1.06f : 1f)
                .scaleY(tracking ? 1.06f : 1f)
                .setDuration(tracking ? 95 : 145)
                .start();
    }

    static void open(Activity a, String target) {
        a.startActivity(new Intent(a, SettingsActivity.class).putExtra("screen", target));
        if (!motion(a)) a.overridePendingTransition(0, 0);
        else a.overridePendingTransition(R.anim.silk_arrive, android.R.anim.fade_out);
    }

    static void mount(Activity a, ScrollView scroll, int selected) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        PageInsets.apply(root);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout dock = row(a);
        dock.setBackground(shape(a, 0xff0a0a0a, 48));
        dock.setElevation(dp(a, 6));
        dock.setPadding(dp(a, 4), dp(a, 3), dp(a, 4), dp(a, 3));
        int pad = dp(a, 18);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(pad, dp(a, 8), pad, dp(a, 12));
        root.addView(dock, params);
        String[] labels = {"Island", "Design", "Settings"};
        int[] ids = {R.id.island_tab, R.id.design_tab, R.id.customize};
        int[] icons = {R.drawable.silk_capsule, R.drawable.ic_controls, R.drawable.silk_gear};
        for (int i = 0; i < 3; i++) {
            boolean active = selected == i;
            Button b = new Button(a, null, 0, R.style.AccessButton);
            b.setText(labels[i]);
            b.setLetterSpacing(-.025f);
            b.setTextSize(16);
            b.setTextColor(0xffffffff);
            b.setId(ids[i]);
            if (i == 2) b.setContentDescription(a.getString(R.string.customize));
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setMinHeight(dp(a, 50));
            int start =
                    Math.max(
                            dp(a, 5),
                            Math.round(
                                    (Math.min(Compat.currentBounds(a).width(), dp(a, 560))
                                                            - dp(a, 44))
                                                    / 6f
                                            - (b.getPaint().measureText(labels[i])
                                                            + dp(a, active ? 14 : 26))
                                                    * .5f));
            b.setPadding(start, 0, dp(a, 4), 0);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setSelected(active);
            if (active) b.setTypeface(Typeface.DEFAULT_BOLD);
            Drawable mark = icon(a, icons[i], 0xffffffff, 21);
            if (active) {
                mark = shape(a, RED, 12);
                mark.setBounds(0, 0, dp(a, 9), dp(a, 9));
            }
            b.setCompoundDrawablesRelative(mark, null, null, null);
            b.setCompoundDrawablePadding(dp(a, 5));
            b.addOnLayoutChangeListener(
                    (v, l, t, r, bt, ol, ot, or, ob) -> {
                        int room = r - l - b.getPaddingLeft() - b.getPaddingRight();
                        if (room > 0
                                && b.getPaint().measureText(b.getText().toString())
                                                + dp(a, active ? 14 : 26)
                                        > room + dp(a, 1)) {
                            b.setPadding(dp(a, 3), 0, dp(a, 3), 0);
                            b.setGravity(Gravity.CENTER);
                            b.setCompoundDrawables(null, null, null, null);
                            b.setTextColor(active ? 0xffff8878 : 0xffffffff);
                        }
                    });
            int tab = i;
            b.setOnClickListener(
                    v -> {
                        if (active) {
                            if (motion(a)) scroll.smoothScrollTo(0, 0);
                            else scroll.scrollTo(0, 0);
                            return;
                        }
                        if (tab != 0) open(a, tab == 1 ? "DESIGN" : "HOME");
                        if (selected != 0) a.finish();
                    });
            press(b);
            dock.addView(b, share());
        }
        a.setContentView(root);
        enter(scroll);
    }
}
