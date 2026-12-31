/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater;

import android.app.Activity;
import android.util.Log;

import com.lightning.updater.download.DownloadClient;
import com.lightning.updater.misc.Utils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

class Changelog {

    enum State { LOADING, READY, MISSING, FAILED }

    private static final String TAG = "Changelog";
    private static final int MAX_BYTES = 256 * 1024;

    private final Activity mActivity;
    private final Runnable mOnChanged;
    private final File mCache;

    private State mState = State.LOADING;
    private String mText = "";
    private boolean mBusy;

    Changelog(Activity activity, Runnable onChanged) {
        mActivity = activity;
        mOnChanged = onChanged;
        mCache = new File(activity.getCacheDir(), "changelog.txt");
        mText = read(mCache);
        if (!mText.isEmpty()) {
            mState = State.READY;
        }
    }

    State getState() {
        return mState;
    }

    String getText() {
        return mText;
    }

    void refresh() {
        if (mBusy) {
            return;
        }
        File download = new File(mCache.getPath() + UUID.randomUUID());
        boolean[] missing = new boolean[1];
        try {
            DownloadClient client = new DownloadClient.Builder()
                    .setUrl(Utils.getChangelogURL(mActivity))
                    .setDestination(download)
                    .setDownloadCallback(new DownloadClient.DownloadCallback() {
                        @Override
                        public void onResponse(DownloadClient.Headers headers) {
                            String status = headers.get(null);
                            missing[0] = status != null && status.contains(" 404");
                        }

                        @Override
                        public void onSuccess() {
                            finish(download, State.MISSING);
                        }

                        @Override
                        public void onFailure(boolean cancelled) {
                            finish(download, missing[0] ? State.MISSING : State.FAILED);
                        }
                    })
                    .build();
            mBusy = true;
            client.start();
        } catch (IOException e) {
            Log.e(TAG, "Could not request the changelog", e);
            update("", State.FAILED);
        }
    }

    private void finish(File download, State fallback) {
        String text = read(download);
        if (!text.isEmpty() && fallback == State.MISSING && download.renameTo(mCache)) {
            Log.d(TAG, "Changelog updated");
        } else {
            text = "";
            if (fallback == State.MISSING) {
                mCache.delete();
            }
        }
        download.delete();
        String result = text;
        mActivity.runOnUiThread(() -> update(result, fallback));
    }

    private void update(String text, State fallback) {
        mBusy = false;
        if (!text.isEmpty()) {
            mText = text;
            mState = State.READY;
        } else if (fallback == State.MISSING) {
            mText = "";
            mState = State.MISSING;
        } else if (mText.isEmpty()) {
            mState = State.FAILED;
        }
        mOnChanged.run();
    }

    private static String read(File file) {
        if (!file.exists()) {
            return "";
        }
        try (InputStream stream = Files.newInputStream(file.toPath())) {
            return new String(stream.readNBytes(MAX_BYTES), StandardCharsets.UTF_8)
                    .replace("\r", "").strip();
        } catch (IOException e) {
            Log.e(TAG, "Could not read the changelog", e);
            return "";
        }
    }
}
