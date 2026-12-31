/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

public class PetalDrawable extends Drawable {

    public enum Shape {
        COOKIE(9, .055f),
        SUNNY(8, .09f),
        FLOWER(6, .085f),
        CLOVER(4, .14f),
        SCALLOP(12, .045f),
        TRIANGLE(3, .1f);

        final int petals;
        final float depth;

        Shape(int petals, float depth) {
            this.petals = petals;
            this.depth = depth;
        }
    }

    private static final int POINTS = 180;

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final Shape mShape;

    public PetalDrawable(Shape shape, int color) {
        mShape = shape;
        mPaint.setColor(color);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        mPath.reset();
        float scale = Math.min(bounds.width(), bounds.height()) * .47f;
        for (int i = 0; i < POINTS; i++) {
            double angle = 2 * Math.PI * i / POINTS;
            double radius = scale * (1 - mShape.depth
                    + mShape.depth * Math.cos(mShape.petals * angle));
            float x = bounds.exactCenterX() + (float) (radius * Math.sin(angle));
            float y = bounds.exactCenterY() - (float) (radius * Math.cos(angle));
            if (i == 0) {
                mPath.moveTo(x, y);
            } else {
                mPath.lineTo(x, y);
            }
        }
        mPath.close();
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.drawPath(mPath, mPaint);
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
