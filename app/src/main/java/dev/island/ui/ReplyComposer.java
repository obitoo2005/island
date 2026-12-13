package dev.island.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import dev.island.IslandConfig;
import dev.island.R;

/** Exists only after a person taps Reply. The editor owns no persistent draft or send queue. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic overlay with required runtime callbacks.
final class ReplyComposer extends LinearLayout {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final WindowManager windows;
    private final EditText input;
    private final IslandItem.Reply target;
    private final Runnable done;
    private boolean open;
    private final Runnable timeout = this::close;

    ReplyComposer(Context context, IslandItem item, Runnable done) {
        super(context);
        this.done = done;
        target = item.reply;
        windows = context.getSystemService(WindowManager.class);
        setOrientation(VERTICAL);
        setBackgroundResource(R.drawable.card);
        setPadding(dp(18), dp(16), dp(18), dp(8));
        setSaveEnabled(false);
        setFilterTouchesWhenObscured(true);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);

        TextView heading = new TextView(context);
        heading.setText(context.getString(R.string.reply_to, item.title));
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(17);
        heading.setMaxLines(2);
        heading.setAccessibilityHeading(true);
        addView(heading);
        TextView origin = new TextView(context);
        origin.setText(item.packageName);
        origin.setTextColor(0xffb9c3bb);
        origin.setTextSize(13);
        addView(origin);

        input = new EditText(context);
        input.setHint(R.string.write_reply);
        input.setHintTextColor(0xffaab2ab);
        input.setTextColor(Color.WHITE);
        input.setSaveEnabled(false);
        input.setMaxLines(3);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        addView(input, new LayoutParams(-1, -2));

        LinearLayout buttons = new LinearLayout(context);
        Button cancel = new Button(context, null, 0, R.style.AccessButton);
        cancel.setText(R.string.cancel);
        cancel.setGravity(Gravity.CENTER);
        cancel.setOnClickListener(v -> close());
        buttons.addView(cancel, new LayoutParams(0, -2, 1));
        Button send = new Button(context, null, 0, R.style.PrimaryAction);
        send.setText(R.string.send);
        send.setFilterTouchesWhenObscured(true);
        send.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (!open || text.isEmpty()) return;
            send.setEnabled(false);
            boolean handedOff = IslandConfig.unlocked(context) && !IslandConfig.privateSharing(context) && target.send(text);
            close();
            Toast.makeText(context, handedOff ? R.string.reply_sent : R.string.reply_failed,
                    Toast.LENGTH_SHORT).show();
        });
        buttons.addView(send, new LayoutParams(0, -2, 1));
        addView(buttons);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    boolean showEditor() {
        int width = Math.min(dp(450), windows.getCurrentWindowMetrics().getBounds().width() - dp(24));
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, -2,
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
        open = true;
        input.requestFocus();
        input.post(() -> {
            if (open) getContext().getSystemService(InputMethodManager.class)
                    .showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
        });
        main.postDelayed(timeout, 120_000);
        return true;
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

    void close() {
        if (!open) return;
        open = false;
        main.removeCallbacks(timeout);
        input.setText("");
        try {
            windows.removeViewImmediate(this);
        } catch (RuntimeException ignored) { /* Service may already be detached. */ }
        done.run();
    }
}
