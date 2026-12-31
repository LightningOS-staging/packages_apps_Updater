/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

import androidx.core.math.MathUtils;

public class MorphDrawable extends Drawable {

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFocusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float[] mCorners = new float[8];
    private final float[] mRest = new float[4];
    private final float mPressedRadius;

    private ValueAnimator mPressAnimator;
    private float mPress;
    private boolean mPressed;
    private boolean mFocused;

    public MorphDrawable(int color, float pressedRadius, int focusColor, float focusWidth) {
        mPaint.setColor(color);
        mPressedRadius = pressedRadius;
        mFocusPaint.setStyle(Paint.Style.STROKE);
        mFocusPaint.setColor(focusColor);
        mFocusPaint.setStrokeWidth(focusWidth);
    }

    public MorphDrawable setRadii(float topStart, float topEnd, float bottomEnd,
            float bottomStart) {
        mRest[0] = topStart;
        mRest[1] = topEnd;
        mRest[2] = bottomEnd;
        mRest[3] = bottomStart;
        invalidateSelf();
        return this;
    }

    public MorphDrawable setRadius(float radius) {
        return setRadii(radius, radius, radius, radius);
    }

    public void setColor(int color) {
        mPaint.setColor(color);
        invalidateSelf();
    }

    public void animateColorFrom(int from) {
        int to = mPaint.getColor();
        ValueAnimator animator = ValueAnimator.ofObject(new ArgbEvaluator(), from, to);
        animator.setDuration(500);
        animator.addUpdateListener(a -> setColor((int) a.getAnimatedValue()));
        animator.start();
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressed = false;
        boolean focused = false;
        for (int attr : state) {
            pressed |= attr == android.R.attr.state_pressed;
            focused |= attr == android.R.attr.state_focused;
        }
        if (focused != mFocused) {
            mFocused = focused;
            invalidateSelf();
        }
        if (pressed != mPressed) {
            mPressed = pressed;
            animatePress(pressed ? 1f : 0f);
        }
        return true;
    }

    private void animatePress(float target) {
        if (mPressAnimator != null) {
            mPressAnimator.cancel();
        }
        mPressAnimator = ValueAnimator.ofFloat(mPress, target);
        mPressAnimator.setDuration(250);
        mPressAnimator.setInterpolator(new PathInterpolator(.3f, 1.6f, .5f, 1f));
        mPressAnimator.addUpdateListener(a -> {
            mPress = (float) a.getAnimatedValue();
            invalidateSelf();
        });
        mPressAnimator.start();
    }

    @Override
    public void draw(Canvas canvas) {
        boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float max = Math.min(getBounds().width(), getBounds().height()) / 2f;
        for (int i = 0; i < 4; i++) {
            float rest = Math.min(mRest[rtl ? i ^ 1 : i], max);
            float radius = MathUtils.clamp(rest + (mPressedRadius - rest) * mPress, 0f, max);
            mCorners[i * 2] = radius;
            mCorners[i * 2 + 1] = radius;
        }
        mPath.rewind();
        mPath.addRoundRect(getBounds().left, getBounds().top, getBounds().right,
                getBounds().bottom, mCorners, Path.Direction.CW);
        canvas.drawPath(mPath, mPaint);
        if (mFocused) {
            canvas.save();
            canvas.clipPath(mPath);
            canvas.drawPath(mPath, mFocusPaint);
            canvas.restore();
        }
    }

    @Override
    public void setAlpha(int alpha) {
        mPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
        mPaint.setColorFilter(filter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
