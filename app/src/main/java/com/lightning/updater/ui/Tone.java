/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater.ui;

import com.lightning.updater.R;

public enum Tone {
    GREEN(R.color.up_green_container, R.color.up_green_on_container,
            R.color.up_green_accent, R.color.up_green_on_accent),
    BLUE(R.color.up_blue_container, R.color.up_blue_on_container,
            R.color.up_blue_accent, R.color.up_blue_on_accent),
    VIOLET(R.color.up_violet_container, R.color.up_violet_on_container,
            R.color.up_violet_accent, R.color.up_violet_on_accent),
    LIME(R.color.up_lime_container, R.color.up_lime_on_container,
            R.color.up_lime_accent, R.color.up_lime_on_accent),
    CORAL(R.color.up_coral_container, R.color.up_coral_on_container,
            R.color.up_coral_accent, R.color.up_coral_on_accent),
    SLATE(R.color.up_slate_container, R.color.up_slate_on_container,
            R.color.up_slate_accent, R.color.up_slate_on_accent),
    AMBER(R.color.up_amber_container, R.color.up_amber_on_container,
            R.color.up_amber_accent, R.color.up_amber_on_accent),
    TEAL(R.color.up_teal_container, R.color.up_teal_on_container,
            R.color.up_teal_accent, R.color.up_teal_on_accent);

    public final int container;
    public final int onContainer;
    public final int accent;
    public final int onAccent;

    Tone(int container, int onContainer, int accent, int onAccent) {
        this.container = container;
        this.onContainer = onContainer;
        this.accent = accent;
        this.onAccent = onAccent;
    }
}
