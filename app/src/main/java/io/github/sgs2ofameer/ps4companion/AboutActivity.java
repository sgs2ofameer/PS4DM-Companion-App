package io.github.sgs2ofameer.ps4companion;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

/** Version, copyright, privacy policy, license and open-source notices. */
public class AboutActivity extends AppCompatActivity {

    static final String RELEASES_URL = "https://github.com/sgs2ofameer/PS4DM-Companion-App/releases";

    static final String DEVELOPER_URL = "https://x.com/sgs2ofameer";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);
        MaterialToolbar tb = findViewById(R.id.toolbar);
        tb.setNavigationOnClickListener(v -> finish());
        tb.setNavigationContentDescription(R.string.back);
        ((TextView) findViewById(R.id.aboutVersion)).setText(getString(R.string.about_version, CrashLog.version(this)));
        findViewById(R.id.rowDeveloper).setOnClickListener(v -> open(DEVELOPER_URL));
        findViewById(R.id.rowReleases).setOnClickListener(v -> open(RELEASES_URL));
    }

    private void open(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception ignored) {
        }
    }
}
