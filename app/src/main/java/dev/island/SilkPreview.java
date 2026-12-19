package dev.island;

import static dev.island.Silk.*;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.transition.*;
import android.view.*;
import android.widget.*;

/** A local, interactive demonstration. Never reads real notifications or controls user media. */
final class SilkPreview extends FrameLayout {
    private static final String[] KINDS = {"Music", "Message", "Call", "Timer"};
    private static final int[] ICONS = {
        R.drawable.ic_music, R.drawable.ic_messages, R.drawable.silk_phone, R.drawable.silk_timer
    };
    private static final String[] TRACKS = {"Silhouette", "Afterglow", "Horizon"};
    private final Activity a;
    private final SilkRibbon ribbon;
    private final LinearLayout pill, head, controls;
    private final ImageView cover;
    private final TextView title, detail, elapsed, duration;
    private final Bars bars;
    private final SeekBar progress;
    private final ImageButton playback;
    private final TextView[] choices = new TextView[4];
    private final boolean studio, lock;
    private int kind, song;
    private boolean expanded, playing = true;
    private int seconds = 72;
    private long anchor;
    private float widthFactor = 1, heightFactor = 1, shift;

    private int d(int n) {
        return dp(a, n);
    }

    static SilkPreview home(Activity a, LinearLayout host) {
        SilkPreview v = new SilkPreview(a, false, false);
        int h = Math.min(dp(a, 340), Math.round(Compat.currentBounds(a).height() * .36f));
        host.addView(v, -1, Math.max(dp(a, 235), h));
        LinearLayout tabs = row(a);
        tabs.setPadding(dp(a, 22), dp(a, 7), dp(a, 22), dp(a, 12));
        host.addView(tabs);
        for (int i = 0; i < 4; i++) {
            final int n = i;
            TextView t = label(a, "", 16, INK, true);
            t.setMinHeight(dp(a, 48));
            t.setGravity(Gravity.CENTER);
            t.setMaxLines(1);
            t.setCompoundDrawablePadding(dp(a, 6));
            t.setContentDescription("Preview " + KINDS[i]);
            t.setOnClickListener(b -> v.select(n));
            press(t);
            v.choices[i] = t;
            tabs.addView(t, share());
        }
        v.select(0);
        return v;
    }

    SilkPreview(Activity context, boolean editor, boolean locked) {
        super(context);
        a = context;
        studio = editor;
        lock = locked;
        ribbon = new SilkRibbon(a, false);
        if (!studio && !lock) addView(ribbon, -1, -1);
        pill = new LinearLayout(a);
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setElevation(d(7));
        pill.setId(R.id.silk_preview);
        addView(pill, new LayoutParams(-1, -2, Gravity.CENTER));
        head = row(a);
        pill.addView(head, -1, -2);
        head.setOnClickListener(
                v -> {
                    if (studio) {
                        lockScreen(a, material);
                        return;
                    }
                    if (kind == 3 && seconds == 0) {
                        select(3);
                        return;
                    }
                    expand(!expanded);
                });
        press(head);
        cover = new ImageView(a);
        cover.setBackground(shape(a, 0xff222222, studio ? 12 : 17));
        cover.setClipToOutline(true);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        head.addView(cover, d(56), d(56));
        LinearLayout labels = new LinearLayout(a);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setPadding(d(studio ? 9 : 12), 0, d(4), 0);
        title = label(a, "", studio ? 17 : 20, Color.WHITE, true);
        detail = label(a, "", studio ? 13 : 16, 0xffb5b5b5, false);
        for (TextView t : new TextView[] {title, detail}) {
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            labels.addView(t);
        }
        head.addView(labels, share());
        bars = new Bars(a);
        head.addView(bars, d(studio ? 25 : 31), d(26));
        controls = new LinearLayout(a);
        controls.setOrientation(LinearLayout.VERTICAL);
        pill.addView(controls, -1, -2);
        controls.setVisibility(GONE);
        progress = new SeekBar(a);
        progress.setContentDescription("Preview playback position");
        progress.setMax(216);
        progress.setProgress(72);
        progress.setProgressBackgroundTintList(
                android.content.res.ColorStateList.valueOf(0xff595959));
        progress.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        progress.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar b, int n, boolean user) {
                        if (user) {
                            seconds = n;
                            anchor = SystemClock.elapsedRealtime();
                            display();
                        }
                    }

