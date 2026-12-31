/*
 * SPDX-FileCopyrightText: 2026 LightningOS
 * SPDX-License-Identifier: Apache-2.0
 */
package com.lightning.updater;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.graphics.text.LineBreaker;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.preference.PreferenceManager;

import com.lightning.updater.controller.UpdaterController;
import com.lightning.updater.controller.UpdaterService;
import com.lightning.updater.misc.BuildInfo;
import com.lightning.updater.misc.BuildInfoUtils;
import com.lightning.updater.misc.Constants;
import com.lightning.updater.misc.StringGenerator;
import com.lightning.updater.misc.Utils;
import com.lightning.updater.model.Update;
import com.lightning.updater.model.UpdateInfo;
import com.lightning.updater.model.UpdateStatus;
import com.lightning.updater.ui.DockButton;
import com.lightning.updater.ui.Kit;
import com.lightning.updater.ui.MorphDrawable;
import com.lightning.updater.ui.PetalDrawable;
import com.lightning.updater.ui.PetalDrawable.Shape;
import com.lightning.updater.ui.ToggleView;
import com.lightning.updater.ui.Tone;
import com.lightning.updater.ui.WaveProgressView;

import java.io.IOException;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Consumer;

class UpdaterScreen {

    enum Page { MAIN, PREFERENCES, DOWNLOADS, CHANGELOG }

    private enum Stage {
        CURRENT(Tone.GREEN, Shape.COOKIE, R.drawable.ic_up_check),
        UNCHECKED(Tone.GREEN, Shape.COOKIE, R.drawable.ic_up_sync),
        WAITING(Tone.GREEN, Shape.COOKIE, R.drawable.ic_up_bolt),
        CHECKING(Tone.SLATE, Shape.SCALLOP, R.drawable.ic_up_sync),
        FOUND(Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_bolt),
        DOWNLOADED(Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_bolt),
        DOWNLOADING(Tone.BLUE, Shape.SUNNY, 0),
        VERIFYING(Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_shield),
        INSTALLING(Tone.VIOLET, Shape.FLOWER, 0),
        READY(Tone.LIME, Shape.CLOVER, R.drawable.ic_up_restart_alt),
        FAILED(Tone.CORAL, Shape.TRIANGLE, R.drawable.ic_up_wifi_off);

        final Tone tone;
        final Shape shape;
        final int icon;

        Stage(Tone tone, Shape shape, int icon) {
            this.tone = tone;
            this.shape = shape;
            this.icon = icon;
        }

        boolean isActive() {
            return this == DOWNLOADING || this == VERIFYING || this == INSTALLING;
        }

        boolean showsBuild() {
            return this == CURRENT || this == UNCHECKED || this == WAITING || this == CHECKING;
        }
    }

    private static final String TAG = "UpdaterScreen";
    private static final int MAX_CONTENT_WIDTH = 640;
    private static final long TOAST_DURATION = 3500;

    private final UpdatesActivity mActivity;
    private final UpdatesListAdapter mActions;
    private final Kit mKit;
    private final SharedPreferences mPrefs;
    private final Changelog mChangelog;
    private final BuildInfo mBuild = BuildInfo.fromSystem();
    private final Set<String> mDismissed = new HashSet<>();

    private final FrameLayout mRoot;
    private final FrameLayout mPageHost;
    private final FrameLayout mSheetHost;
    private final OnBackPressedCallback mBackCallback;

    private UpdaterController mController;
    private Page mPage = Page.MAIN;
    private Stage mStage = Stage.CURRENT;
    private UpdateInfo mUpdate;
    private boolean mPaused;
    private boolean mChecking;
    private boolean mSheetCancelable;
    private Runnable mSheetCancelled;
    private Insets mInsets = Insets.NONE;

    private ScrollView mScroll;
    private int mContainerColor;
    private TextView mNumber;
    private WaveProgressView mWave;
    private TextView mMetaStart;
    private TextView mMetaEnd;
    private ObjectAnimator mSpin;

    private String mRateId;
    private boolean mRateFinalizing;
    private int mRateProgress;
    private long mRateTime;

    private TextView mToast;
    private final Runnable mHideToast = this::hideToast;

