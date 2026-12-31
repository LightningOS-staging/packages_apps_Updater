/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.lightning.updater.R;

import java.util.Locale;

public final class Kit {

    private static final String FONT_FAMILY = "roboto-flex";

    private final Context mContext;
    private final float mDensity;

    public final int background;
    public final int surface;
    public final int high;
    public final int on;
    public final int onVariant;

    public Kit(Context context) {
        mContext = context;
        mDensity = context.getResources().getDisplayMetrics().density;
        background = context.getColor(R.color.up_bg);
        surface = context.getColor(R.color.up_surface);
        high = context.getColor(R.color.up_high);
        on = context.getColor(R.color.up_on);
        onVariant = context.getColor(R.color.up_on_variant);
    }

    public int dp(float value) {
        return Math.round(value * mDensity);
    }

    public MorphDrawable shape(int color, float pressedRadius) {
        return new MorphDrawable(color, dp(pressedRadius), on, dp(6));
    }

    public TextView text(CharSequence text, float size, int weight, int color) {
        TextView view = new TextView(mContext);
        view.setText(text);
        style(view, size, weight, 100, size, color);
        return view;
    }

    public void style(TextView view, float size, int weight, int width, float opticalSize,
            int color) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setAllCaps(false);
        view.setLetterSpacing(0);
        Typeface typeface = Typeface.create(FONT_FAMILY, Typeface.NORMAL);
        view.setTypeface(typeface);
        boolean varied = view.setFontVariationSettings(String.format(Locale.ROOT,
                "'wght' %d, 'wdth' %d, 'opsz' %.0f", weight, width, Math.max(8, opticalSize)));
        if (!varied && weight >= 600) {
            view.setTypeface(typeface, Typeface.BOLD);
        }
    }

    public void lineHeight(TextView view, float size) {
        view.setLineHeight(TypedValue.COMPLEX_UNIT_SP, size);
    }

    public ImageView icon(int icon, int color) {
        ImageView view = new ImageView(mContext);
        view.setImageResource(icon);
        view.setImageTintList(ColorStateList.valueOf(color));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    public FrameLayout badge(Tone tone, PetalDrawable.Shape shape, int icon) {
        FrameLayout badge = new FrameLayout(mContext);
        badge.setBackground(new PetalDrawable(shape, mContext.getColor(tone.accent)));
        badge.addView(icon(icon, mContext.getColor(tone.onAccent)),
                new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        return badge;
    }

    public LinearLayout column() {
        LinearLayout column = new LinearLayout(mContext);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    public TextView label(int text) {
        TextView label = text(mContext.getString(text), 12, 800, onVariant);
        label.setAllCaps(true);
        label.setLetterSpacing(.15f);
        label.setPadding(dp(8), dp(10), dp(8), dp(4));
        label.setAccessibilityHeading(true);
        return label;
    }

    public LinearLayout row(Tone tone, PetalDrawable.Shape shape, int icon, CharSequence title,
            CharSequence summary, View end, View.OnClickListener listener) {
        LinearLayout row = blankRow(14, 12, 16, 12);
        row.setMinimumHeight(dp(70));
        row.addView(badge(tone, shape, icon), new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout texts = column();
        TextView titleView = text(title, 16, 620, on);
        lineHeight(titleView, 20);
        texts.addView(titleView);
        if (!TextUtils.isEmpty(summary)) {
            TextView summaryView = text(summary, 13, 400, onVariant);
            lineHeight(summaryView, 18);
            summaryView.setPadding(0, dp(1), 0, 0);
            texts.addView(summaryView);
        }
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        textParams.setMarginStart(dp(14));
        row.addView(texts, textParams);

        if (end != null) {
            LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            endParams.setMarginStart(dp(14));
            row.addView(end, endParams);
        }
        if (listener != null) {
            row.setOnClickListener(listener);
            role(row, Button.class, null);
        } else {
            row.setFocusable(false);
            row.setScreenReaderFocusable(true);
        }
        return row;
    }

    public LinearLayout blankRow(int start, int top, int end, int bottom) {
        LinearLayout row = new LinearLayout(mContext);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(start), dp(top), dp(end), dp(bottom));
        row.setBackground(shape(surface, 26));
        return row;
    }

    public ImageView chevron() {
        ImageView chevron = icon(R.drawable.ic_up_chevron_right, onVariant);
        chevron.setMinimumWidth(dp(22));
        chevron.setMaxWidth(dp(22));
        chevron.setAdjustViewBounds(true);
        return chevron;
    }

    public LinearLayout group(View... rows) {
        LinearLayout group = column();
        for (View row : rows) {
            addToGroup(group, row);
        }
        return group;
    }

    public void addToGroup(LinearLayout group, View row) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = group.getChildCount() == 0 ? 0 : dp(3);
        group.addView(row, params);
        int last = group.getChildCount() - 1;
        for (int i = 0; i <= last; i++) {
            float top = dp(i == 0 ? 28 : 8);
            float bottom = dp(i == last ? 28 : 8);
            ((MorphDrawable) group.getChildAt(i).getBackground())
                    .setRadii(top, top, bottom, bottom);
        }
    }

    public LinearLayout tile(Tone tone, int icon, CharSequence value, CharSequence label) {
        LinearLayout tile = column();
        tile.setBackground(shape(mContext.getColor(tone.container), 30).setRadius(dp(30)));
        tile.setPadding(dp(16), dp(16), dp(16), dp(16));
        tile.setMinimumHeight(dp(134));
        tile.setScreenReaderFocusable(true);
        tile.addView(icon(icon, mContext.getColor(tone.accent)),
                new LinearLayout.LayoutParams(dp(30), dp(30)));
        tile.addView(new View(mContext), new LinearLayout.LayoutParams(1, dp(8), 1));
        int color = mContext.getColor(tone.onContainer);
        TextView valueView = text(value, 23, 720, color);
        style(valueView, 23, 720, 110, 23, color);
        lineHeight(valueView, 25);
        tile.addView(valueView);
        TextView labelView = text(label, 13, 560, color);
        lineHeight(labelView, 18);
        labelView.setAlpha(.82f);
        tile.addView(labelView);
        return tile;
    }

    public LinearLayout card() {
        LinearLayout card = column();
        card.setBackground(shape(surface, 32).setRadius(dp(32)));
        card.setPadding(dp(20), dp(18), dp(20), dp(20));
        return card;
    }

    public static void role(View view, Class<?> type, ToggleView toggle) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(type.getName());
                if (toggle != null) {
                    info.setCheckable(true);
                    info.setChecked(toggle.isChecked());
                }
            }
        });
    }

    public LinearLayout toggleRow(Tone tone, PetalDrawable.Shape shape, int icon, int title,
            int summary, ToggleView toggle, View.OnClickListener listener) {
        LinearLayout row = row(tone, shape, icon, mContext.getString(title),
                summary == 0 ? null : mContext.getString(summary), toggle, listener);
        role(row, Switch.class, toggle);
        return row;
    }
}
