/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.PathInterpolator;

import com.lightning.updater.R;

public class ToggleView extends View {

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mDensity;
    private final int mAccent;
    private final int mOnAccent;
    private final int mOutline;

    private float mPosition;
    private boolean mChecked;

    public ToggleView(Context context, Tone tone, boolean checked) {
        super(context);
        mDensity = getResources().getDisplayMetrics().density;
        mAccent = context.getColor(tone.accent);
        mOnAccent = context.getColor(tone.onAccent);
        mOutline = context.getColor(R.color.up_outline);
        mChecked = checked;
        mPosition = checked ? 1 : 0;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public boolean isChecked() {
        return mChecked;
    }

    public void setChecked(boolean checked) {
        mChecked = checked;
        ValueAnimator animator = ValueAnimator.ofFloat(mPosition, checked ? 1 : 0);
        animator.setDuration(200);
        animator.setInterpolator(new PathInterpolator(.3f, 1.5f, .5f, 1f));
        animator.addUpdateListener(a -> {
            mPosition = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(Math.round(52 * mDensity), Math.round(32 * mDensity));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.save();
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) {
            canvas.scale(-1, 1, getWidth() / 2f, 0);
        }
        canvas.scale(mDensity, mDensity);
        mPaint.setColor(mChecked ? mAccent : mOutline);
        mPaint.setStyle(mChecked ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
        mPaint.setStrokeWidth(2);
        canvas.drawRoundRect(1, 1, 51, 31, 15, 15, mPaint);
        mPaint.setStyle(Paint.Style.FILL);
        mPaint.setColor(mChecked ? mOnAccent : mOutline);
        canvas.drawCircle(16 + 20 * mPosition, 16, 8 + 4 * mPosition, mPaint);
        canvas.restore();
    }
}
