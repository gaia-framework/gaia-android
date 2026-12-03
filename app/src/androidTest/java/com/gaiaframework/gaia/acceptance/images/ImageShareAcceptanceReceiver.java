package com.gaiaframework.gaia;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Test APK only. Java avoids relying on Kotlin classes deduplicated into the target APK. */
public final class ImageShareAcceptanceReceiver extends Activity {
    @Override
    @SuppressWarnings("deprecation")
    public void onCreate(Bundle state) {
        super.onCreate(state);
        try {
            Uri uri = getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri == null || !"content".equals(uri.getScheme())
                    || (getIntent().getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
                throw new IllegalStateException("Missing temporary content grant");
            }
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IllegalStateException("Missing original image");
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > 40 * 1024 * 1024) throw new IllegalStateException("Oversized image");
                    digest.update(buffer, 0, count);
                }
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format("%02x", value));
            String receipt = SystemClock.elapsedRealtime() + "|" + getIntent().getType() + "|" + hash;
            // Metadata only, in the separate test UID. No image bytes or retained account state.
            try (FileOutputStream output = new FileOutputStream(new File(getFilesDir(), "image-share-receipt.txt"))) {
                output.write(receipt.getBytes(StandardCharsets.UTF_8));
            }
            TextView label = new TextView(this);
            label.setText("Received " + getIntent().getType() + " " + hash);
            setContentView(label);
        } catch (Exception failure) {
            throw new IllegalStateException("Original image acceptance failed", failure);
        }
    }
}
