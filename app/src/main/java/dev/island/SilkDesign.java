package dev.island;

import static dev.island.Silk.*;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

/** Staged shortcuts. A material change must never promote a legacy Auto dimension to manual. */
final class SilkDesign {
    private final Activity a;
    private final SharedPreferences prefs;
    private final IslandWidths.Range music;
    private final int[] min, max, defaults;
    private int[] values;
    private int edits, resets, axis, material;
    private final String[] titles = {"Width", "Height", "Offset"};
    private final TextView[] tabs = new TextView[3], labels = new TextView[4];
    private final View[] checks = new View[4];
    private final TextView number, style;
    private final SilkPreview preview;
    private final Ruler ruler;
    private final Grid grid;

    private int d(int n) {
        return dp(a, n);
    }

    private TextView button(String name, Runnable run) {
        TextView b = label(a, name, 16, INK, true);
        b.setMinHeight(d(48));
        b.setGravity(Gravity.CENTER);
        b.setOnClickListener(v -> run.run());
        press(b);
        return b;
    }

    SilkDesign(Activity activity, ScrollView scroll, LinearLayout page, Bundle saved) {
        a = activity;
        a.setTitle("Design");
        prefs = IslandConfig.prefs(a);
        music = IslandConfig.widths(a, IslandConfig.cameraCutout(a)).music;
        IslandFit fit = IslandConfig.fit(a);
        min = new int[] {music.fineMin * 10, -8, (int) Math.floor(fit.minimumShift() * 10)};
        max = new int[] {music.max * 10, 14, Math.round(IslandFit.MAX_DOWN * 10)};
        defaults = new int[] {music.auto * 10, 0, 0};
        values =
                new int[] {
                    Math.round(IslandConfig.activityWidth(prefs, music) * 10),
                    Math.round(IslandConfig.offset(prefs, "shape_h", -8, 14)),
                    Math.round(IslandConfig.position(prefs, "shape_y", -16, 32) * 10)
                };
        material = prefs.getInt(SilkRibbon.MATERIAL, 0);
        if (saved != null && saved.containsKey("axes")) {
            values = saved.getIntArray("axes");
            edits = saved.getInt("edits");
            resets = saved.getInt("resets");
            material = saved.getInt("material");
            axis = saved.getInt("axis");
        }
        page.setPadding(d(18), 0, d(18), d(4));
        LinearLayout header = row(a);
        header.setMinimumHeight(d(62));
        header.addView(label(a, "Design", 28, INK, true), share());
        TextView reset = button("Reset", this::reset);
        reset.setCompoundDrawablesRelative(
                icon(a, R.drawable.silk_undo, INK, 20), null, null, null);
        reset.setCompoundDrawablePadding(d(6));
        header.addView(reset);
        page.addView(header);
        grid = new Grid(a);
        preview = new SilkPreview(a, true, false);
        grid.addView(preview, -1, -1);
        int height = Compat.currentBounds(a).height();
        // Reserve the footer and primary action on shorter displays. At large font
        // scales a minimum preview remains, and the page can scroll.
        int available = Math.max(d(150), height - d(618));
        page.addView(grid, -1, Math.min(available, Math.min(d(248), Math.round(height * .252f))));
        LinearLayout axes = row(a);
        axes.setPadding(d(18), 0, d(18), d(4));
        page.addView(axes);
        for (int i = 0; i < 3; i++) {
            int k = i;
            tabs[i] = button(titles[i], () -> choose(k));
            axes.addView(tabs[i], share());
        }
        ruler = new Ruler(a);
        ruler.setId(R.id.ruler);
        page.addView(ruler, -1, d(48));
        number = label(a, "", 19, INK, true);
        number.setGravity(Gravity.CENTER);
        page.addView(number);
        TextView heading = label(a, "Material", 22, INK, true);
        heading.setPadding(0, d(19), 0, d(12));
        page.addView(heading);
        LinearLayout surfaces = row(a);
        page.addView(surfaces);
        for (int i = 0; i < 4; i++) {
            int k = i;
            LinearLayout column = new LinearLayout(a);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(d(3), 0, d(3), 0);
            FrameLayout swatch = new FrameLayout(a);
            swatch.setBackground(
                    shape(a, new int[] {0xffb70c05, 0xffdddddd, 0xff03148a, 0xff121212}[i], 17));
            swatch.setClipToOutline(true);
            SilkRibbon fabric = new SilkRibbon(a, false);
            fabric.material(i);
            fabric.play(-1);
            fabric.setScaleX(3.5f);
            fabric.setScaleY(3.8f);
            fabric.setRotation(24);
            fabric.setPivotX(d(35));
            fabric.setPivotY(d(32));
            swatch.addView(fabric, -1, -1);
            TextView check = label(a, "✓", 19, i == 1 ? INK : Color.WHITE, true);
            check.setGravity(Gravity.END);
            check.setPadding(0, d(4), d(8), 0);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            checks[i] = check;
            swatch.addView(check);
            column.addView(
                    swatch,
                    -1,
                    Math.min(d(88), Math.max(d(54), Compat.currentBounds(a).width() / 5)));
            labels[i] = label(a, SilkRibbon.NAMES[i], 14, INK, true);
            labels[i].setGravity(Gravity.CENTER);
            labels[i].setPadding(0, d(6), 0, d(15));
            column.addView(labels[i]);
            column.setOnClickListener(
                    v -> {
                        edits |= 8;
                        select(k);
                    });
            column.setContentDescription(SilkRibbon.NAMES[i] + " material");
            press(column);
            surfaces.addView(column, share());
        }
        View line = new View(a);
        line.setBackgroundColor(RULE);
        page.addView(line, -1, 1);
        LinearLayout motionRow = row(a);
        TextView name = label(a, "Motion", 17, INK, true);
        name.setCompoundDrawablesRelative(
                icon(a, R.drawable.silk_motion, INK, 24), null, null, null);
        name.setCompoundDrawablePadding(d(12));
        motionRow.addView(name, share());
        style = label(a, "", 16, BODY, false);
        style.setCompoundDrawablesRelative(
                null, null, icon(a, R.drawable.silk_chevron, BODY, 19), null);
        style.setCompoundDrawablePadding(d(7));
        motionRow.addView(style);
        motionRow.setMinimumHeight(d(55));
        motionRow.setOnClickListener(
                v ->
                        a.startActivity(
                                new Intent(a, SettingsActivity.class)
                                        .putExtra("screen", "APPEARANCE")
                                        .putExtra("find", a.getString(R.string.motion_style))));
        press(motionRow);
        page.addView(motionRow);
        TextView apply = button("Apply design", this::apply);
        apply.setId(R.id.apply_design);
        apply.setBackground(shape(a, RED, 48));
        apply.setTextColor(Color.WHITE);
        page.addView(apply);
        ruler.setOnSeekBarChangeListener(
                new SeekBar.OnSeekBarChangeListener() {
                    public void onProgressChanged(SeekBar bar, int p, boolean user) {
                        if (!user) return;
                        if (prefs.getBoolean("haptics", true)
                                && (values[axis] - defaults[axis]) / 50
                                        != (p + min[axis] - defaults[axis]) / 50)
                            bar.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                        values[axis] = p + min[axis];
                        edits |= 1 << axis;
                        resets &= ~(1 << axis);
                        render();
                    }

                    public void onStartTrackingTouch(SeekBar b) {
                        slide(number, true);
                    }

                    public void onStopTrackingTouch(SeekBar b) {
                        slide(number, false);
                    }
                });
        choose(axis);
        select(material);
        mount(a, scroll, 1);
    }

