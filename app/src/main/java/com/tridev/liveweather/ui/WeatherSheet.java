package com.tridev.liveweather.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.content.res.AppCompatResources;

import androidx.annotation.StringRes;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import com.tridev.liveweather.R;

public final class WeatherSheet {
    private WeatherSheet() {}

    public static final class Choices extends MaterialAlertDialogBuilder {
        public Choices(Context context) {
            super(context);
            setBackground(AppCompatResources.getDrawable(context, R.drawable.bg_weather_sheet));
        }

        @Override
        public AlertDialog show() {
            AlertDialog dialog = create();
            Window window = dialog.getWindow();
            if (window != null) window.setGravity(Gravity.BOTTOM);
            dialog.show();
            if (window != null) window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            return dialog;
        }
    }

    @Nullable
    public static BottomSheetDialog show(Context context, @StringRes int title, View content) {
        if (content.getParent() != null) return null;

        BottomSheetDialog dialog = new BottomSheetDialog(context);
        NestedScrollView scroll = new NestedScrollView(context);
        scroll.setFillViewport(false);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.bg_weather_sheet);
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int inset = context.getResources().getDimensionPixelSize(R.dimen.space_16);
        int touch = context.getResources().getDimensionPixelSize(R.dimen.touch_target_min);
        header.setPaddingRelative(inset, 0, inset / 2, 0);
        TextView heading = new TextView(context);
        heading.setTextAppearance(R.style.TextAppearance_LiveWeather_Title);
        heading.setText(title);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = new TextView(context);
        close.setText("×");
        close.setTextSize(24);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription(context.getString(R.string.weather_close_panel));
        close.setFocusable(true);
        close.setOnClickListener(view -> dialog.dismiss());
        header.addView(close, new LinearLayout.LayoutParams(touch, touch));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        dialog.setContentView(panel);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        dialog.getBehavior().setSkipCollapsed(true);
        DefaultLifecycleObserver observer = new DefaultLifecycleObserver() {
            @Override public void onDestroy(LifecycleOwner owner) {
                dialog.dismiss();
            }
        };
        LifecycleOwner owner = context instanceof LifecycleOwner ? (LifecycleOwner) context : null;
        if (owner != null) owner.getLifecycle().addObserver(observer);
        dialog.setOnDismissListener(closed -> {
            scroll.removeView(content);
            if (owner != null) owner.getLifecycle().removeObserver(observer);
        });
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        return dialog;
    }
}