    UpdaterScreen(UpdatesActivity activity, UpdatesListAdapter actions) {
        mActivity = activity;
        mActions = actions;
        mKit = new Kit(activity);
        mPrefs = PreferenceManager.getDefaultSharedPreferences(activity);
        mChangelog = new Changelog(activity, this::onChangelogChanged);

        mRoot = new FrameLayout(activity);
        mRoot.setId(R.id.main_container);
        mRoot.setBackgroundColor(mKit.background);
        mPageHost = new FrameLayout(activity);
        mSheetHost = new FrameLayout(activity);
        mRoot.addView(mPageHost, matchParent());
        mRoot.addView(mSheetHost, matchParent());
        mRoot.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            if (!insets.equals(mInsets)) {
                mInsets = insets;
                render(true);
            }
            return WindowInsets.CONSUMED;
        });

        mBackCallback = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                if (mSheetHost.getChildCount() > 0) {
                    cancelSheet();
                } else {
                    open(Page.MAIN);
                }
            }
        };
        activity.getOnBackPressedDispatcher().addCallback(activity, mBackCallback);
        render(false);
    }

    View getView() {
        return mRoot;
    }

    Page getPage() {
        return mPage;
    }

    void open(Page page) {
        mPage = page;
        render(false);
    }

    void setController(UpdaterController controller) {
        mController = controller;
        if (controller != null) {
            mChangelog.refresh();
        }
        refresh();
    }

    void setChecking(boolean checking) {
        mChecking = checking;
        if (checking) {
            mDismissed.clear();
            if (mController != null) {
                mChangelog.refresh();
            }
        }
        refresh();
    }

    void refresh() {
        if (mPage == Page.MAIN || mPage == Page.DOWNLOADS) {
            render(true);
        }
    }

    void onProgress(UpdateInfo update) {
        if (mPage != Page.MAIN) {
            return;
        }
        Stage stage = mStage;
        String id = mUpdate == null ? null : mUpdate.getDownloadId();
        boolean paused = mPaused;
        resolveStage();
        boolean same = stage == mStage && paused == mPaused && mUpdate != null
                && mUpdate.getDownloadId().equals(id) && mWave != null;
        if (!same) {
            render(true);
        } else if (mUpdate.getDownloadId().equals(update.getDownloadId())) {
            bindProgress();
        }
    }

    private void onChangelogChanged() {
        if (mActivity.isDestroyed()) {
            return;
        }
        if (mPage == Page.CHANGELOG || mPage == Page.MAIN && !mStage.showsBuild()) {
            render(true);
        }
    }

    private void resolveStage() {
        mUpdate = null;
        mPaused = false;
        int best = 0;
        if (mController != null) {
            for (UpdateInfo update : mController.getUpdates()) {
                int rank = rank(update);
                if (rank > best || rank > 0 && rank == best
                        && update.getTimestamp() > mUpdate.getTimestamp()) {
                    best = rank;
                    mUpdate = update;
                }
            }
        }
        if (mChecking && best < 4) {
            mStage = Stage.CHECKING;
            return;
        }
        if (mUpdate == null) {
            mStage = lastCheck() > 0 ? Stage.CURRENT : Stage.UNCHECKED;
            return;
        }
        if ((best == 7 || best == 1) && mDismissed.contains(mUpdate.getDownloadId())) {
            mStage = Stage.WAITING;
            return;
        }
        switch (best) {
            case 7:
                mStage = Stage.READY;
                break;
            case 6:
                mStage = Stage.INSTALLING;
                mPaused = mUpdate.getStatus() == UpdateStatus.INSTALLATION_SUSPENDED;
                break;
            case 5:
                mStage = Stage.VERIFYING;
                break;
            case 4:
                mStage = Stage.DOWNLOADING;
                break;
            case 3:
                mStage = Stage.FAILED;
                break;
            case 2:
                mStage = Stage.DOWNLOADING;
                mPaused = true;
                break;
            default:
                mStage = isVerified(mUpdate) ? Stage.DOWNLOADED : Stage.FOUND;
        }
    }

    private int rank(UpdateInfo update) {
        String id = update.getDownloadId();
        UpdateStatus status = update.getStatus();
        if (mController.isWaitingForReboot(id)) {
            return 7;
        } else if (status == UpdateStatus.INSTALLING
                || status == UpdateStatus.INSTALLATION_SUSPENDED
                || mController.isInstallingUpdate(id)) {
            return 6;
        } else if (mController.isVerifyingUpdate(id)) {
            return 5;
        } else if (mController.isDownloading(id)) {
            return 4;
        } else if (status == UpdateStatus.PAUSED_ERROR
                || status == UpdateStatus.VERIFICATION_FAILED
                || status == UpdateStatus.INSTALLATION_FAILED) {
            return 3;
        } else if (!Utils.canInstall(update)) {
            return 0;
        } else if (isIncomplete(update)) {
            return 2;
        } else if (Update.LOCAL_ID.equals(id)) {
            return 0;
        }
        return isVerified(update) || update.getAvailableOnline() ? 1 : 0;
    }

    private static boolean isVerified(UpdateInfo update) {
        return update.getPersistentStatus() == UpdateStatus.Persistent.VERIFIED;
    }

    private static boolean isIncomplete(UpdateInfo update) {
        return update.getPersistentStatus() == UpdateStatus.Persistent.INCOMPLETE;
    }

    private long lastCheck() {
        return mPrefs.getLong(Constants.PREF_LAST_UPDATE_CHECK, 0);
    }

    private void render(boolean keepScroll) {
        int scroll = keepScroll && mScroll != null ? mScroll.getScrollY() : 0;
        if (mSpin != null) {
            mSpin.cancel();
            mSpin = null;
        }
        mNumber = null;
        mWave = null;
        mMetaStart = null;
        mMetaEnd = null;
        resolveStage();

        LinearLayout content = mKit.column();
        mPageHost.removeAllViews();
        mScroll = new ScrollView(mActivity);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        mScroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mPageHost.addView(mScroll, matchParent());

        LinearLayout dock = null;
        int title;
        switch (mPage) {
            case PREFERENCES:
                title = R.string.up_preferences;
                addPageHeader(content, Tone.SLATE, Shape.SCALLOP, R.drawable.ic_up_tune, title,
                        mActivity.getString(R.string.up_preferences_page_summary));
                addPreferences(content);
                break;
            case DOWNLOADS:
                title = R.string.up_downloads;
                addPageHeader(content, Tone.AMBER, Shape.COOKIE, R.drawable.ic_up_folder_zip,
                        title, mActivity.getString(R.string.up_downloads_page_summary));
                addDownloads(content);
                break;
            case CHANGELOG:
                title = R.string.up_changelog;
                addPageHeader(content, Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_article, title,
                        changelogBuild());
                LinearLayout card = mKit.card();
                TextView text = changelogText(15);
                text.setTextIsSelectable(true);
                card.addView(text);
                addBlock(content, card);
                break;
            default:
                title = stageTitle();
                addMain(content);
                dock = createDock();
        }
        mPageHost.setAccessibilityPaneTitle(mActivity.getString(title));

        int bottom = mKit.dp(32) + mInsets.bottom;
        if (dock != null) {
            int dockBottom = Math.max(mKit.dp(22), mInsets.bottom + mKit.dp(8));
            dock.setPadding(sideLeft(), mKit.dp(26), sideRight(), dockBottom);
            mPageHost.addView(dock, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM));
            bottom = mKit.dp(26 + 62 + 14) + dockBottom;
        }
        content.setPadding(0, 0, 0, bottom);
        if (scroll > 0) {
            ScrollView view = mScroll;
            view.getViewTreeObserver().addOnPreDrawListener(
                    new ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            view.getViewTreeObserver().removeOnPreDrawListener(this);
                            view.scrollTo(0, scroll);
                            return true;
                        }
                    });
        }
        updateBackCallback();
    }

    private void addMain(LinearLayout content) {
        addStageHeader(content);
        if (mStage.isActive()) {
            addProgress(content);
        }
        if (mStage.showsBuild()) {
            addBuild(content);
        } else {
            LinearLayout preview = mKit.blankRow(20, 18, 20, 18);
            TextView text = changelogText(14);
            text.setMaxLines(4);
            text.setEllipsize(TextUtils.TruncateAt.END);
            preview.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            addGroup(content, R.string.up_whats_new, preview,
                    navRow(Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_article,
                            R.string.up_full_changelog,
                            mActivity.getString(R.string.up_full_changelog_summary),
                            Page.CHANGELOG));
        }
        int saved = savedBuilds().size();
        addGroup(content, R.string.up_more,
                navRow(Tone.SLATE, Shape.SCALLOP, R.drawable.ic_up_tune, R.string.up_preferences,
                        intervalSummary(), Page.PREFERENCES),
                navRow(Tone.AMBER, Shape.COOKIE, R.drawable.ic_up_folder_zip,
                        R.string.up_downloads, saved == 0
                                ? mActivity.getString(R.string.up_no_saved_builds)
                                : mActivity.getResources().getQuantityString(
                                        R.plurals.up_saved_builds, saved, saved),
                        Page.DOWNLOADS));
        addSupport(content);
    }

    private void addStageHeader(LinearLayout content) {
        LinearLayout header = header(mStage.tone);
        FrameLayout top = new FrameLayout(mActivity);
        top.addView(glassButton(R.drawable.ic_up_arrow_back, R.string.up_back,
                        mActivity::finish),
                new FrameLayout.LayoutParams(mKit.dp(48), mKit.dp(48), Gravity.START));
        top.addView(glassButton(R.drawable.ic_up_tune, R.string.up_preferences,
                        () -> open(Page.PREFERENCES)),
                new FrameLayout.LayoutParams(mKit.dp(48), mKit.dp(48), Gravity.END));
        header.addView(top);

        FrameLayout hero = new FrameLayout(mActivity);
        View shape = new View(mActivity);
        shape.setBackground(new PetalDrawable(mStage.shape, color(mStage.tone.accent)));
        hero.addView(shape, new FrameLayout.LayoutParams(mKit.dp(176), mKit.dp(176),
                Gravity.CENTER));
        int onAccent = color(mStage.tone.onAccent);
        if (mStage.icon == 0) {
            mNumber = new TextView(mActivity);
            mKit.style(mNumber, 48, 760, 118, 48, onAccent);
            mNumber.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 48);
            mNumber.setLetterSpacing(-.042f);
            mNumber.setFontFeatureSettings("tnum");
            hero.addView(mNumber, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER));
        } else {
            hero.addView(mKit.icon(stageIcon(), onAccent), new FrameLayout.LayoutParams(
                    mKit.dp(84), mKit.dp(84), Gravity.CENTER));
        }
        if ((mStage.isActive() || mStage == Stage.CHECKING) && !mPaused) {
            mSpin = ObjectAnimator.ofFloat(shape, View.ROTATION, 0, 360);
            mSpin.setDuration(14000);
            mSpin.setInterpolator(new LinearInterpolator());
            mSpin.setRepeatCount(ValueAnimator.INFINITE);
            mSpin.start();
        }
        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, mKit.dp(176));
        heroParams.topMargin = mKit.dp(6);
        heroParams.bottomMargin = mKit.dp(14);
        header.addView(hero, heroParams);
        addTitle(header, mActivity.getString(stageTitle()), stageSummary(), 46, 47, mStage.tone);
        content.addView(header);
    }

    private void addPageHeader(LinearLayout content, Tone tone, Shape shape, int icon, int title,
            CharSequence summary) {
        LinearLayout header = header(tone);
        FrameLayout top = new FrameLayout(mActivity);
        top.addView(glassButton(R.drawable.ic_up_arrow_back, R.string.up_back,
                        () -> open(Page.MAIN)),
                new FrameLayout.LayoutParams(mKit.dp(48), mKit.dp(48), Gravity.START));
        View badge = mKit.badge(tone, shape, icon);
        badge.setPivotX(isRtl() ? 0 : mKit.dp(44));
        badge.setPivotY(0);
        badge.setScaleX(1.4f);
        badge.setScaleY(1.4f);
        top.setClipChildren(false);
        header.setClipChildren(false);
        header.setClipToPadding(false);
        top.addView(badge, new FrameLayout.LayoutParams(mKit.dp(44), mKit.dp(44), Gravity.END));
        header.addView(top);
        View gap = new View(mActivity);
        header.addView(gap, new LinearLayout.LayoutParams(1, mKit.dp(30)));
        addTitle(header, mActivity.getString(title), summary, 40, 42, tone);
        content.addView(header);
    }

    private LinearLayout header(Tone tone) {
        LinearLayout header = mKit.column();
        int container = color(tone.container);
        MorphDrawable background = mKit.shape(container, 44)
                .setRadii(0, 0, mKit.dp(44), mKit.dp(44));
        header.setBackground(background);
        if (mContainerColor != 0 && mContainerColor != container) {
            background.animateColorFrom(mContainerColor);
        }
        mContainerColor = container;
        header.setPadding(sideLeft() + mKit.dp(2),
                Math.max(mKit.dp(18), mInsets.top + mKit.dp(8)),
                sideRight() + mKit.dp(2), mKit.dp(28));
        return header;
    }

    private void addTitle(LinearLayout header, String title, CharSequence summary, float size,
            float lineHeight, Tone tone) {
        TextView titleView = new TextView(mActivity);
        titleView.setText(title);
        mKit.style(titleView, size, 660, 112, 144, color(tone.onContainer));
        titleView.setLetterSpacing(-1.1f / size);
        titleView.setBreakStrategy(LineBreaker.BREAK_STRATEGY_BALANCED);
        mKit.lineHeight(titleView, lineHeight);
        titleView.setAccessibilityHeading(true);
        header.addView(titleView);
        TextView summaryView = mKit.text(summary, 15, 540, color(tone.onContainer));
        mKit.lineHeight(summaryView, 20);
        summaryView.setAlpha(.84f);
        summaryView.setPadding(0, mKit.dp(8), 0, 0);
        header.addView(summaryView);
    }

    private ImageButton glassButton(int icon, int label, Runnable action) {
        ImageButton button = new ImageButton(mActivity);
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(color(
                mPage == Page.MAIN ? mStage.tone.onContainer : pageTone().onContainer)));
        button.setBackground(mKit.shape(mActivity.getColor(R.color.up_glass), 14)
                .setRadius(mKit.dp(24)));
        button.setPadding(mKit.dp(12), mKit.dp(12), mKit.dp(12), mKit.dp(12));
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        button.setContentDescription(mActivity.getString(label));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private Tone pageTone() {
        switch (mPage) {
            case PREFERENCES:
                return Tone.SLATE;
            case DOWNLOADS:
                return Tone.AMBER;
            case CHANGELOG:
                return Tone.TEAL;
            default:
                return mStage.tone;
        }
    }

    private int stageIcon() {
        if (mStage == Stage.FAILED && mUpdate.getStatus() == UpdateStatus.VERIFICATION_FAILED) {
            return R.drawable.ic_up_shield;
        } else if (mStage == Stage.FAILED
                && mUpdate.getStatus() == UpdateStatus.INSTALLATION_FAILED) {
            return R.drawable.ic_up_build;
        }
        return mStage.icon;
    }

    private int stageTitle() {
        switch (mStage) {
            case UNCHECKED:
                return R.string.up_unchecked;
            case WAITING:
                return R.string.up_waiting;
            case CHECKING:
                return R.string.up_checking;
            case FOUND:
                return R.string.up_found;
            case DOWNLOADED:
                return R.string.up_downloaded;
            case DOWNLOADING:
                return mPaused ? R.string.up_paused : R.string.up_downloading;
            case VERIFYING:
                return R.string.up_verifying;
            case INSTALLING:
                return mPaused ? R.string.up_on_hold : R.string.up_installing;
            case READY:
                return R.string.up_ready;
            case FAILED:
                if (mUpdate.getStatus() == UpdateStatus.VERIFICATION_FAILED) {
                    return R.string.up_failed_verify;
                }
                return mUpdate.getStatus() == UpdateStatus.INSTALLATION_FAILED
                        ? R.string.up_failed_install : R.string.up_failed_download;
            default:
                return R.string.up_current;
        }
    }

    private CharSequence stageSummary() {
        if (mPaused) {
            return mActivity.getString(R.string.up_paused_summary);
        }
        switch (mStage) {
            case UNCHECKED:
                return mActivity.getString(R.string.up_unchecked_summary);
            case WAITING:
                return mActivity.getString(mController.isWaitingForReboot(mUpdate.getDownloadId())
                        ? R.string.up_waiting_restart
                        : isVerified(mUpdate) ? R.string.up_waiting_install
                                : R.string.up_waiting_download, title(mUpdate));
            case CHECKING:
                return mActivity.getString(R.string.up_checking_summary);
            case FOUND:
            case DOWNLOADED:
                return mActivity.getString(R.string.up_found_summary, title(mUpdate),
                        date(mUpdate.getTimestamp()), size(mUpdate.getFileSize()));
            case DOWNLOADING:
                return mActivity.getString(R.string.up_downloading_summary);
            case VERIFYING:
                return mActivity.getString(R.string.up_verifying_summary);
            case INSTALLING:
                return mActivity.getString(mController.isInstallingABUpdate()
                        ? R.string.up_installing_summary : R.string.up_installing_summary_recovery);
            case READY:
                return mActivity.getString(R.string.up_ready_summary);
            case FAILED:
                if (mUpdate.getStatus() == UpdateStatus.VERIFICATION_FAILED) {
                    return mActivity.getString(R.string.up_failed_verify_summary);
                } else if (mUpdate.getStatus() == UpdateStatus.INSTALLATION_FAILED) {
                    return mActivity.getString(R.string.up_failed_install_summary);
                }
                return mActivity.getString(R.string.up_failed_download_summary,
                        NumberFormat.getPercentInstance().format(mUpdate.getProgress() / 100f));
            default:
                String time = DateUtils.formatDateTime(mActivity, lastCheck(),
                        DateUtils.FORMAT_SHOW_TIME);
                return DateUtils.isToday(lastCheck())
                        ? mActivity.getString(R.string.up_checked_today, time)
                        : mActivity.getString(R.string.up_checked_on, DateUtils.formatDateTime(
                                mActivity, lastCheck(), DateUtils.FORMAT_SHOW_DATE
                                        | DateUtils.FORMAT_ABBREV_MONTH), time);
        }
    }

    private void addProgress(LinearLayout content) {
        LinearLayout card = mKit.card();
        mWave = new WaveProgressView(mActivity, color(mStage.tone.accent),
                color(mStage.tone.container), !mPaused);
        card.addView(mWave, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, mKit.dp(20)));

        LinearLayout meta = new LinearLayout(mActivity);
        mMetaStart = mKit.text("", 14, 620, mKit.on);
        mMetaEnd = mKit.text("", 14, 540, mKit.onVariant);
        mMetaStart.setFontFeatureSettings("tnum");
        mMetaEnd.setFontFeatureSettings("tnum");
        mMetaEnd.setGravity(Gravity.END);
        meta.addView(mMetaStart, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        endParams.setMarginStart(mKit.dp(12));
        meta.addView(mMetaEnd, endParams);
        meta.setPadding(0, mKit.dp(12), 0, 0);
        card.addView(meta);

        int step = mStage == Stage.DOWNLOADING ? 0 : mStage == Stage.VERIFYING ? 1 : 2;
        int[] names = {R.string.up_step_download, R.string.up_step_verify,
                R.string.up_step_install, R.string.up_step_restart};
        LinearLayout steps = new LinearLayout(mActivity);
        steps.setPadding(0, mKit.dp(18), 0, 0);
        for (int i = 0; i < names.length; i++) {
            Tone tone = mStage.tone;
            TextView pill = mKit.text(mActivity.getString(names[i]), 12, 680,
                    i < step ? color(tone.onContainer)
                            : i == step ? color(tone.onAccent) : mKit.onVariant);
            float start = mKit.dp(i == 0 || i == step ? 18 : 8);
            float end = mKit.dp(i == names.length - 1 || i == step ? 18 : 8);
            pill.setBackground(mKit.shape(i < step ? color(tone.container)
                    : i == step ? color(tone.accent) : mKit.high, 18)
                    .setRadii(start, end, end, start));
            pill.setGravity(Gravity.CENTER);
            pill.setMaxLines(1);
            pill.setPadding(mKit.dp(6), 0, mKit.dp(6), 0);
            pill.setAutoSizeTextTypeUniformWithConfiguration(8, 12, 1,
                    TypedValue.COMPLEX_UNIT_SP);
            if (i <= step) {
                pill.setStateDescription(mActivity.getString(i < step
                        ? R.string.up_step_done : R.string.up_step_current));
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, mKit.dp(36), 1);
            params.setMarginStart(i == 0 ? 0 : mKit.dp(4));
            steps.addView(pill, params);
        }
        card.addView(steps);
        addBlock(content, card);
        bindProgress();
    }

    private void bindProgress() {
        int progress = mStage == Stage.INSTALLING ? mUpdate.getInstallProgress()
                : mStage == Stage.VERIFYING ? 100 : mUpdate.getProgress();
        mWave.setProgress(progress / 100f);
        if (mNumber != null) {
            mNumber.setText(NumberFormat.getPercentInstance().format(progress / 100f));
        }
        if (mStage == Stage.VERIFYING) {
            mMetaStart.setText(size(mUpdate.getFileSize()));
            mMetaEnd.setText("");
            return;
        }
        if (mStage == Stage.DOWNLOADING) {
            long downloaded = mUpdate.getFile() == null ? 0 : mUpdate.getFile().length();
            mMetaStart.setText(mActivity.getString(R.string.up_size_progress, size(downloaded),
                    size(mUpdate.getFileSize())));
        } else {
            mMetaStart.setText(!mController.isInstallingABUpdate() ? R.string.up_install_preparing
                    : mUpdate.getFinalizing() ? R.string.up_install_finalizing
                            : R.string.up_install_copying);
        }
        if (mPaused) {
            mMetaEnd.setText(R.string.up_paused);
            return;
        }
        long eta = mStage == Stage.DOWNLOADING ? mUpdate.getEta() * 1000 : installEta(progress);
        String left = eta > 0 ? StringGenerator.formatETA(mActivity, eta) : "";
        if (mStage == Stage.DOWNLOADING && mUpdate.getSpeed() > 0) {
            String speed = mActivity.getString(R.string.up_speed, size(mUpdate.getSpeed()));
            mMetaEnd.setText(left.isEmpty() ? speed
                    : mActivity.getString(R.string.up_speed_left, speed, left));
        } else {
            mMetaEnd.setText(left);
        }
    }

    private long installEta(int progress) {
        long now = SystemClock.elapsedRealtime();
        if (!mUpdate.getDownloadId().equals(mRateId)
                || mUpdate.getFinalizing() != mRateFinalizing || progress < mRateProgress) {
            mRateId = mUpdate.getDownloadId();
            mRateFinalizing = mUpdate.getFinalizing();
            mRateProgress = progress;
            mRateTime = now;
        }
        int done = progress - mRateProgress;
        return done < 2 ? 0 : (now - mRateTime) * (100 - progress) / done;
    }

    private void addBuild(LinearLayout content) {
        LinearLayout tiles = mKit.column();
        tiles.addView(tileRow(
                mKit.tile(Tone.BLUE, R.drawable.ic_up_bolt,
                        mBuild.version.isEmpty() ? mBuild.rom : mBuild.version,
                        (mBuild.codename + " " + mBuild.android).trim()),
                mKit.tile(Tone.VIOLET, R.drawable.ic_up_calendar_month,
                        date(BuildInfoUtils.getBuildDateTimestamp()),
                        mActivity.getString(R.string.up_build_date))));
        LinearLayout second = tileRow(
                mKit.tile(Tone.LIME, R.drawable.ic_up_android, mBuild.androidShort(),
                        mActivity.getString(R.string.up_android_version)),
                mKit.tile(Tone.CORAL, R.drawable.ic_up_shield, securityPatch(),
                        mActivity.getString(R.string.up_security_patch)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = mKit.dp(8);
        tiles.addView(second, params);
        addBlock(content, tiles);

        List<String> details = new ArrayList<>();
        for (String detail : new String[] {mBuild.device, mBuild.flavor,
                mBuild.hasOtaInfo() ? mBuild.typeDisplay()
                        : mActivity.getString(R.string.up_unofficial)}) {
            if (!TextUtils.isEmpty(detail)) {
                details.add(detail);
            }
        }
        LinearLayout device = mKit.row(Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_smartphone,
                Build.MODEL, String.join(" · ", details), null, v -> Utils.addToClipboard(
                        mActivity, mActivity.getString(R.string.updater_label_build_id),
                        BuildInfoUtils.getBuildVersion(),
                        mActivity.getString(R.string.updater_build_id_copied)));
        device.setTooltipText(mActivity.getString(R.string.updater_copy_build_id));
        addGroup(content, R.string.up_this_build, device,
                navRow(Tone.SLATE, Shape.SUNNY, R.drawable.ic_up_article, R.string.up_changelog,
                        mActivity.getString(R.string.up_changelog_summary), Page.CHANGELOG));
    }

    private LinearLayout tileRow(View start, View end) {
        LinearLayout row = new LinearLayout(mActivity);
        row.setBaselineAligned(false);
        row.addView(start, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        params.setMarginStart(mKit.dp(8));
        row.addView(end, params);
        return row;
    }

    private void addSupport(LinearLayout content) {
        if (TextUtils.isEmpty(Utils.getBuildType())) {
            return;
        }
        LinearLayout group = mKit.column();
        if (!TextUtils.isEmpty(Utils.getMaintainer())) {
            mKit.addToGroup(group, mKit.row(Tone.VIOLET, Shape.COOKIE, R.drawable.ic_up_person,
                    Utils.getMaintainer(), mActivity.getString(R.string.up_maintainer), null,
                    null));
        }
        addLink(group, Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_forum, R.string.up_forum,
                Utils.getForum());
        addLink(group, Tone.TEAL, Shape.SCALLOP, R.drawable.ic_up_send, R.string.up_telegram,
                Utils.getTelegram());
        addLink(group, Tone.LIME, Shape.CLOVER, R.drawable.ic_up_build, R.string.up_recovery,
                Utils.getRecovery());
        addLink(group, Tone.CORAL, Shape.FLOWER, R.drawable.ic_up_favorite, R.string.up_donate,
                Utils.getPaypal());
        if (group.getChildCount() > 0) {
            addSection(content, R.string.up_support, group);
        }
    }

    private void addLink(LinearLayout group, Tone tone, Shape shape, int icon, int title,
            String url) {
        if (TextUtils.isEmpty(url)) {
            return;
        }
        mKit.addToGroup(group, mKit.row(tone, shape, icon, mActivity.getString(title),
                Uri.parse(url).getHost(), mKit.chevron(), v -> {
                    try {
                        mActivity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addCategory(Intent.CATEGORY_BROWSABLE));
                    } catch (ActivityNotFoundException e) {
                        toast(R.string.up_no_browser);
                    }
                }));
    }

    private LinearLayout createDock() {
        LinearLayout dock = new LinearLayout(mActivity);
        GradientDrawable fade = new GradientDrawable();
        fade.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
        fade.setColors(new int[] {mKit.background & 0xFFFFFF, mKit.background, mKit.background},
                new float[] {0, .34f, 1});
        dock.setBackground(fade);
        String id = mUpdate == null ? null : mUpdate.getDownloadId();
        switch (mStage) {
            case CHECKING:
                fillDock(dock, 0, null, R.string.up_stop, mActivity::stopCheck);
                break;
            case FOUND:
                fillDock(dock, R.string.up_not_now, () -> dismiss(id), R.string.action_download,
                        () -> download(id));
                break;
            case DOWNLOADED:
                fillDock(dock, R.string.up_not_now, () -> dismiss(id), R.string.action_install,
                        () -> showBuild(id));
                break;
            case DOWNLOADING:
                fillDock(dock, R.string.action_cancel, () -> confirmCancel(id),
                        mPaused ? R.string.action_resume : R.string.action_pause,
                        mPaused ? () -> resume(id) : () -> mController.pauseDownload(id));
                break;
            case VERIFYING:
                return null;
            case INSTALLING:
                if (mController.isInstallingABUpdate()) {
                    fillDock(dock, R.string.action_cancel, () -> confirmCancel(id),
                            mPaused ? R.string.action_resume : R.string.action_pause,
                            () -> sendToService(mPaused ? UpdaterService.ACTION_INSTALL_RESUME
                                    : UpdaterService.ACTION_INSTALL_SUSPEND));
                } else {
                    fillDock(dock, 0, null, R.string.action_cancel, () -> confirmCancel(id));
                }
                break;
            case READY:
                fillDock(dock, R.string.up_later, () -> dismiss(id), R.string.up_restart_now,
                        this::confirmRestart);
                break;
            case FAILED:
                fillDock(dock, R.string.up_discard, () -> delete(id), R.string.up_try_again,
                        () -> retry(id));
                break;
            default:
                fillDock(dock, R.string.up_install_file, this::pickFile, R.string.up_check,
                        () -> mActivity.checkForUpdates());
        }
        return dock;
    }

    private void fillDock(LinearLayout dock, int secondary, Runnable secondaryAction, int primary,
            Runnable primaryAction) {
        Tone tone = pageTone();
        if (secondary != 0) {
            dock.addView(new DockButton(mActivity, mKit, mActivity.getString(secondary),
                    mKit.high, mKit.on, 1, secondaryAction));
        }
        DockButton button = new DockButton(mActivity, mKit, mActivity.getString(primary),
                color(tone.accent), color(tone.onAccent), 1.7f, primaryAction);
        if (secondary != 0) {
            ((LinearLayout.LayoutParams) button.getLayoutParams()).setMarginStart(mKit.dp(8));
        }
        dock.addView(button);
    }

    private void dismiss(String id) {
        mDismissed.add(id);
        render(false);
    }

    private void addPreferences(LinearLayout content) {
        LinearLayout segments = new LinearLayout(mActivity);
        int[] names = {R.string.up_daily, R.string.up_weekly, R.string.up_monthly,
                R.string.up_never};
        int[] values = {Constants.AUTO_UPDATES_CHECK_INTERVAL_DAILY,
                Constants.AUTO_UPDATES_CHECK_INTERVAL_WEEKLY,
                Constants.AUTO_UPDATES_CHECK_INTERVAL_MONTHLY,
                Constants.AUTO_UPDATES_CHECK_INTERVAL_NEVER};
        for (int i = 0; i < names.length; i++) {
            TextView segment = mKit.text(mActivity.getString(names[i]), 14, 640, mKit.on);
            segment.setGravity(Gravity.CENTER);
            segment.setMaxLines(1);
            segment.setPadding(mKit.dp(6), 0, mKit.dp(6), 0);
            segment.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1,
                    TypedValue.COMPLEX_UNIT_SP);
            segment.setBackground(mKit.shape(mKit.surface, 26));
            Kit.role(segment, Button.class, null);
            int value = values[i];
            segment.setOnClickListener(v -> {
                setInterval(value);
                bindSegments(segments, values);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, mKit.dp(52), 1);
            params.setMarginStart(i == 0 ? 0 : mKit.dp(3));
            segments.addView(segment, params);
        }
        bindSegments(segments, values);
        addSection(content, R.string.up_check_for_updates, segments);

        addGroup(content, R.string.up_downloading,
                toggle(Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_signal_cellular_alt,
                        R.string.up_metered, R.string.up_metered_summary,
                        warnsOnMetered(), checked -> mPrefs.edit().putBoolean(
                                Constants.PREF_METERED_NETWORK_WARNING, checked).apply()));

        List<View> installing = new ArrayList<>();
        if (Utils.isABDevice()) {
            installing.add(toggle(Tone.AMBER, Shape.COOKIE, R.drawable.ic_up_speed,
                    R.string.up_perf, R.string.up_perf_summary,
                    mPrefs.getBoolean(Constants.PREF_AB_PERF_MODE, false), checked -> {
                        mPrefs.edit().putBoolean(Constants.PREF_AB_PERF_MODE, checked).apply();
                        if (mController != null) {
                            mController.setPerformanceMode(checked);
                        }
                    }));
        }
        if (!mActivity.getResources().getBoolean(R.bool.config_hideRecoveryUpdate)) {
            if (Utils.isRecoveryUpdateExecPresent()) {
                installing.add(toggle(Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_build,
                        R.string.up_update_recovery, R.string.up_update_recovery_summary,
                        SystemProperties.getBoolean(Constants.UPDATE_RECOVERY_PROPERTY, false),
                        checked -> SystemProperties.set(Constants.UPDATE_RECOVERY_PROPERTY,
                                String.valueOf(checked))));
            } else {
                installing.add(mKit.toggleRow(Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_build,
                        R.string.up_update_recovery, R.string.up_update_recovery_summary,
                        new ToggleView(mActivity, Tone.SLATE, true),
                        v -> toast(R.string.toast_forced_update_recovery)));
            }
        }
        installing.add(toggle(Tone.CORAL, Shape.CLOVER, R.drawable.ic_up_delete,
                R.string.up_auto_delete, R.string.up_auto_delete_summary,
                mPrefs.getBoolean(Constants.PREF_AUTO_DELETE_UPDATES, false),
                checked -> mPrefs.edit().putBoolean(
                        Constants.PREF_AUTO_DELETE_UPDATES, checked).apply()));
        addGroup(content, R.string.up_installing, installing.toArray(new View[0]));
    }

    private void bindSegments(LinearLayout segments, int[] values) {
        int selected = Utils.getUpdateCheckSetting(mActivity);
        for (int i = 0; i < values.length; i++) {
            TextView segment = (TextView) segments.getChildAt(i);
            boolean on = values[i] == selected;
            float start = mKit.dp(on || i == 0 ? 26 : 8);
            float end = mKit.dp(on || i == values.length - 1 ? 26 : 8);
            MorphDrawable background = (MorphDrawable) segment.getBackground();
            background.setColor(on ? color(Tone.SLATE.accent) : mKit.surface);
            background.setRadii(start, end, end, start);
            segment.setTextColor(on ? color(Tone.SLATE.onAccent) : mKit.on);
            segment.setSelected(on);
        }
    }

    private void setInterval(int value) {
        mPrefs.edit().putInt(Constants.PREF_AUTO_UPDATES_CHECK_INTERVAL, value).apply();
        if (Utils.isUpdateCheckEnabled(mActivity)) {
            UpdatesCheckReceiver.scheduleRepeatingUpdatesCheck(mActivity);
        } else {
            UpdatesCheckReceiver.cancelRepeatingUpdatesCheck(mActivity);
            UpdatesCheckReceiver.cancelUpdatesCheck(mActivity);
        }
    }

    private String intervalSummary() {
        switch (Utils.getUpdateCheckSetting(mActivity)) {
            case Constants.AUTO_UPDATES_CHECK_INTERVAL_DAILY:
                return mActivity.getString(R.string.up_checks_daily);
            case Constants.AUTO_UPDATES_CHECK_INTERVAL_WEEKLY:
                return mActivity.getString(R.string.up_checks_weekly);
            case Constants.AUTO_UPDATES_CHECK_INTERVAL_MONTHLY:
                return mActivity.getString(R.string.up_checks_monthly);
            default:
                return mActivity.getString(R.string.up_checks_never);
        }
    }

    private boolean warnsOnMetered() {
        return mPrefs.getBoolean(Constants.PREF_METERED_NETWORK_WARNING,
                mPrefs.getBoolean(Constants.PREF_MOBILE_DATA_WARNING, true));
    }

    private LinearLayout toggle(Tone tone, Shape shape, int icon, int title, int summary,
            boolean checked, Consumer<Boolean> onChanged) {
        ToggleView toggle = new ToggleView(mActivity,
                mPage == Page.PREFERENCES ? Tone.SLATE : pageTone(), checked);
        return mKit.toggleRow(tone, shape, icon, title, summary, toggle, v -> {
            toggle.setChecked(!toggle.isChecked());
            onChanged.accept(toggle.isChecked());
        });
    }

    private void addDownloads(LinearLayout content) {
        List<UpdateInfo> saved = savedBuilds();
        List<UpdateInfo> online = new ArrayList<>();
        if (mController != null) {
            for (UpdateInfo update : mController.getUpdates()) {
                if (update.getAvailableOnline() && !saved.contains(update)) {
                    online.add(update);
                }
            }
        }
        if (saved.isEmpty()) {
            LinearLayout card = mKit.card();
            TextView title = mKit.text(mActivity.getString(R.string.up_no_saved_builds), 16, 620,
                    mKit.on);
            card.addView(title);
            TextView summary = mKit.text(mActivity.getString(R.string.up_no_saved_summary), 13,
                    400, mKit.onVariant);
            mKit.lineHeight(summary, 18);
            card.addView(summary);
            addBlock(content, card);
        } else {
            addBuilds(content, R.string.up_saved, saved);
        }
        if (!online.isEmpty()) {
            addBuilds(content, R.string.up_available, online);
        }
        addGroup(content, R.string.up_add, mKit.row(Tone.GREEN, Shape.SCALLOP,
                R.drawable.ic_up_add, mActivity.getString(R.string.up_install_from_file),
                mActivity.getString(R.string.up_install_from_file_summary), mKit.chevron(),
                v -> pickFile()));
    }

    private void addBuilds(LinearLayout content, int label, List<UpdateInfo> updates) {
        updates.sort((a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));
        LinearLayout group = mKit.column();
        for (UpdateInfo update : updates) {
            String id = update.getDownloadId();
            String size = size(update.getFileSize());
            String summary = mActivity.getString(R.string.up_pair,
                    Update.LOCAL_ID.equals(id) ? mActivity.getString(R.string.up_from_storage)
                            : date(update.getTimestamp()),
                    isIncomplete(update) ? mActivity.getString(R.string.up_unfinished) : size);
            mKit.addToGroup(group, mKit.row(Tone.BLUE, Shape.SUNNY, R.drawable.ic_up_bolt,
                    title(update), summary, mKit.chevron(), v -> showBuild(id)));
        }
        addSection(content, label, group);
    }

    private List<UpdateInfo> savedBuilds() {
        List<UpdateInfo> saved = new ArrayList<>();
        if (mController != null) {
            for (UpdateInfo update : mController.getUpdates()) {
                if (isVerified(update) || isIncomplete(update)) {
                    saved.add(update);
                }
            }
        }
        return saved;
    }

    private void showBuild(String id) {
        UpdateInfo update = mController == null ? null : mController.getUpdate(id);
        if (update == null) {
            return;
        }
        boolean waiting = mController.isWaitingForReboot(id);
        boolean active = !waiting && (mController.isDownloading(id)
                || mController.isVerifyingUpdate(id) || mController.isInstallingUpdate(id));
        if (active) {
            open(Page.MAIN);
            return;
        }
        boolean verified = isVerified(update);
        boolean stored = verified || isIncomplete(update);
        boolean busy = mActions.isBusy();
        boolean installable = Utils.canInstall(update);

        LinearLayout extras = mKit.column();
        if (verified) {
            mKit.addToGroup(extras, mKit.row(Tone.TEAL, Shape.FLOWER, R.drawable.ic_up_folder_zip,
                    mActivity.getString(R.string.up_export),
                    mActivity.getString(R.string.up_export_summary), null, v -> {
                        closeSheet();
                        mActivity.exportUpdate(update);
                    }));
        }
        if (update.getAvailableOnline()) {
            mKit.addToGroup(extras, mKit.row(Tone.SLATE, Shape.SCALLOP,
                    R.drawable.ic_up_content_copy, mActivity.getString(R.string.up_copy_link),
                    mActivity.getString(R.string.up_copy_link_summary), null, v -> {
                        closeSheet();
                        Utils.addToClipboard(mActivity,
                                mActivity.getString(R.string.label_download_url),
                                update.getDownloadUrl(),
                                mActivity.getString(R.string.toast_download_url_copied));
                    }));
        }
        if (stored && !waiting) {
            mKit.addToGroup(extras, mKit.row(Tone.CORAL, Shape.CLOVER, R.drawable.ic_up_delete,
                    mActivity.getString(R.string.action_delete),
                    mActivity.getString(R.string.up_delete_summary), null,
                    v -> confirmDelete(id)));
        }

        int title;
        String body;
        int primary = 0;
        Runnable action = null;
        if (waiting) {
            title = R.string.up_restart_title;
            body = mActivity.getString(R.string.up_restart_body);
            primary = R.string.up_restart;
            action = this::restart;
        } else if (!installable && !isComplete(update)) {
            title = R.string.up_blocked_title;
            body = mActivity.getString(R.string.blocked_update_dialog_message_custom);
        } else if (busy) {
            title = R.string.up_busy_title;
            body = mActivity.getString(R.string.up_busy_body);
        } else if (!stored) {
            title = R.string.up_download_title;
            body = mActivity.getString(R.string.up_found_summary, title(update),
                    date(update.getTimestamp()), size(update.getFileSize()));
            primary = R.string.action_download;
            action = () -> download(id);
        } else if (!verified) {
            title = R.string.up_resume_title;
            body = mActivity.getString(R.string.up_resume_body);
            primary = R.string.action_resume;
            action = () -> resume(id);
        } else if (!installable) {
            title = R.string.up_blocked_title;
            body = mActivity.getString(R.string.snack_update_not_installable);
        } else {
            int message = R.string.up_unreadable;
            try {
                message = Utils.isABUpdate(update.getFile()) ? R.string.up_install_body
                        : R.string.up_install_body_recovery;
                primary = R.string.action_install;
                action = () -> install(id);
            } catch (IOException e) {
                Log.e(TAG, "Could not determine the type of the update", e);
            }
            title = primary == 0 ? R.string.up_blocked_title : R.string.up_install_title;
            body = mActivity.getString(message);
        }
        showSheet(title, body, extras.getChildCount() > 0 ? extras : null, R.string.up_close, null,
                primary, action, true);
    }

    private static boolean isComplete(UpdateInfo update) {
        return update.getFile() != null && update.getFile().length() == update.getFileSize();
    }

    private void download(String id) {
        if (mActions.isBusy()) {
            showSheet(R.string.up_busy_title, mActivity.getString(R.string.up_busy_body), null, 0,
                    null, android.R.string.ok, () -> { }, true);
            return;
        }
        if (!Utils.isNetworkMetered(mActivity) || !warnsOnMetered()) {
            startDownload(id);
            return;
        }
        ToggleView toggle = new ToggleView(mActivity, pageTone(), false);
        LinearLayout row = mKit.toggleRow(Tone.BLUE, Shape.SUNNY,
                R.drawable.ic_up_signal_cellular_alt, R.string.checkbox_metered_network_warning, 0,
                toggle, v -> toggle.setChecked(!toggle.isChecked()));
        LinearLayout extras = mKit.group(row);
        showSheet(R.string.up_metered_title,
                mActivity.getString(R.string.update_over_metered_network_message), extras,
                R.string.action_cancel, null, R.string.action_download, () -> {
                    if (toggle.isChecked()) {
                        mPrefs.edit().putBoolean(Constants.PREF_METERED_NETWORK_WARNING, false)
                                .apply();
                    }
                    startDownload(id);
                }, true);
    }

    private void startDownload(String id) {
        if (mController != null) {
            mPage = Page.MAIN;
            mController.startDownload(id);
            render(false);
        }
    }

    private void resume(String id) {
        UpdateInfo update = mController == null ? null : mController.getUpdate(id);
        if (update == null) {
            return;
        }
        if (!Utils.canInstall(update) && !isComplete(update)) {
            toast(R.string.snack_update_not_installable);
            return;
        }
        mPage = Page.MAIN;
        mController.resumeDownload(id);
        render(false);
    }

    private void retry(String id) {
        UpdateInfo update = mController == null ? null : mController.getUpdate(id);
        if (update == null) {
            return;
        }
        if (update.getStatus() == UpdateStatus.INSTALLATION_FAILED) {
            install(id);
        } else if (isIncomplete(update) && update.getFile() != null
                && update.getFile().exists()) {
            resume(id);
        } else {
            download(id);
        }
    }

    private void install(String id) {
        Resources resources = mActivity.getResources();
        if (!mActions.isBatteryLevelOk()) {
            showSheet(R.string.dialog_battery_low_title, resources.getString(
                    R.string.dialog_battery_low_message_pct,
                    resources.getInteger(R.integer.battery_ok_percentage_discharging),
                    resources.getInteger(R.integer.battery_ok_percentage_charging)), null, 0,
                    null, android.R.string.ok, () -> { }, true);
            return;
        }
        if (UpdatesListAdapter.isScratchMounted()) {
            showSheet(R.string.dialog_scratch_mounted_title,
                    resources.getString(R.string.dialog_scratch_mounted_message).trim(), null, 0,
                    null, android.R.string.ok, () -> { }, true);
            return;
        }
        Utils.triggerUpdate(mActivity, id);
        open(Page.MAIN);
        if (!mPrefs.getBoolean(Constants.HAS_SEEN_INFO_DIALOG, false)) {
            showSheet(R.string.info_dialog_title,
                    resources.getString(R.string.info_dialog_message), null, 0, null,
                    R.string.info_dialog_ok, () -> mPrefs.edit()
                            .putBoolean(Constants.HAS_SEEN_INFO_DIALOG, true).apply(), true);
        }
    }

    private void confirmCancel(String id) {
        boolean installing = mStage == Stage.INSTALLING;
        showSheet(R.string.up_cancel_title, mActivity.getString(installing
                        ? R.string.up_cancel_install_body : R.string.up_cancel_download_body), null,
                R.string.up_keep_going, null, R.string.up_cancel_update, () -> {
                    if (installing) {
                        sendToService(UpdaterService.ACTION_INSTALL_STOP);
                    } else {
                        delete(id);
                    }
                }, true);
    }

    private void confirmRestart() {
        showSheet(R.string.up_restart_title, mActivity.getString(R.string.up_restart_body), null,
                R.string.up_not_yet, null, R.string.up_restart, this::restart, true);
    }

    private void restart() {
        mActivity.getSystemService(PowerManager.class).reboot(null);
    }

    private void confirmDelete(String id) {
        showSheet(R.string.up_delete_title, mActivity.getString(R.string.up_delete_body), null,
                R.string.up_keep, null, R.string.action_delete, () -> delete(id), true);
    }

    private void delete(String id) {
        if (mController != null) {
            mController.pauseDownload(id);
            mController.deleteUpdate(id);
            refresh();
        }
    }

    private void sendToService(String action) {
        mActivity.startService(new Intent(mActivity, UpdaterService.class).setAction(action));
    }

    private void pickFile() {
        if (mController != null && mActions.isBusy()) {
            showSheet(R.string.up_busy_title, mActivity.getString(R.string.up_busy_body), null, 0,
                    null, android.R.string.ok, () -> { }, true);
            return;
        }
        mActivity.pickLocalUpdate();
    }

    void showImporting(Runnable stop) {
        WaveProgressView wave = new WaveProgressView(mActivity, color(pageTone().accent),
                color(pageTone().container), true);
        wave.setProgress(1);
        wave.setMinimumHeight(mKit.dp(20));
        LinearLayout holder = mKit.column();
        holder.addView(wave, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, mKit.dp(20)));
        showSheet(R.string.up_import_title, mActivity.getString(R.string.up_import_body), holder,
                0, null, R.string.up_stop, stop, false);
    }

    void onImported(Update update) {
        closeSheet();
        if (update == null) {
            showSheet(R.string.up_import_failed_title,
                    mActivity.getString(R.string.up_import_failed_body), null, 0, null,
                    android.R.string.ok, () -> { }, true);
            return;
        }
        open(Page.DOWNLOADS);
        toast(R.string.up_imported);
    }

    private void showSheet(int title, CharSequence body, View extras, int secondary,
            Runnable secondaryAction, int primary, Runnable primaryAction, boolean cancelable) {
        mSheetHost.removeAllViews();
        mSheetCancelable = cancelable;
        mSheetCancelled = secondaryAction;

        View scrim = new View(mActivity);
        scrim.setBackgroundColor(0x77000000);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scrim.setOnClickListener(v -> cancelSheet());
        scrim.setFocusable(false);
        mSheetHost.addView(scrim, matchParent());

        LinearLayout sheet = mKit.column();
        sheet.setClickable(true);
        sheet.setFocusable(false);
        sheet.setBackground(mKit.shape(mKit.background, 40)
                .setRadii(mKit.dp(40), mKit.dp(40), 0, 0));
        sheet.setPadding(sideLeft() + mKit.dp(4), mKit.dp(26), sideRight() + mKit.dp(4),
                Math.max(mKit.dp(22), mInsets.bottom + mKit.dp(8)));
        TextView titleView = new TextView(mActivity);
        titleView.setText(title);
        mKit.style(titleView, 28, 680, 112, 28, mKit.on);
        titleView.setAccessibilityHeading(true);
        sheet.addView(titleView);
        TextView bodyView = mKit.text(body, 15, 400, mKit.onVariant);
        mKit.lineHeight(bodyView, 22);
        bodyView.setPadding(0, mKit.dp(8), 0, mKit.dp(20));
        sheet.addView(bodyView);
        if (extras != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = mKit.dp(20);
            sheet.addView(extras, params);
        }
        LinearLayout buttons = new LinearLayout(mActivity);
        if (primary != 0) {
            fillDock(buttons, secondary, () -> cancelSheet(), primary, () -> {
                closeSheet();
                primaryAction.run();
            });
        } else {
            fillDock(buttons, 0, null, secondary, this::cancelSheet);
        }
        sheet.addView(buttons);

        ScrollView scroll = new ScrollView(mActivity);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(sheet);
        scroll.setAccessibilityPaneTitle(mActivity.getString(title));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        params.topMargin = mInsets.top + mKit.dp(24);
        mSheetHost.addView(scroll, params);

        mPageHost.setImportantForAccessibility(
                View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        mPageHost.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        scrim.setAlpha(0);
        scrim.animate().alpha(1).setDuration(200);
        scroll.setTranslationY(mKit.dp(320));
        scroll.animate().translationY(0).setDuration(350)
                .setInterpolator(new PathInterpolator(.2f, .9f, .3f, 1f));
        updateBackCallback();
    }

    private void cancelSheet() {
        if (!mSheetCancelable) {
            return;
        }
        Runnable cancelled = mSheetCancelled;
        closeSheet();
        if (cancelled != null) {
            cancelled.run();
        }
    }

    void closeSheet() {
        mSheetHost.removeAllViews();
        mSheetCancelled = null;
        mPageHost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        mPageHost.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        updateBackCallback();
    }

    private void updateBackCallback() {
        mBackCallback.setEnabled(mPage != Page.MAIN || mSheetHost.getChildCount() > 0);
    }

    void toast(int text) {
        hideToast();
        mToast = mKit.text(mActivity.getString(text), 14, 560, mKit.background);
        mKit.lineHeight(mToast, 19);
        mToast.setBackground(mKit.shape(mKit.on, 18).setRadius(mKit.dp(18)));
        mToast.setPadding(mKit.dp(20), mKit.dp(14), mKit.dp(20), mKit.dp(14));
        mToast.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.setMargins(sideLeft(), 0, sideRight(), mKit.dp(82)
                + Math.max(mKit.dp(22), mInsets.bottom + mKit.dp(8)));
        mRoot.addView(mToast, params);
        mToast.setAlpha(0);
        mToast.animate().alpha(1).setDuration(150);
        mRoot.postDelayed(mHideToast, TOAST_DURATION);
    }

    private void hideToast() {
        mRoot.removeCallbacks(mHideToast);
        if (mToast != null) {
            mRoot.removeView(mToast);
            mToast = null;
        }
    }

    private TextView changelogText(float size) {
        String text;
        switch (mChangelog.getState()) {
            case READY:
                text = mChangelog.getText();
                break;
            case LOADING:
                text = mActivity.getString(R.string.up_changelog_loading);
                break;
            case FAILED:
                text = mActivity.getString(R.string.up_changelog_failed);
                break;
            default:
                text = mActivity.getString(R.string.up_changelog_missing);
        }
        TextView view = mKit.text(text, size, 400, mKit.on);
        mKit.lineHeight(view, size * 1.6f);
        return view;
    }

    private String changelogBuild() {
        if (mUpdate != null && mStage != Stage.CHECKING && mStage != Stage.WAITING) {
            return mActivity.getString(R.string.up_pair, title(mUpdate),
                    date(mUpdate.getTimestamp()));
        }
        return mActivity.getString(R.string.up_pair, mBuild.version.isEmpty() ? mBuild.rom
                        : mActivity.getString(R.string.list_build_version, mBuild.version),
                date(BuildInfoUtils.getBuildDateTimestamp()));
    }

    private void addBlock(LinearLayout content, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(sideLeft(), mKit.dp(12), sideRight(), 0);
        content.addView(view, params);
    }

    private void addSection(LinearLayout content, int label, View body) {
        LinearLayout section = mKit.column();
        section.addView(mKit.label(label));
        section.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addBlock(content, section);
    }

    private void addGroup(LinearLayout content, int label, View... rows) {
        addSection(content, label, mKit.group(rows));
    }

    private LinearLayout navRow(Tone tone, Shape shape, int icon, int title, String summary,
            Page page) {
        return mKit.row(tone, shape, icon, mActivity.getString(title), summary, mKit.chevron(),
                v -> open(page));
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int side(int inset) {
        int width = mActivity.getResources().getConfiguration().screenWidthDp;
        return inset + mKit.dp(Math.max(16, (width - MAX_CONTENT_WIDTH) / 2f));
    }

    private int sideLeft() {
        return side(mInsets.left);
    }

    private int sideRight() {
        return side(mInsets.right);
    }

    private boolean isRtl() {
        return mActivity.getResources().getConfiguration().getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL;
    }

    private int color(int resource) {
        return mActivity.getColor(resource);
    }

    private String title(UpdateInfo update) {
        return Update.LOCAL_ID.equals(update.getDownloadId())
                ? mActivity.getString(R.string.up_imported_build)
                : mActivity.getString(R.string.list_build_version, update.getVersion());
    }

    private String size(long bytes) {
        return Formatter.formatShortFileSize(mActivity, bytes);
    }

    private String securityPatch() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        try {
            return date(format.parse(Build.VERSION.SECURITY_PATCH).getTime() / 1000);
        } catch (ParseException e) {
            return Build.VERSION.SECURITY_PATCH;
        }
    }

    private String date(long seconds) {
        TimeZone utc = TimeZone.getTimeZone("UTC");
        Calendar calendar = Calendar.getInstance(utc);
        int year = calendar.get(Calendar.YEAR);
        calendar.setTimeInMillis(seconds * 1000);
        Locale locale = mActivity.getResources().getConfiguration().getLocales().get(0);
        SimpleDateFormat format = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale,
                calendar.get(Calendar.YEAR) == year ? "dMMM" : "dMMMy"), locale);
        format.setTimeZone(utc);
        return format.format(new Date(seconds * 1000));
    }
}
