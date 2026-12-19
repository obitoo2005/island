package dev.island;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;

public final class AboutActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Compat.edgeToEdge(getWindow());
        setContentView(R.layout.activity_about);
        PageInsets.apply(findViewById(R.id.page));
        Silk.enter(findViewById(R.id.page));
        findViewById(R.id.about_back).setOnClickListener(v -> finish());
        TextView version = findViewById(R.id.version_value);
        TextView build = findViewById(R.id.build_value);
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null) version.setText(info.versionName);
            build.setText(getString(R.string.build_code, info.getLongVersionCode()));
        } catch (PackageManager.NameNotFoundException unavailable) {
            // Leave the fallback labels in place if the package manager is unavailable.
        }
        ((TextView) findViewById(R.id.android_value)).setText(Build.VERSION.RELEASE);
    }
}
