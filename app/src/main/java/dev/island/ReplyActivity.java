package dev.island;

import android.app.Activity;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * A small sheet for answering a message from the island. It hands the text to the messaging app
 * through the reply action that app put on its notification, exactly as the shade's reply box does.
 */
public final class ReplyActivity extends Activity {
    private static final String EXTRA_TITLE = "title";
    private static final String EXTRA_TARGET = "target";
    private static final String EXTRA_INPUT = "input";

    private PendingIntent target;
    private RemoteInput input;
    private EditText field;

    public static PendingIntent intent(Context context, String key, String title, PendingIntent target,
            RemoteInput input) {
        Intent intent = new Intent(context, ReplyActivity.class)
                .setAction("dev.island.REPLY:" + key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_HISTORY
                        | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                .putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_TARGET, target)
                .putExtra(EXTRA_INPUT, input);
        return PendingIntent.getActivity(context, key.hashCode(), intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (Build.VERSION.SDK_INT >= 33) {
            target = intent.getParcelableExtra(EXTRA_TARGET, PendingIntent.class);
            input = intent.getParcelableExtra(EXTRA_INPUT, RemoteInput.class);
        } else {
            target = intent.getParcelableExtra(EXTRA_TARGET);
            input = intent.getParcelableExtra(EXTRA_INPUT);
        }
        if (target == null || input == null) {
            finish();
            return;
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setGravity(Gravity.BOTTOM);
        getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);

        int pad = dp(18);
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(pad, pad, pad, pad);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xff1c1c1e);
        background.setCornerRadii(new float[] {dp(28), dp(28), dp(28), dp(28), 0, 0, 0, 0});
        sheet.setBackground(background);

        TextView heading = new TextView(this);
        String title = intent.getStringExtra(EXTRA_TITLE);
        heading.setText(TextUtils.isEmpty(title) ? getString(R.string.reply) : getString(R.string.reply_to, title));
        heading.setTextColor(0xfff8f8f5);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        heading.setSingleLine(true);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        sheet.addView(heading);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, 0);
        field = new EditText(this);
        CharSequence hint = input.getLabel();
        field.setHint(TextUtils.isEmpty(hint) ? getString(R.string.reply_hint) : hint);
        field.setTextColor(0xfff8f8f5);
        field.setHintTextColor(0x99ebebf5);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setMaxLines(4);
        field.setImeOptions(EditorInfo.IME_ACTION_SEND);
        field.setOnEditorActionListener((view, action, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (action == EditorInfo.IME_ACTION_SEND || enter) {
                send();
                return true;
            }
            return false;
        });
        row.addView(field, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button send = new Button(this);
        send.setText(R.string.send);
        send.setAllCaps(false);
        send.setTextColor(0xff13190f);
        send.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffc1ed9d));
        send.setOnClickListener(view -> send());
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sendParams.setMarginStart(dp(10));
        row.addView(send, sendParams);
        sheet.addView(row);
        setContentView(sheet);
        field.requestFocus();
    }

    private void send() {
        String text = field.getText().toString().trim();
        if (text.isEmpty()) {
            return;
        }
        Intent results = new Intent();
        Bundle values = new Bundle();
        values.putCharSequence(input.getResultKey(), text);
        RemoteInput.addResultsToIntent(new RemoteInput[] {input}, results, values);
        try {
            target.send(this, 0, results);
            Toast.makeText(this, R.string.reply_sent, Toast.LENGTH_SHORT).show();
        } catch (PendingIntent.CanceledException gone) {
            Toast.makeText(this, R.string.reply_failed, Toast.LENGTH_LONG).show();
        }
        finish();
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }
}
