package dev.island.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.island.Compat;
import dev.island.IslandConfig;
import dev.island.IslandHub;
import dev.island.R;

/** A short-lived editor. Only the real overlay has a reply target. */
@android.annotation.SuppressLint("ViewConstructor")
public final class ReplyComposer extends LinearLayout {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WindowManager windows;
    private final EditText input;
    private final IslandItem.Reply target;
    private final Runnable done;
    private final LinearLayout header, field;
    private final ImageButton cancel, send;
    private final TextView app;
    private boolean open, closing;
    private RectF source;
    private ValueAnimator motion;
    private float progress = 1f, startLeft, startRight, startHeight;
    private final Runnable timeout = this::close;

    /** The sample runs inside Settings and cannot obtain a live RemoteInput. */
    public static void preview(Activity activity) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        IslandItem sample = new IslandItem.Builder("demo", IslandItem.ALERT)
                .title(activity.getResources().getStringArray(R.array.sample_titles)[0])
                .subtitle(activity.getResources().getStringArray(R.array.sample_bodies)[0]).build();
        ReplyComposer editor = new ReplyComposer(activity, sample, dialog::dismiss);
        dialog.setContentView(editor);
        Window window = dialog.getWindow();
        window.setWindowAnimations(0);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(d -> editor.clearDraft());
        dialog.show();
        window.setLayout(editor.width(), LayoutParams.WRAP_CONTENT);
        WindowManager.LayoutParams params = window.getAttributes();
        // A dialog is already inset by the status bar. Reserve only the remaining
        // space occupied by a real pill, including any custom vertical offset.
        int status = Compat.WINDOW_METRICS ? editor.windows.getCurrentWindowMetrics().getWindowInsets()
                .getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() | WindowInsets.Type.displayCutout()).top
                : Compat.legacyStatusBar(activity, editor.windows);
        params.y = editor.dp(12) + Math.max(0, IslandHub.replySampleClearance() - status);
        window.setAttributes(params);
        editor.activate();
    }

    ReplyComposer(Context context, IslandItem item, Runnable done) {
        super(context);
        this.done = done;
        target = item.reply;
        windows = context.getSystemService(WindowManager.class);
        setOrientation(VERTICAL);
        setBackground(shape(0xff0e1012, 28, 0xff36393b));
        setPadding(dp(10), dp(8), dp(10), dp(10));
        setSaveEnabled(false);
        setFilterTouchesWhenObscured(true);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        // Android 10 has no public content capture opt-out. The live editor window stays secure.
        if (Build.VERSION.SDK_INT >= 30) {
            setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }

        header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPaddingRelative(dp(5), 0, 0, 0);
        ImageView avatar = new ImageView(context);
        avatar.setBackground(shape(0xff243124, 20, 0));
        avatar.setClipToOutline(true);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (item.artwork != null) avatar.setImageBitmap(item.artwork);
        else if (item.icon != null && item.icon.getConstantState() != null) {
            avatar.setImageDrawable(item.icon.getConstantState().newDrawable(getResources()).mutate());
        } else {
            avatar.setImageResource(R.drawable.ic_messages);
            avatar.setScaleType(ImageView.ScaleType.CENTER);
        }
        avatar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(avatar, new LayoutParams(dp(38), dp(38)));

        LinearLayout summary = new LinearLayout(context);
        summary.setOrientation(VERTICAL);
        summary.setPaddingRelative(dp(10), dp(4), 0, dp(4));
        LinearLayout sender = new LinearLayout(context);
        sender.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = line(item.title, 16, Color.WHITE);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setContentDescription(context.getString(R.string.reply_to, item.title));
        name.setAccessibilityHeading(true);
        sender.addView(name, new LayoutParams(0, -2, 1f));
        app = line(appName(context, item), 12, 0xffb8c3bb);
        app.setPaddingRelative(dp(6), 0, 0, 0);
        app.setMaxWidth(dp(88));
        sender.addView(app, new LayoutParams(-2, -2));
        summary.addView(sender, new LayoutParams(-1, -2));
        if (!item.subtitle.trim().isEmpty()) {
            summary.addView(line(item.subtitle, 14, 0xffadb3b9), new LayoutParams(-1, -2));
        }
        header.addView(summary, new LayoutParams(0, -2, 1f));
        cancel = icon(R.drawable.ic_reply_close, R.string.cancel);
        cancel.setBackground(circle(0xff282b2e, 9));
        cancel.setOnClickListener(v -> dismissReply());
        header.addView(cancel, new LayoutParams(dp(48), dp(48)));
        addView(header, new LayoutParams(-1, -2));

        field = new LinearLayout(context);
        field.setGravity(Gravity.BOTTOM);
        field.setBackground(shape(0xff232629, 24, 0xff393e41));
        input = new EditText(context);
        input.setBackground(null);
        input.setTextSize(16);
        input.setPaddingRelative(dp(16), dp(10), dp(4), dp(10));
        input.setMinHeight(dp(48));
        input.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        input.setHint(target == null ? R.string.sample_reply_hint : R.string.write_reply);
        input.setHintTextColor(0xffa4acb2);
        input.setTextColor(Color.WHITE);
        input.setSaveEnabled(false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(getResources().getConfiguration().screenHeightDp < 450 ? 2 : 4);
        input.setImeOptions(EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.addView(input, new LayoutParams(0, -2, 1f));
        send = icon(R.drawable.ic_send_up, R.string.send);
        setReady(send, false);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                boolean ready = !text.toString().trim().isEmpty();
                if (send.isEnabled() != ready) setReady(send, ready);
            }
        });
        send.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (!open || closing || text.isEmpty()) return;
            send.setEnabled(false);
            int message = R.string.sample_reply_done;
            if (target != null) {
                boolean sent = IslandConfig.unlocked(context) && !IslandConfig.privateSharing(context) && target.send(text);
                message = sent ? R.string.reply_sent : R.string.reply_failed;
            }
            dismissReply();
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        });
        field.addView(send, new LayoutParams(dp(48), dp(48)));
        LayoutParams row = new LayoutParams(-1, -2);
        row.topMargin = dp(7);
        addView(field, row);
    }

    private String appName(Context context, IslandItem item) {
        if (target == null) return context.getString(R.string.sample_reply_app);
        try {
            PackageManager pm = context.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(item.packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException | SecurityException unavailable) {
            return item.packageName;
        }
    }

    private TextView line(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        return view;
    }

    private ImageButton icon(int drawable, int label) {
        ImageButton button = new ImageButton(getContext());
        button.setImageResource(drawable);
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setPadding(0, 0, 0, 0);
        button.setContentDescription(getContext().getString(label));
        button.setFilterTouchesWhenObscured(true);
        return button;
    }

    private void setReady(ImageButton button, boolean ready) {
        button.setEnabled(ready);
        button.setColorFilter(ready ? 0xff10220c : 0xffa2a9ad);
        button.setBackground(circle(ready ? 0xffc1ed9d : 0xff383d41, 6));
    }

    private GradientDrawable shape(int color, int radius, int outline) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (outline != 0) shape.setStroke(Math.max(1, dp(1)), outline);
        return shape;
    }

    private InsetDrawable circle(int color, int inset) {
        return new InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),
                shape(color, 24, 0), null), dp(inset));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int width() {
        int available = Compat.currentBounds(getContext()).width();
        return Math.min(dp(370), Math.max(1, available - dp(24)));
    }

    boolean showEditor(RectF from) {
        source = new RectF(from);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width(), -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_SECURE
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // Use the message's physical top edge, not a second status-bar offset.
        // Clear a camera inside the pill without shifting the entire surface.
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        Compat.coverCutout(params, true);
        params.y = Math.max(0, Math.round(from.top));
        Rect camera = IslandConfig.cameraCutout(getContext());
        if (camera != null) setPadding(getPaddingLeft(), Math.max(getPaddingTop(),
                camera.bottom + dp(4) - params.y), getPaddingRight(), getPaddingBottom());
        params.windowAnimations = 0;
        params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        params.setTitle(getContext().getString(R.string.reply_window));
        try {
            windows.addView(this, params);
        } catch (RuntimeException unavailable) {
            return false;
        }
        activate();
        return true;
    }

    void onFirstFrame(Runnable ready) {
        getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                getViewTreeObserver().removeOnPreDrawListener(this);
                if (isHardwareAccelerated()) getViewTreeObserver().registerFrameCommitCallback(ready);
                else post(ready);
                return true;
            }
        });
    }

    private void activate() {
        open = true;
        input.requestFocus();
        int duration = durationMillis();
        if (duration > 0) {
            // Animate a rounded outline around the actual header, keeping text and the
            // avatar at their natural scale. The field appears as the outline grows.
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) {
                    float remaining = 1f - progress;
                    int left = Math.round(startLeft * remaining);
                    int right = getWidth() - Math.round(startRight * remaining);
                    int bottom = Math.round(getHeight() - (getHeight() - startHeight) * remaining);
                    outline.setRoundRect(left, 0, right, bottom,
                            Math.min(bottom / 2f, dp(28) + dp(12) * remaining));
                }
            });
            setClipToOutline(true);
            addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                     int oldL, int oldT, int oldR, int oldB) {
                    removeOnLayoutChangeListener(this);
                    if (!open || closing) return;
                    if (source == null) {
                        startLeft = startRight = getWidth() * .09f;
                    } else {
                        int[] origin = new int[2];
                        getLocationOnScreen(origin);
                        float inset = Math.max(0f, getWidth() - source.width());
                        startLeft = Math.max(0f, Math.min(inset, source.left - origin[0]));
                        startRight = inset - startLeft;
                    }
                    startHeight = Math.min(getHeight(), Math.max(header.getBottom() + dp(6),
                            source == null ? 0f : source.height()));
                    reveal(0f);
                    animateReply(1f, duration);
                }
            });
        }
        input.post(showKeyboard);
        main.postDelayed(timeout, 120_000);
    }

    private final Runnable showKeyboard = this::showKeyboard;

    private void showKeyboard() {
        if (open && !closing) getContext().getSystemService(InputMethodManager.class)
                .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
    }

    private int durationMillis() {
        if (!ValueAnimator.areAnimatorsEnabled()) return 0;
        return switch (IslandConfig.prefs(getContext()).getInt("look_speed", 1)) {
            case 0 -> 300;
            case 2 -> 160;
            case 3 -> 0;
            default -> 230;
        };
    }

    private void reveal(float amount) {
        progress = amount;
        float remaining = 1f - amount;
        header.setTranslationX((getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -startRight : startLeft) * remaining);
        header.setTranslationY((startHeight * .5f - header.getTop() - header.getHeight() * .5f) * remaining);
        field.setTranslationY(-dp(12) * remaining);
        field.setAlpha(Math.max(0, (amount - .25f) / .75f));
        app.setAlpha(amount);
        cancel.setAlpha(amount);
        invalidateOutline();
    }

    private void stopMotion() {
        if (motion == null) return;
        motion.removeAllListeners();
        motion.cancel();
        motion = null;
    }

    private void animateReply(float end, int duration) {
        stopMotion();
        motion = ValueAnimator.ofFloat(progress, end);
        motion.setDuration(duration);
        motion.setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f));
        motion.addUpdateListener(anim -> reveal((float) anim.getAnimatedValue()));
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                motion = null;
                if (closing) close();
            }
        });
        motion.start();
    }

    // Animate only an explicit user dismissal. Screen lock, privacy and listener loss
    // remove the window immediately, even during an in-flight transition.
    private void dismissReply() {
        if (!open || closing) return;
        closing = true;
        input.removeCallbacks(showKeyboard);
        input.setText("");
        input.setEnabled(false);
        send.setEnabled(false);
        getContext().getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(input.getWindowToken(), 0);
        int duration = durationMillis();
        if (duration == 0 || startHeight <= 0 || !isAttachedToWindow()) close();
        else animateReply(0f, duration / 2);
    }

    @Override public void onScreenStateChanged(int state) {
        super.onScreenStateChanged(state);
        if (state == SCREEN_STATE_OFF && open) main.post(this::close);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused && open && !IslandConfig.unlocked(getContext())) main.post(this::close);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_UP) dismissReply();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void clearDraft() {
        open = false;
        stopMotion();
        input.removeCallbacks(showKeyboard);
        main.removeCallbacks(timeout);
        input.setText("");
    }

    void close() {
        if (!open) return;
        clearDraft();
        if (target != null) {
            try {
                windows.removeViewImmediate(this);
            } catch (RuntimeException ignored) { /* Service may already be detached. */ }
        }
        done.run();
    }
}