    void save(Bundle b) {
        b.putIntArray("axes", values);
        b.putInt("edits", edits);
        b.putInt("resets", resets);
        b.putInt("material", material);
        b.putInt("axis", axis);
    }

    void resume() {
        int index =
                MotionStyle.of(
                        prefs.getInt(MotionStyle.SPEED, 1),
                        prefs.getInt(MotionStyle.BOUNCE, 2),
                        prefs.getBoolean(MotionStyle.REDUCE, false));
        style.setText(a.getResources().getStringArray(R.array.motion_styles)[index]);
    }

    private void select(int index) {
        material = index;
        preview.material(index);
        for (int i = 0; i < 4; i++) {
            checks[i].setVisibility(index == i ? View.VISIBLE : View.GONE);
            labels[i].setTextColor(index == i ? LINK : INK);
            ((View) labels[i].getParent()).setSelected(i == index);
        }
        enter(checks[index]);
    }

    private void choose(int index) {
        axis = index;
        for (int i = 0; i < 3; i++) {
            tabs[i].setSelected(i == axis);
            tabs[i].setTextColor(i == axis ? LINK : INK);
            tabs[i].setBackground(i == axis ? shape(a, BLUSH, 32) : null);
        }
        ruler.setMax(max[axis] - min[axis]);
        ruler.setProgress(values[axis] - min[axis]);
        ruler.setKeyProgressIncrement(1);
        render();
        enter(ruler);
    }

