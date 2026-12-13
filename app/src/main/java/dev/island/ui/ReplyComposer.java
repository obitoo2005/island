package dev.island.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.island.IslandConfig;
import dev.island.R;

/** A short-lived editor. Only the real overlay has a reply target. */
@android.annotation.SuppressLint("ViewConstructor")
public final class ReplyComposer extends LinearLayout {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WindowManager windows;
    private final EditText input;
    private final IslandItem.Reply target;
    private final Runnable done;
    private boolean open;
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
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnDismissListener(d -> editor.clearDraft());
        dialog.show();
        window.setLayout(editor.width(), LayoutParams.WRAP_CONTENT);
        WindowManager.LayoutParams params = window.getAttributes();
        params.y = editor.dp(12);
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
        setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);

        LinearLayout header = new LinearLayout(context);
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
        TextView app = line(appName(context, item), 12, 0xffb8c3bb);
        app.setPaddingRelative(dp(6), 0, 0, 0);
        app.setMaxWidth(dp(88));
        sender.addView(app, new LayoutParams(-2, -2));
        summary.addView(sender, new LayoutParams(-1, -2));
        if (!item.subtitle.trim().isEmpty()) {
            summary.addView(line(item.subtitle, 14, 0xffadb3b9), new LayoutParams(-1, -2));
        }
        header.addView(summary, new LayoutParams(0, -2, 1f));
        ImageButton cancel = icon(R.drawable.ic_reply_close, R.string.cancel);
        cancel.setBackground(circle(0xff282b2e, 9));
        cancel.setOnClickListener(v -> close());
        header.addView(cancel, new LayoutParams(dp(48), dp(48)));
        addView(header, new LayoutParams(-1, -2));

        LinearLayout field = new LinearLayout(context);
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
        ImageButton send = icon(R.drawable.ic_send_up, R.string.send);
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
            if (!open || text.isEmpty()) return;
            send.setEnabled(false);
            int message = R.string.sample_reply_done;
            if (target != null) {
                boolean sent = IslandConfig.unlocked(context) && !IslandConfig.privateSharing(context) && target.send(text);
                message = sent ? R.string.reply_sent : R.string.reply_failed;
            }
            close();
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
        int available = windows.getCurrentWindowMetrics().getBounds().width();
        return Math.min(dp(370), Math.max(1, available - dp(24)));
    }

    boolean showEditor() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width(), -2,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_SECURE,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        params.y = dp(12);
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

    private void activate() {
        open = true;
        input.requestFocus();
        input.post(() -> {
            if (open) getContext().getSystemService(InputMethodManager.class)
                    .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        main.postDelayed(timeout, 120_000);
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
            if (event.getAction() == KeyEvent.ACTION_UP) close();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void clearDraft() {
        open = false;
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
