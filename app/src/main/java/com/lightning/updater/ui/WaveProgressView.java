/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

import androidx.core.math.MathUtils;

public class WaveProgressView extends View {

    private final Paint mActive = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float mDensity;
    private final boolean mRunning;

    private float mTarget;
    private float mShown = -1;
    private float mPhase;
    private long mLastFrame;

    public WaveProgressView(Context context, int accent, int track, boolean running) {
        super(context);
        mDensity = getResources().getDisplayMetrics().density;
        mRunning = running;
        for (Paint paint : new Paint[] {mActive, mTrack}) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(6);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }
        mActive.setColor(accent);
        mTrack.setColor(track);
        mDot.setColor(accent);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setProgress(float progress) {
        mTarget = MathUtils.clamp(progress, 0f, 1f);
        if (mShown < 0) {
            mShown = mTarget;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean animate = mRunning && ValueAnimator.areAnimatorsEnabled();
        if (animate) {
            long now = SystemClock.uptimeMillis();
            long elapsed = mLastFrame == 0 ? 0 : Math.min(60, now - mLastFrame);
            mLastFrame = now;
            mPhase = (float) ((mPhase + elapsed / 170f) % (2 * Math.PI));
            mShown += (mTarget - mShown) * Math.min(1f, elapsed / 250f);
        } else {
            mShown = mTarget;
        }

        canvas.save();
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            canvas.scale(-1, 1, getWidth() / 2f, 0);
        }
        canvas.scale(mDensity, mDensity);
        float width = getWidth() / mDensity;
        float middle = getHeight() / mDensity / 2;
        float end = 6 + (width - 12) * mShown;
        if (end + 14 < width - 6) {
            canvas.drawLine(end + 14, middle, width - 6, middle, mTrack);
            canvas.drawCircle(width - 6, middle, 3, mDot);
        }
        float amplitude = mRunning ? 4 : 0;
        mPath.rewind();
        mPath.moveTo(6, middle + amplitude * (float) Math.sin(6 / 6.4 - mPhase));
        for (float x = 8; x <= end; x += 2) {
            mPath.lineTo(x, middle + amplitude * (float) Math.sin(x / 6.4 - mPhase));
        }
        mPath.lineTo(end, middle + amplitude * (float) Math.sin(end / 6.4 - mPhase));
        canvas.drawPath(mPath, mActive);
        canvas.restore();

        if (animate) {
            postInvalidateOnAnimation();
        }
    }
}