    private void render() {
        int value = values[axis];
        String n =
                axis == 1 || value % 10 == 0
                        ? Integer.toString(axis == 1 ? value : value / 10)
                        : Float.toString(value / 10f);
        String text = n + " dp";
        number.setText(n);
        ruler.setContentDescription(
                new String[] {"Music width", "Pill height adjustment", "Vertical offset"}[axis]
                        + ", "
                        + text);
        // Keep the entire editable range visible, including wide manual players.
        float scale =
                values[0] <= defaults[0]
                        ? (float) values[0] / defaults[0]
                        : 1f + .22f * (values[0] - defaults[0]) / Math.max(1, max[0] - defaults[0]);
        grid.measurement = text;
        grid.span = Math.min(.98f, .79f * scale);
        grid.invalidate();
        preview.fit(scale, 1 + values[1] / 25f, d(38) * (float) values[2] / max[2]);
    }

    private void reset() {
        edits = 15;
        resets = 7;
        values = defaults.clone();
        select(0);
        choose(axis);
    }

    private void apply() {
        SharedPreferences.Editor e = prefs.edit();
        if ((edits & 1) != 0) {
            if ((resets & 1) != 0)
                e.remove(music.key).remove(music.percentKey).remove(music.key + IslandConfig.FINE);
            else e.putInt(music.key + IslandConfig.FINE, values[0]);
        }
        if ((edits & 2) != 0) {
            e.remove("shape_h_percent");
            if ((resets & 2) != 0) e.remove("shape_h");
            else e.putInt("shape_h", values[1]);
        }
        if ((edits & 4) != 0) {
            e.remove("shape_y").remove("shape_y_percent");
            if ((resets & 4) != 0) e.remove("shape_y" + IslandConfig.FINE);
            else e.putInt("shape_y" + IslandConfig.FINE, values[2]);
        }
        if ((edits & 8) != 0) e.putInt(SilkRibbon.MATERIAL, material);
        e.apply();
        IslandHub.refresh();
        Toast.makeText(a, "Design applied", Toast.LENGTH_SHORT).show();
        a.finish();
    }

    private static final class Grid extends FrameLayout {
        String measurement;
        float span;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Grid(Context c) {
            super(c);
            setWillNotDraw(false);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
        }

        @Override
        protected void onDraw(Canvas c) {
            float pitch = dp(getContext(), 14), cx = getWidth() / 2f, y = getHeight() * .24f;
            p.setColor(0xffe6e2df);
            for (float x = 4; x < getWidth(); x += pitch)
                for (float j = 6; j < getHeight(); j += pitch) c.drawCircle(x, j, pitch * .041f, p);
            p.setColor(RED);
            p.setTextSize(pitch);
            p.setStrokeWidth(pitch * .078f);
            c.drawText(measurement, cx, y - pitch * .6f, p);
            c.drawLine(cx * (1 - span), y, cx * (1 + span), y, p);
            for (int i = -1; i <= 1; i += 2) {
                float x = cx * (1 + i * span);
                c.drawLine(x, y - pitch * .45f, x, y + pitch * .45f, p);
                for (float j = y + pitch * .7f; j < getHeight() * .47f; j += pitch * .5f)
                    c.drawLine(x, j, x, j + pitch * .2f, p);
            }
        }
    }

    private static final class Ruler extends SeekBar {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Ruler(Context c) {
            super(c);
            setPadding(0, 0, 0, 0);
            setBackground(null);
            setThumb(null);
            setProgressDrawable(null);
        }

        @Override
        protected synchronized void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f;
            for (int i = -20; i <= 20; i++) {
                float h = y * (i == 0 ? .82f : (i + getProgress()) % 5 == 0 ? .52f : .22f);
                float u = x + i * x / 20;
                p.setColor(i == 0 ? RED : INK);
                p.setAlpha(255 - Math.max(0, Math.abs(i) - 10) * 24);
                p.setStrokeWidth(dp(getContext(), i == 0 ? 1.8f : .9f));
                c.drawLine(u, y - h, u, y + h, p);
            }
        }
    }
}
