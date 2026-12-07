package com.tridev.liveweather.widget;

import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.tridev.liveweather.R;
import com.tridev.liveweather.data.local.SavedCityStore;
import com.tridev.liveweather.domain.CityLocation;

import java.util.ArrayList;
import java.util.List;

/** Launcher-host configuration screen shared by Current and Forecast widgets. */
public final class WidgetConfigActivity extends AppCompatActivity {

    private int appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    private final List<CityLocation> savedCities = new ArrayList<>();
    private FrameLayout preview;
    private RadioButton activeSource;
    private RadioButton fixedSource;
    private Spinner citySpinner;
    private RadioButton glassAppearance;
    private RadioButton transparentAppearance;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setResult(RESULT_CANCELED);
        appWidgetId = getIntent().getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID,
                AppWidgetManager.INVALID_APPWIDGET_ID
        );
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish();
            return;
        }

        savedCities.addAll(new SavedCityStore(this).loadSavedCities());
        setTitle("Configure Live Weather widget");
        setContentView(buildContent());
        restoreExistingConfig();
        updatePreview();
    }

    private View buildContent() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(14), dp(16), dp(20));
        scroll.setFillViewport(true);
        scroll.setBackgroundResource(R.drawable.bg_weather_foundation);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
        ));

        TextView title = new TextView(this);
        title.setTextAppearance(R.style.TextAppearance_LiveWeather_Title);
        title.setText(R.string.widget_setup_title);
        root.addView(title);

        preview = new FrameLayout(this);
        preview.setBackgroundResource(R.drawable.bg_weather_foundation);
        preview.setDescendantFocusability(FrameLayout.FOCUS_BLOCK_DESCENDANTS);
        root.addView(preview, new LinearLayout.LayoutParams(-1, dp(144)));
        root.addView(text("Location source", 15, true), marginTop(8));
        TextView sourceHelp = text(
                "Follow the app's active weather, or lock this widget to one of your saved cities.",
                14,
                false
        );
        sourceHelp.setAlpha(0.75f);
        root.addView(sourceHelp, marginTop(6));

        RadioGroup sourceGroup = new RadioGroup(this);
        sourceGroup.setOrientation(RadioGroup.VERTICAL);
        activeSource = new RadioButton(this);
        activeSource.setMinHeight(dp(48));
        activeSource.setText("Follow active weather");
        activeSource.setId(View.generateViewId());
        fixedSource = new RadioButton(this);
        fixedSource.setMinHeight(dp(48));
        fixedSource.setText("Fixed saved city");
        fixedSource.setId(View.generateViewId());
        sourceGroup.addView(activeSource);
        sourceGroup.addView(fixedSource);
        root.addView(sourceGroup, marginTop(10));

        citySpinner = new androidx.appcompat.widget.AppCompatSpinner(this, Spinner.MODE_DROPDOWN);
        citySpinner.setPopupBackgroundResource(R.drawable.bg_weather_sheet);
        citySpinner.setMinimumHeight(dp(48));
        List<String> cityLabels = new ArrayList<>();
        for (CityLocation city : savedCities) cityLabels.add(city.getDisplayName());
        if (cityLabels.isEmpty()) cityLabels.add("No saved cities yet");
        citySpinner.setAdapter(new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                cityLabels
        ));
        citySpinner.setEnabled(false);
        root.addView(citySpinner, marginTop(8));

        if (savedCities.isEmpty()) {
            fixedSource.setEnabled(false);
            TextView empty = text(
                    "Save a city from More → City Manager before using a fixed-city widget.",
                    13,
                    false
            );
            empty.setAlpha(0.7f);
            root.addView(empty, marginTop(6));
        }

        sourceGroup.setOnCheckedChangeListener((group, checkedId) -> {
            citySpinner.setEnabled(checkedId == fixedSource.getId() && !savedCities.isEmpty());
            updatePreview();
        });
        citySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View item, int position, long id) {
                updatePreview();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        TextView appearanceTitle = text("Appearance", 15, true);
        root.addView(appearanceTitle, marginTop(10));

        RadioGroup appearanceGroup = new RadioGroup(this);
        appearanceGroup.setOrientation(RadioGroup.VERTICAL);
        glassAppearance = new RadioButton(this);
        glassAppearance.setText("Glass card");
        glassAppearance.setId(View.generateViewId());
        transparentAppearance = new RadioButton(this);
        transparentAppearance.setText("Transparent");
        transparentAppearance.setId(View.generateViewId());
        appearanceGroup.addView(glassAppearance);
        appearanceGroup.addView(transparentAppearance);
        root.addView(appearanceGroup, marginTop(4));
        appearanceGroup.setOnCheckedChangeListener((group, checkedId) -> updatePreview());

        Button add = new Button(this);
        add.setText("Add / Update widget");
        add.setAllCaps(false);
        add.setOnClickListener(v -> saveAndFinish());
        add.setBackgroundResource(R.drawable.bg_weather_button_primary);
        add.setTextColor(getColor(R.color.weather_on_champagne));
        root.addView(add, marginTop(10));

        Button cancel = new Button(this);
        cancel.setText("Cancel");
        cancel.setAllCaps(false);
        cancel.setOnClickListener(v -> finish());
        root.addView(cancel, marginTop(8));

        return scroll;
    }

    private void updatePreview() {
        if (transparentAppearance == null) return;

        int position = citySpinner.getSelectedItemPosition();
        CityLocation city = fixedSource.isChecked() && position >= 0 && position < savedCities.size()
                ? savedCities.get(position) : null;
        WidgetPreferences.Appearance appearance = transparentAppearance.isChecked()
                ? WidgetPreferences.Appearance.TRANSPARENT : WidgetPreferences.Appearance.GLASS;
        WidgetPreferences.Config config = new WidgetPreferences.Config(
                city == null ? WidgetPreferences.SourceMode.ACTIVE : WidgetPreferences.SourceMode.FIXED_CITY,
                appearance,
                city == null ? null : city.getDisplayName(),
                city == null ? Double.NaN : city.getLatitude(),
                city == null ? Double.NaN : city.getLongitude());
        preview.removeAllViews();
        View sample = WeatherWidgetUpdater.preview(this, appWidgetId, config).apply(this, preview);
        sample.setOnClickListener(null);
        for (int id : new int[]{R.id.widgetCompactRefresh, R.id.widgetWideRefresh,
                R.id.widgetCompactBrand, R.id.widgetWideBrand}) {
            View action = sample.findViewById(id);
            if (action != null) action.setOnClickListener(null);
        }
        preview.addView(sample, new FrameLayout.LayoutParams(-1, -1));
    }

    private void restoreExistingConfig() {
        WidgetPreferences.Config config = new WidgetPreferences(this).load(appWidgetId);
        if (config.getSourceMode() == WidgetPreferences.SourceMode.FIXED_CITY
                && !savedCities.isEmpty()) {
            fixedSource.setChecked(true);
            citySpinner.setEnabled(true);
            int index = findMatchingCity(config);
            if (index >= 0) citySpinner.setSelection(index);
        } else {
            activeSource.setChecked(true);
        }

        if (config.getAppearance() == WidgetPreferences.Appearance.TRANSPARENT) {
            transparentAppearance.setChecked(true);
        } else {
            glassAppearance.setChecked(true);
        }
    }

    private int findMatchingCity(WidgetPreferences.Config config) {
        for (int i = 0; i < savedCities.size(); i++) {
            CityLocation city = savedCities.get(i);
            if (Math.abs(city.getLatitude() - config.getLatitude()) <= 0.0001d
                    && Math.abs(city.getLongitude() - config.getLongitude()) <= 0.0001d) {
                return i;
            }
        }
        return -1;
    }

    private void saveAndFinish() {
        WidgetPreferences preferences = new WidgetPreferences(this);
        WidgetPreferences.Appearance appearance = transparentAppearance.isChecked()
                ? WidgetPreferences.Appearance.TRANSPARENT
                : WidgetPreferences.Appearance.GLASS;

        if (fixedSource.isChecked()) {
            if (savedCities.isEmpty()) {
                Toast.makeText(this, "No saved city is available.", Toast.LENGTH_LONG).show();
                return;
            }
            int position = Math.max(0, Math.min(citySpinner.getSelectedItemPosition(), savedCities.size() - 1));
            preferences.saveFixedCity(appWidgetId, savedCities.get(position), appearance);
        } else {
            preferences.saveActive(appWidgetId, appearance);
        }

        WeatherWidgetUpdater.updateOne(this, appWidgetId);
        WidgetRefreshWorker.enqueue(this, appWidgetId);
        WidgetRefreshScheduler.schedule(this);

        Intent result = new Intent();
        result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        setResult(RESULT_OK, result);
        finish();
    }

    private TextView text(String value, int sp, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        if (bold) view.setTypeface(view.getTypeface(), android.graphics.Typeface.BOLD);
        return view;
    }

    private LinearLayout.LayoutParams marginTop(int dp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = dp(dp);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
