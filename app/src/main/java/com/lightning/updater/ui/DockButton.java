/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.LinearLayout;

public class DockButton extends Button {

    private static final float PRESSED_WEIGHT = 2;

    private final float mWeight;
    private ValueAnimator mAnimator;

    public DockButton(Context context, Kit kit, CharSequence label, int color, int textColor,
            float weight, Runnable action) {
        super(context);
        mWeight = weight;
        kit.style(this, 17, 680, 100, 17, textColor);
        setText(label);
        setGravity(Gravity.CENTER);
        setMinWidth(0);
        setMinimumWidth(0);
        setMinHeight(0);
        setMinimumHeight(0);
        setPadding(kit.dp(10), 0, kit.dp(10), 0);
        setStateListAnimator(null);
        setMaxLines(1);
        setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP);
        setBackground(kit.shape(color, 18).setRadius(kit.dp(31)));
        setLayoutParams(new LinearLayout.LayoutParams(0, kit.dp(62), weight));
        setOnClickListener(v -> {
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            action.run();
        });
    }

    @Override
    public void setPressed(boolean pressed) {
        boolean changed = pressed != isPressed();
        super.setPressed(pressed);
        ViewGroup.LayoutParams params = getLayoutParams();
        if (!changed || !(params instanceof LinearLayout.LayoutParams)) {
            return;
        }
        if (mAnimator != null) {
            mAnimator.cancel();
        }
        LinearLayout.LayoutParams linear = (LinearLayout.LayoutParams) params;
        mAnimator = ValueAnimator.ofFloat(linear.weight, pressed ? PRESSED_WEIGHT : mWeight);
        mAnimator.setDuration(300);
        mAnimator.setInterpolator(new PathInterpolator(.3f, 1.4f, .5f, 1f));
        mAnimator.addUpdateListener(a -> {
            linear.weight = (float) a.getAnimatedValue();
            requestLayout();
        });
        mAnimator.start();
    }
}