                    public void onStartTrackingTouch(SeekBar b) {}

                    public void onStopTrackingTouch(SeekBar b) {}
                });
        controls.addView(progress, -1, d(32));
        LinearLayout times = row(a);
        elapsed = label(a, "", 12, Color.WHITE, false);
        duration = label(a, "3:36", 12, Color.WHITE, false);
        times.addView(elapsed, share());
        times.addView(duration);
        controls.addView(times);
        LinearLayout actions = row(a);
        controls.addView(actions);
        TextView heart = label(a, "♡", 25, Color.WHITE, false);
        heart.setGravity(Gravity.CENTER);
        heart.setContentDescription("Like preview track");
        heart.setOnClickListener(
                v -> {
                    v.setSelected(!v.isSelected());
                    heart.setText(v.isSelected() ? "♥" : "♡");
                    heart.setTextColor(v.isSelected() ? RED : Color.WHITE);
                });
        press(heart);
        actions.addView(heart, share());
        media(actions, android.R.drawable.ic_media_previous, "Previous", () -> track(-1));
        playback =
                media(
                        actions,
                        android.R.drawable.ic_media_pause,
                        "Pause",
                        () -> {
                            playing = !playing;
                            anchor = SystemClock.elapsedRealtime();
                            update();
                        });
        media(actions, android.R.drawable.ic_media_next, "Next", () -> track(1));
        media(actions, android.R.drawable.ic_menu_revert, "Restart", () -> track(0));
        update();
        if (lock) expand(true);
    }

    private ImageButton media(LinearLayout parent, int icon, String name, Runnable action) {
        ImageButton b = new ImageButton(a);
        b.setImageResource(icon);
        b.setColorFilter(Color.WHITE);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setMinimumHeight(d(48));
        b.setContentDescription(name);
        b.setOnClickListener(v -> action.run());
        press(b);
        parent.addView(b, share());
        return b;
    }

    private SilkRibbon lockRibbon;
    private int material;

    void material(int index) {
        material = index;
        ribbon.material(index);
    }

    void refresh() {
        material(IslandConfig.prefs(a).getInt(SilkRibbon.MATERIAL, 0));
        update();
    }

    private void track(int direction) {
        song = (song + direction + TRACKS.length) % TRACKS.length;
        seconds = 0;
        anchor = SystemClock.elapsedRealtime();
        playing = true;
        update();
        enter(title);
    }

    private void select(int n) {
        if (isLaidOut() && motion(a)) {
            TransitionManager.beginDelayedTransition(
                    (ViewGroup) choices[0].getParent(), new ChangeBounds().setDuration(190));
            enter(head);
        }
        kind = n;
        playing = true;
        seconds = n == 0 ? 72 : n == 3 ? 60 : 0;
        anchor = SystemClock.elapsedRealtime();
        for (int i = 0; i < 4; i++) {
            TextView t = choices[i];
            boolean checked = i == n;
            t.setSelected(checked);
            t.setText(checked ? KINDS[i] : "");
            t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            t.setTextColor(LINK);
            t.setBackground(checked ? shape(a, BLUSH, 40) : null);
            t.setCompoundDrawablesRelative(
                    icon(a, ICONS[i], checked ? RED : INK, 24), null, null, null);
            int gap = checked ? (n == 1 ? 7 : 14) : 20;
            t.setPadding(d(gap), 0, d(checked ? 6 : 0), 0);
            ((LinearLayout.LayoutParams) t.getLayoutParams()).weight = checked ? 1.95f : 1;
            t.setAutoSizeTextTypeUniformWithConfiguration(
                    10, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        expand(false);
    }

    private void expand(boolean show) {
        if (isLaidOut() && motion(a))
            TransitionManager.beginDelayedTransition(
                    this,
                    new TransitionSet()
                            .addTransition(new ChangeBounds())
                            .addTransition(new Fade())
                            .setDuration(235));
        expanded = show;
        controls.setVisibility(show && kind == 0 ? VISIBLE : GONE);
        geometry();
        update();
    }

    void fit(float width, float height, float offset) {
        widthFactor = width;
        heightFactor = height;
        shift = offset;
        geometry();
    }

    private int measuredFor;

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        // Calculate geometry before measuring children. onSizeChanged runs too late
        // for the very first pass, which clipped the artist and the cover.
        int available = MeasureSpec.getSize(widthSpec);
        if (available != measuredFor && available > 0) {
            measuredFor = available;
            measurePlayer(available);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private void geometry() {
        measuredFor = 0;
        requestLayout();
    }

    private void measurePlayer(int available) {
        int width =
                expanded
                        ? available - d(20)
                        : Math.min(
                                available - d(8),
                                Math.round(available * (studio ? .79f : .825f) * widthFactor));
        int side = studio ? 16 : expanded ? 20 : 22;
        int art =
                Math.round(
                        Math.min(
                                d(expanded ? 82 : 68),
                                Math.max(d(28), width * (expanded ? .24f : .214f) * heightFactor)));
        if (studio && width < d(190)) art = d(26);
        cover.getLayoutParams().width = cover.getLayoutParams().height = art;
        bars.setVisibility(width < d(180) ? GONE : VISIBLE);
        int vertical = d(studio ? 8 : 11);
        pill.setPadding(d(side), vertical, d(side), vertical);
        GradientDrawable bg =
                new GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[] {0xff212121, 0xff0b0b0b, 0xff090909, 0xff0a0a0a});
        bg.setCornerRadius(expanded ? d(36) : d(128));
        pill.setBackground(bg);
        pill.getLayoutParams().width = width;
        pill.setTranslationY(shift);
    }

    private void update() {
        title.setText(
                kind == 0 ? TRACKS[song] : kind == 1 ? "Mira" : kind == 2 ? "Noa Lane" : "Timer");
        cover.setPadding(0, 0, 0, 0);
        if (kind == 0) cover.setImageResource(R.drawable.silk_peak);
        else {
            int pad = d(13);
            cover.setPadding(pad, pad, pad, pad);
            cover.setImageDrawable(icon(a, ICONS[kind], 0xffff4b39, 26));
        }
        head.setContentDescription(
                kind == 3 && seconds == 0
                        ? "Restart Timer preview"
                        : studio
                                ? "Open lock screen preview"
                                : (expanded ? "Collapse " : "Expand ") + KINDS[kind] + " preview");
        playback.setImageResource(
                playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        playback.setContentDescription(playing ? "Pause" : "Play");
        bars.play(playing);
        ribbon.play(playing ? kind : -1);
        if (lockRibbon != null) lockRibbon.play(playing ? kind : -1);
        display();
        schedule();
    }

    private static String time(int s) {
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private void display() {
        if (kind == 0) {
            detail.setText("Noa Lane");
            elapsed.setText(time(seconds));
            progress.setProgress(seconds);
        } else if (kind == 1)
            detail.setText(expanded ? "See you at the studio at six." : "See you at six");
        else if (kind == 2) detail.setText((expanded ? "Ongoing call  ·  " : "") + time(seconds));
        else
            detail.setText(
                    seconds == 0 ? "Time’s up" : (expanded ? "Focus  ·  " : "") + time(seconds));
    }

    private void schedule() {
        removeCallbacks(tick);
        if (!hasWindowFocus() || !playing || studio || kind == 1 || kind == 0 && !expanded) return;
        postDelayed(tick, 1000);
    }

    private final Runnable tick =
            new Runnable() {
                public void run() {
                    long now = SystemClock.elapsedRealtime();
                    int dt = (int) ((now - anchor) / 1000);
                    anchor += dt * 1000L;
                    seconds = kind == 3 ? Math.max(0, seconds - dt) : seconds + dt;
                    if (kind == 0 && seconds >= 216) track(1);
                    else if (kind == 3 && seconds == 0) {
                        playing = false;
                        update();
                        enter(detail);
                    } else {
                        display();
                        schedule();
                    }
                }
            };

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        anchor = SystemClock.elapsedRealtime();
        if (focus) {
            bars.play(playing);
            schedule();
        } else removeCallbacks(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    private static CharSequence clockFormat(String format) {
        android.text.SpannableString s = new android.text.SpannableString(format);
        s.setSpan(
                new android.text.style.ForegroundColorSpan(RED),
                2,
                3,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    static void lockScreen(Activity a, int material) {
        Dialog dialog = new Dialog(a, R.style.IslandTheme);
        ScrollView scroll = new ScrollView(a);
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);
        PageInsets.apply(scroll);
        SilkPreview player = new SilkPreview(a, false, true);
        page.addView(player, -1, dp(a, 235));
        for (boolean clock : new boolean[] {false, true}) {
            TextClock t = new TextClock(a);
            t.setFormat12Hour(clock ? clockFormat("hh:mm") : "EEEE, d MMMM");
            t.setFormat24Hour(clock ? clockFormat("HH:mm") : "EEEE, d MMMM");
            t.setGravity(Gravity.CENTER);
            t.setTextColor(INK);
            t.setTypeface(
                    Typeface.create(
                            clock ? "sans-serif-thin" : "sans-serif-medium", Typeface.NORMAL));
            t.setTextSize(clock ? 101 : 18);
            if (clock) {
                t.setMaxLines(1);
                t.setAutoSizeTextTypeUniformWithConfiguration(
                        45, 101, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            }
            t.setIncludeFontPadding(false);
            page.addView(t);
        }
        SilkRibbon silk = new SilkRibbon(a, false);
        silk.material(material);
        player.lockRibbon = silk;
        page.addView(silk, -1, Math.round(Compat.currentBounds(a).height() * .36f));
        TextView close = label(a, "Close lock screen preview", 16, LINK, true);
        close.setMinHeight(dp(a, 54));
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> dialog.dismiss());
        page.addView(close);
        dialog.setContentView(scroll);
        dialog.getWindow().setWindowAnimations(motion(a) ? R.style.SilkSheetMotion : 0);
        dialog.show();
        enter(page);
    }

    private static final class Bars extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean live;
        private long start;
        private final Rect rect = new Rect();

        Bars(Context c) {
            super(c);
            p.setColor(0xffff3825);
        }

        void play(boolean play) {
            live =
                    play
                            && motion(getContext())
                            && !getContext()
                                    .getSystemService(android.os.PowerManager.class)
                                    .isPowerSaveMode();
            start = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float t = live ? Math.min(15000, SystemClock.uptimeMillis() - start) * .001f : 0;
            float w = getWidth() / 9f, h = getHeight() * .88f;
            for (int i = 0; i < 5; i++) {
                float amp = (float) (.68 + .29 * Math.sin(t * (8 + i) + i * 2.7));
                float length = h * amp * (1 - .19f * Math.abs(i - 2));
                c.drawRoundRect(2 * i * w, h - length, 2 * i * w + w, h, w / 2, w / 2, p);
            }
            if (live && t < 15 && hasWindowFocus() && getLocalVisibleRect(rect))
                postInvalidateDelayed(25);
        }
    }
}
