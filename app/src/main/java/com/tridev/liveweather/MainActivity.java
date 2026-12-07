package com.tridev.liveweather;

import android.Manifest;
import android.app.WallpaperManager;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.TextView;
import android.widget.RadioGroup;
import android.widget.ImageView;
import android.util.Size;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.tridev.liveweather.ui.WeatherSheet;
import com.tridev.liveweather.core.location.DeviceLocationManager;
import com.tridev.liveweather.core.location.LocationContinuityPolicy;
import com.tridev.liveweather.core.location.PlaceNameResolver;
import com.tridev.liveweather.core.LiveDataFreshnessPolicy;
import com.tridev.liveweather.data.local.AlertPreferences;
import com.tridev.liveweather.data.local.LocationSnapshotStore;
import com.tridev.liveweather.data.local.WallpaperPreferences;
import com.tridev.liveweather.data.local.WallpaperMediaPreferences;
import com.tridev.liveweather.data.local.WallpaperMediaPreferences.Source;
import com.tridev.liveweather.domain.CityLocation;
import com.tridev.liveweather.domain.WeatherUiState;
import com.tridev.liveweather.notification.AlertNotificationManager;
import com.tridev.liveweather.ui.air.AirQualityViewModel;
import com.tridev.liveweather.ui.alert.AlertViewModel;
import com.tridev.liveweather.ui.alert.Phase8Renderer;
import com.tridev.liveweather.ui.city.CityScreenRenderer;
import com.tridev.liveweather.ui.city.CityViewModel;
import com.tridev.liveweather.ui.phase7.Phase7Renderer;
import com.tridev.liveweather.ui.sky.LiveSkyView;
import com.tridev.liveweather.ui.weather.Phase6Renderer;
import com.tridev.liveweather.ui.weather.WeatherFormatter;
import com.tridev.liveweather.ui.weather.WeatherScreenRenderer;
import com.tridev.liveweather.ui.weather.WeatherViewModel;
import com.tridev.liveweather.wallpaper.LiveWeatherWallpaperService;
import com.tridev.liveweather.widget.CompactWeatherWidgetProvider;
import com.tridev.liveweather.widget.WeatherWidgetUpdater;
import com.tridev.liveweather.widget.WideWeatherWidgetProvider;
import com.tridev.liveweather.worker.WallpaperWeatherScheduler;
import com.tridev.liveweather.worker.WeatherAlertScheduler;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_SELECTED_DESTINATION = "selected_destination";
    private static final String PREF_LOCATION_PERMISSION_REQUESTED = "location_permission_requested";

    private final ExecutorService wallpaperThumbnails = Executors.newSingleThreadExecutor();
    private Uri thumbnailUri;
    private android.app.Dialog citySearchDialog;
    private View pageContainer;
    private View pageHome;
    private View pageForecast;
    private View pageRadar;
    private View pageWallpaper;
    private View pageMore;
    private BottomNavigationView bottomNavigation;
    private TextView homeLocationValue;
    private TextView homeSyncStatus;
    private TextView forecastStatus;
    private LiveSkyView appLiveNatureBackground;
    private LiveSkyView forecastLiveSkyView;
    private LiveSkyView wallpaperLiveSkyView;

    private DeviceLocationManager deviceLocationManager;
    private PlaceNameResolver placeNameResolver;
    private ActivityResultLauncher<String[]> locationPermissionLauncher;
    private ActivityResultLauncher<String> notificationPermissionLauncher;
    private ActivityResultLauncher<String[]> wallpaperPhotoPicker;
    private ActivityResultLauncher<String[]> wallpaperVideoPicker;
    private WeatherViewModel weatherViewModel;
    private AirQualityViewModel airQualityViewModel;
    private AlertViewModel alertViewModel;
    private WeatherScreenRenderer weatherScreenRenderer;
    private Phase6Renderer phase6Renderer;
    private Phase7Renderer phase7Renderer;
    private Phase8Renderer phase8Renderer;
    private CityViewModel cityViewModel;
    private CityScreenRenderer cityScreenRenderer;
    private WallpaperPreferences wallpaperPreferences;
    private WallpaperMediaPreferences wallpaperMediaPreferences;
    private AlertPreferences alertPreferences;
    private AlertNotificationManager alertNotificationManager;
    private LocationSnapshotStore locationSnapshotStore;

    private double latestLatitude = Double.NaN;
    private double latestLongitude = Double.NaN;
    private long latestLocationCapturedAt;
    private long lastForegroundLocationCheckAt;
    private final Handler liveRefreshHandler = new Handler(Looper.getMainLooper());
    private final Runnable liveRefreshTicker = new Runnable() {
        @Override
        public void run() {
            refreshForegroundWeatherIfDue();
            liveRefreshHandler.postDelayed(
                    this,
                    LiveDataFreshnessPolicy.FOREGROUND_CHECK_MILLIS
            );
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        registerLocationPermissionLauncher();
        registerNotificationPermissionLauncher();
        wallpaperPhotoPicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                uri -> acceptWallpaperMedia(Source.PHOTO, uri));
        wallpaperVideoPicker = registerForActivityResult(new ActivityResultContracts.OpenDocument(),
                uri -> acceptWallpaperMedia(Source.VIDEO, uri));
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        deviceLocationManager = new DeviceLocationManager(this);
        placeNameResolver = new PlaceNameResolver(this);
        wallpaperPreferences = new WallpaperPreferences(this);
        wallpaperMediaPreferences = new WallpaperMediaPreferences(this);
        alertPreferences = new AlertPreferences(this);
        alertNotificationManager = new AlertNotificationManager(this);
        locationSnapshotStore = new LocationSnapshotStore(this);

        bindViews();
        weatherScreenRenderer = new WeatherScreenRenderer(this);
        phase6Renderer = new Phase6Renderer(this);
        phase7Renderer = new Phase7Renderer(this);
        phase8Renderer = new Phase8Renderer(this);
        cityScreenRenderer = new CityScreenRenderer(this);

        applySystemInsets();
        setupBottomNavigation(savedInstanceState);
        setupCompactPanels(savedInstanceState);
        setupQuickActions();
        setupWidgetEngine();
        setupWallpaperEngine();
        setupAirQualityEngine();
        setupAlertEngine();
        setupWeatherEngine();
        setupCityEngine();
        setupLocationEngine();

        WallpaperWeatherScheduler.schedule(this);
        WeatherAlertScheduler.schedule(this);
        handleLaunchIntent(getIntent());
    }

    @Override
    protected void onStart() {
        super.onStart();
        liveRefreshHandler.removeCallbacks(liveRefreshTicker);
        liveRefreshHandler.post(liveRefreshTicker);
        recheckForegroundLocationIfDue();
    }

    @Override
    protected void onStop() {
        liveRefreshHandler.removeCallbacks(liveRefreshTicker);
        super.onStop();
    }

    private void refreshForegroundWeatherIfDue() {
        if (weatherViewModel == null || cityViewModel == null) return;
        CityLocation selectedCity = cityViewModel.getSelectedCity();
        if (selectedCity != null) {
            weatherViewModel.refreshWeatherIfDue(
                    selectedCity.getLatitude(),
                    selectedCity.getLongitude(),
                    System.currentTimeMillis()
            );
            return;
        }
        if (!Double.isNaN(latestLatitude) && !Double.isNaN(latestLongitude)) {
            weatherViewModel.refreshWeatherIfDue(
                    latestLatitude,
                    latestLongitude,
                    System.currentTimeMillis()
            );
        }
    }

    private void recheckForegroundLocationIfDue() {
        if (cityViewModel == null || cityViewModel.getSelectedCity() != null
                || deviceLocationManager == null || !deviceLocationManager.hasLocationPermission()) return;
        long now = System.currentTimeMillis();
        if (!LocationContinuityPolicy.shouldRecheck(lastForegroundLocationCheckAt, now)) return;
        lastForegroundLocationCheckAt = now;
        requestCurrentLocation(false, true);
    }

    private void registerLocationPermissionLauncher() {
        locationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                this::handleLocationPermissionResult
        );
    }

    private void registerNotificationPermissionLauncher() {
        notificationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    alertPreferences.setNotificationsEnabled(granted);
                    updateAlertNotificationUi();
                }
        );
    }

    private void handleLocationPermissionResult(Map<String, Boolean> result) {
        boolean fineGranted = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION));
        boolean coarseGranted = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_COARSE_LOCATION));
        if (fineGranted || coarseGranted) requestCurrentLocation(false);
        else showLocationPermissionNeeded();
    }

    private void bindViews() {
        pageContainer = findViewById(R.id.pageContainer);
        pageHome = findViewById(R.id.pageHome);
        pageForecast = findViewById(R.id.pageForecast);
        pageRadar = findViewById(R.id.pageRadar);
        pageWallpaper = findViewById(R.id.pageWallpaper);
        pageMore = findViewById(R.id.pageMore);
        bottomNavigation = findViewById(R.id.bottomNavigation);
        bottomNavigation.setItemActiveIndicatorEnabled(true);
        bottomNavigation.setItemActiveIndicatorColor(android.content.res.ColorStateList.valueOf(
                getColor(R.color.weather_active_indicator)));
        homeLocationValue = findViewById(R.id.homeLocationValue);
        homeSyncStatus = findViewById(R.id.homeSyncStatus);
        forecastStatus = findViewById(R.id.forecastStatus);
        appLiveNatureBackground = findViewById(R.id.appLiveNatureBackground);
        forecastLiveSkyView = findViewById(R.id.forecastLiveSkyView);
        wallpaperLiveSkyView = findViewById(R.id.wallpaperLiveSkyView);
    }

    private void applySystemInsets() {
        View root = findViewById(R.id.main);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            pageContainer.setPadding(systemBars.left, systemBars.top, systemBars.right, 0);
            bottomNavigation.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    private void setupBottomNavigation(Bundle savedInstanceState) {
        bottomNavigation.setOnItemSelectedListener(item -> {
            renderDestination(item.getItemId());
            return true;
        });
        int destinationId = R.id.nav_home;
        if (savedInstanceState != null) {
            destinationId = savedInstanceState.getInt(STATE_SELECTED_DESTINATION, R.id.nav_home);
        }
        bottomNavigation.setSelectedItemId(destinationId);
        renderDestination(destinationId);
    }

    private void setupCompactPanels(Bundle savedInstanceState) {
        RadioGroup tabs = findViewById(R.id.forecastTabs);
        tabs.setOnCheckedChangeListener((group, selected) -> {
            pageForecast.scrollTo(0, 0);
            findViewById(R.id.forecastHourlyPage).setVisibility(
                    selected == R.id.forecastTabHourly ? View.VISIBLE : View.GONE);
            findViewById(R.id.forecastDailyPage).setVisibility(
                    selected == R.id.forecastTabDaily ? View.VISIBLE : View.GONE);
            findViewById(R.id.forecastSkyPage).setVisibility(
                    selected == R.id.forecastTabSky ? View.VISIBLE : View.GONE);
        });
        tabs.check(savedInstanceState == null ? R.id.forecastTabDaily
                : savedInstanceState.getInt("forecast_tab", R.id.forecastTabDaily));
        // Bind and retain the live views in their original hierarchy until the first open.
        bindSheet(R.id.homeDetailsAction, R.id.homeAdditionalDetails, R.string.dashboard_details_title);
        bindSheet(R.id.cityOpenSearch, R.id.citySearchPanel, R.string.city_open_search);
    }

    private void bindSheet(int actionId, int contentId, int title) {
        View content = findViewById(contentId);
        ViewGroup originalParent = (ViewGroup) content.getParent();
        findViewById(actionId).setOnClickListener(view -> {
            if (content.getParent() == originalParent) {
                originalParent.removeView(content);
                content.setVisibility(View.VISIBLE);
            }
            android.app.Dialog dialog = WeatherSheet.show(this, title, content);
            if (contentId == R.id.citySearchPanel && dialog != null) citySearchDialog = dialog;
        });
    }

    private void setupQuickActions() {
        findViewById(R.id.homeForecastAction).setOnClickListener(view -> openForecastTab(R.id.forecastTabDaily));
        findViewById(R.id.homeHourlyAction).setOnClickListener(view -> openForecastTab(R.id.forecastTabHourly));
        bindNavigationAction(R.id.homeRadarAction, R.id.nav_radar);
        bindNavigationAction(R.id.homeWallpaperAction, R.id.nav_wallpaper);

        View airAction = findViewById(R.id.homeAirAction);
        if (airAction != null) {
            airAction.setOnClickListener(view -> {
                performLightHaptic(view);
                bottomNavigation.setSelectedItemId(R.id.nav_more);
                phase7Renderer.scrollToAirQuality();
            });
        }

        View refreshAction = findViewById(R.id.homeRefreshAction);
        if (refreshAction != null) {
            refreshAction.setOnClickListener(view -> {
                performLightHaptic(view);
                refreshWeatherManually();
                refreshAirQualityManually();
                refreshAlertsManually();
            });
        }
    }

    private void openForecastTab(int tab) {
        RadioGroup tabs = findViewById(R.id.forecastTabs);
        tabs.check(tab);
        bottomNavigation.setSelectedItemId(R.id.nav_forecast);
        if (pageForecast instanceof androidx.core.widget.NestedScrollView) pageForecast.scrollTo(0, 0);
    }

    private void setupWidgetEngine() {
        View widgetsAction = findViewById(R.id.moreWidgetsAction);
        if (widgetsAction == null) return;
        widgetsAction.setOnClickListener(view -> {
            performLightHaptic(view);
            String[] options = {
                    getString(R.string.widget_compact_name),
                    getString(R.string.widget_wide_name)
            };
            new WeatherSheet.Choices(this)
                    .setTitle(R.string.widget_choose_title)
                    .setItems(options, (dialog, which) -> {
                        if (which == 0) requestPinWeatherWidget(CompactWeatherWidgetProvider.class);
                        else requestPinWeatherWidget(WideWeatherWidgetProvider.class);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
    }

    private void requestPinWeatherWidget(Class<?> providerClass) {
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && manager.isRequestPinAppWidgetSupported()) {
            boolean requested = manager.requestPinAppWidget(
                    new ComponentName(this, providerClass),
                    null,
                    null
            );
            if (!requested) {
                Toast.makeText(this, R.string.widget_pin_request_failed, Toast.LENGTH_LONG).show();
            }
            return;
        }
        Toast.makeText(this, R.string.widget_pin_not_supported, Toast.LENGTH_LONG).show();
    }

    private void setupWallpaperEngine() {
        SwitchCompat rain = findViewById(R.id.switchRainParticles);
        SwitchCompat clouds = findViewById(R.id.switchCloudMovement);
        SwitchCompat lightning = findViewById(R.id.switchLightning);
        SwitchCompat snow = findViewById(R.id.switchSnow);
        SwitchCompat fog = findViewById(R.id.switchFog);
        SwitchCompat stars = findViewById(R.id.switchStars);
        SwitchCompat batteryAdaptive = findViewById(R.id.switchBatteryAdaptive);
        LiveSkyView preview = wallpaperLiveSkyView;

        WallpaperPreferences.Options saved = wallpaperPreferences.load();
        rain.setChecked(saved.isRain());
        clouds.setChecked(saved.isClouds());
        lightning.setChecked(saved.isLightning());
        snow.setChecked(saved.isSnow());
        fog.setChecked(saved.isFog());
        stars.setChecked(saved.isStars());
        batteryAdaptive.setChecked(saved.isBatteryAdaptive());
        preview.setRenderOptions(saved);
        appLiveNatureBackground.setRenderOptions(saved);

        android.widget.CompoundButton.OnCheckedChangeListener listener = (button, checked) -> {
            WallpaperPreferences.Options updated = new WallpaperPreferences.Options(
                    rain.isChecked(), clouds.isChecked(), lightning.isChecked(),
                    snow.isChecked(), fog.isChecked(), stars.isChecked(), batteryAdaptive.isChecked()
            );
            wallpaperPreferences.save(updated);
            preview.setRenderOptions(updated);
            appLiveNatureBackground.setRenderOptions(updated);
        };

        rain.setOnCheckedChangeListener(listener);
        clouds.setOnCheckedChangeListener(listener);
        lightning.setOnCheckedChangeListener(listener);
        snow.setOnCheckedChangeListener(listener);
        fog.setOnCheckedChangeListener(listener);
        stars.setOnCheckedChangeListener(listener);
        batteryAdaptive.setOnCheckedChangeListener(listener);

        setupWallpaperSources();

        View applyButton = findViewById(R.id.applyWallpaperButton);
        applyButton.setOnClickListener(view -> {
            performLightHaptic(view);
            openLiveWallpaperPreview();
        });
    }

    private void setupWallpaperSources() {
        findViewById(R.id.wallpaperPersonalPreviewAction).setOnClickListener(
                view -> openLiveWallpaperPreview()
        );
        findViewById(R.id.wallpaperSourceWeather).setOnClickListener(view -> {
            wallpaperMediaPreferences.select(Source.WEATHER);
            refreshWallpaperSourceUi();
        });
        findViewById(R.id.wallpaperSourcePhoto).setOnClickListener(view -> showWallpaperSlot(Source.PHOTO));
        findViewById(R.id.wallpaperSourceVideo).setOnClickListener(view -> showWallpaperSlot(Source.VIDEO));
        SwitchCompat effects = findViewById(R.id.wallpaperMediaEffects);
        effects.setChecked(wallpaperMediaPreferences.load().effects);
        effects.setOnCheckedChangeListener((view, checked) ->
                wallpaperMediaPreferences.setEffects(checked));
        refreshWallpaperSourceUi();
    }

    private void showWallpaperSlot(Source source) {
        if (wallpaperMediaPreferences.mediaUri(source) == null) {
            pickWallpaperMedia(source);
            return;
        }

        new WeatherSheet.Choices(this)
                .setTitle(source == Source.PHOTO ? R.string.wallpaper_source_photo : R.string.wallpaper_source_video)
                .setItems(new CharSequence[]{getText(R.string.wallpaper_use_saved), getText(R.string.wallpaper_choose_another)},
                        (dialog, index) -> {
                            if (index == 0) {
                                wallpaperMediaPreferences.select(source);
                                refreshWallpaperSourceUi();
                            } else {
                                pickWallpaperMedia(source);
                            }
                        })
                .show();
    }

    private void pickWallpaperMedia(Source source) {
        try {
            if (source == Source.PHOTO) wallpaperPhotoPicker.launch(new String[]{"image/*"});
            else wallpaperVideoPicker.launch(new String[]{"video/*"});
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, R.string.wallpaper_picker_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void acceptWallpaperMedia(Source source, Uri uri) {
        if (uri == null) return;
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException | IllegalArgumentException error) {
            Toast.makeText(this, R.string.wallpaper_media_unavailable, Toast.LENGTH_LONG).show();
            return;
        }

        Uri previous = wallpaperMediaPreferences.mediaUri(source);
        wallpaperMediaPreferences.saveMedia(source, uri);
        Source other = source == Source.PHOTO ? Source.VIDEO : Source.PHOTO;
        if (previous != null && !previous.equals(uri)
                && !previous.equals(wallpaperMediaPreferences.mediaUri(other))) {
            try {
                getContentResolver().releasePersistableUriPermission(previous, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // The provider may have already revoked the old document.
            }
        }
        refreshWallpaperSourceUi();
    }

    private void refreshWallpaperSourceUi() {
        WallpaperMediaPreferences.Selection selection = wallpaperMediaPreferences.load();
        Source source = selection.source;
        updateWallpaperThumbnail(selection.uri);
        boolean weather = source == Source.WEATHER;
        TextView status = findViewById(R.id.wallpaperSourceStatus);
        status.setText(weather ? R.string.wallpaper_source_weather_status
                : source == Source.PHOTO ? R.string.wallpaper_source_photo_status
                : R.string.wallpaper_source_video_status);
        findViewById(R.id.wallpaperWeatherPreview).setVisibility(weather ? View.VISIBLE : View.GONE);
        findViewById(R.id.wallpaperPersonalPreview).setVisibility(weather ? View.GONE : View.VISIBLE);
        findViewById(R.id.wallpaperCelestialSummary).setVisibility(weather ? View.VISIBLE : View.GONE);
        findViewById(R.id.wallpaperMediaEffects).setVisibility(weather ? View.GONE : View.VISIBLE);
        findViewById(R.id.wallpaperSceneryOptions).setVisibility(weather ? View.VISIBLE : View.GONE);
        TextView apply = findViewById(R.id.applyWallpaperButton);
        apply.setText(weather ? R.string.wallpaper_apply : R.string.wallpaper_preview_and_apply);
        highlightWallpaperSource(R.id.wallpaperSourceWeather, weather);
        highlightWallpaperSource(R.id.wallpaperSourcePhoto, source == Source.PHOTO);
        highlightWallpaperSource(R.id.wallpaperSourceVideo, source == Source.VIDEO);
    }

    private void updateWallpaperThumbnail(Uri uri) {
        if (Objects.equals(thumbnailUri, uri)) return;

        thumbnailUri = uri;
        ImageView preview = findViewById(R.id.wallpaperPersonalThumbnail);
        preview.setImageDrawable(null);
        if (uri == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;

        wallpaperThumbnails.execute(() -> {
            try {
                android.graphics.Bitmap thumbnail = getContentResolver().loadThumbnail(
                        uri, new Size(720, 440), null);
                runOnUiThread(() -> {
                    if (!isDestroyed() && uri.equals(thumbnailUri)) preview.setImageBitmap(thumbnail);
                });
            } catch (java.io.IOException | RuntimeException unavailable) {
                // The full wallpaper preview still handles sources without provider thumbnails.
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (citySearchDialog != null) citySearchDialog.dismiss();
        wallpaperThumbnails.shutdownNow();
        super.onDestroy();
    }

    private void highlightWallpaperSource(int id, boolean selected) {
        TextView button = findViewById(id);
        button.setSelected(selected);
        button.setTextColor(getColor(selected ? R.color.weather_on_champagne : R.color.weather_text_primary));
        button.setBackgroundResource(selected ? R.drawable.bg_weather_button_primary : R.drawable.bg_weather_chip);
    }

    private void setupAirQualityEngine() {
        airQualityViewModel = new ViewModelProvider(this).get(AirQualityViewModel.class);
        phase7Renderer.setRefreshAirQualityAction(this::refreshAirQualityManually);
        airQualityViewModel.getState().observe(this, state -> {
            if (state == null) return;
            phase7Renderer.renderAirQuality(state);
            if (state.hasData() && state.getData() != null) {
                appLiveNatureBackground.setAirQualityData(state.getData());
                forecastLiveSkyView.setAirQualityData(state.getData());
                wallpaperLiveSkyView.setAirQualityData(state.getData());
            } else {
                appLiveNatureBackground.clearAirQualityData();
                forecastLiveSkyView.clearAirQualityData();
                wallpaperLiveSkyView.clearAirQualityData();
            }
        });
    }

    private void setupAlertEngine() {
        alertViewModel = new ViewModelProvider(this).get(AlertViewModel.class);
        phase8Renderer.setCallbacks(
                this::openAlertsCenter,
                this::refreshAlertsManually,
                this::toggleAlertNotifications
        );
        alertViewModel.getState().observe(this, state -> {
            if (state != null) phase8Renderer.render(state);
        });
        updateAlertNotificationUi();
    }

    private void toggleAlertNotifications() {
        if (alertPreferences.isNotificationsEnabled()
                && alertNotificationManager.canPostNotifications()) {
            alertPreferences.setNotificationsEnabled(false);
            updateAlertNotificationUi();
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            return;
        }

        alertPreferences.setNotificationsEnabled(true);
        updateAlertNotificationUi();
    }

    private void updateAlertNotificationUi() {
        if (phase8Renderer == null || alertPreferences == null || alertNotificationManager == null) return;
        phase8Renderer.setNotificationsEnabled(
                alertPreferences.isNotificationsEnabled(),
                alertNotificationManager.canPostNotifications()
        );
    }

    private void openAlertsCenter() {
        bottomNavigation.setSelectedItemId(R.id.nav_more);
        phase8Renderer.scrollToAlerts();
    }

    private void openLiveWallpaperPreview() {
        ComponentName component = new ComponentName(this, LiveWeatherWallpaperService.class);
        Intent previewIntent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        previewIntent.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component);
        try {
            startActivity(previewIntent);
        } catch (ActivityNotFoundException exception) {
            Intent chooserIntent = new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER);
            try {
                startActivity(chooserIntent);
            } catch (ActivityNotFoundException ignored) {
            }
        }
    }

    private void bindNavigationAction(int viewId, int destinationId) {
        View action = findViewById(viewId);
        if (action == null) return;
        action.setOnClickListener(view -> {
            performLightHaptic(view);
            bottomNavigation.setSelectedItemId(destinationId);
        });
    }

    private void performLightHaptic(View view) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private void setupWeatherEngine() {
        weatherViewModel = new ViewModelProvider(this).get(WeatherViewModel.class);
        weatherViewModel.getWeatherState().observe(this, state -> {
            if (state == null) return;

            weatherScreenRenderer.render(state);
            phase6Renderer.render(state);
            phase7Renderer.renderCelestial(state);
            alertViewModel.refresh(state, false);

            if (state.hasWeather() && state.getWeather() != null
                    && !Double.isNaN(state.getLatitude()) && !Double.isNaN(state.getLongitude())) {
                appLiveNatureBackground.setWeatherData(
                        state.getWeather(), state.getLatitude(), state.getLongitude()
                );
                airQualityViewModel.refresh(state.getLatitude(), state.getLongitude(), false);
                WeatherWidgetUpdater.updateAll(this);
            } else {
                appLiveNatureBackground.clearWeatherData();
            }

            if (Double.isNaN(latestLatitude)
                    && state.hasWeather()
                    && cityViewModel == null
                    && !Double.isNaN(state.getLatitude())
                    && !Double.isNaN(state.getLongitude())) {
                homeLocationValue.setText(
                        WeatherFormatter.savedCoordinates(state.getLatitude(), state.getLongitude())
                );
            }
        });

        homeSyncStatus.setOnClickListener(view -> {
            performLightHaptic(view);
            refreshWeatherManually();
            refreshAirQualityManually();
            refreshAlertsManually();
        });
        forecastStatus.setOnClickListener(view -> {
            performLightHaptic(view);
            refreshWeatherManually();
            refreshAirQualityManually();
            refreshAlertsManually();
        });
    }

    private void setupCityEngine() {
        cityViewModel = new ViewModelProvider(this).get(CityViewModel.class);
        cityScreenRenderer.setCallbacks(new CityScreenRenderer.Callbacks() {
            @Override public void onSearch(String query) { cityViewModel.searchCities(query); }
            @Override public void onUseCity(CityLocation city) {
                if (citySearchDialog != null) {
                    citySearchDialog.dismiss();
                    citySearchDialog = null;
                }
                cityViewModel.selectCity(city);
                activateCity(city, true, true);
            }
            @Override public void onSaveCity(CityLocation city) { cityViewModel.saveCity(city); }
            @Override public void onRemoveCity(CityLocation city) {
                boolean wasSelected = cityViewModel.isSelected(city);
                cityViewModel.removeCity(city);
                if (wasSelected) {
                    cityViewModel.useCurrentLocation();
                    activateCurrentLocation();
                }
            }
            @Override public void onUseCurrentLocation() {
                cityViewModel.useCurrentLocation();
                activateCurrentLocation();
            }
        });
        cityViewModel.getCityState().observe(this, state -> {
            if (state != null) cityScreenRenderer.render(state);
        });
    }

    private void setupLocationEngine() {
        homeLocationValue.setOnClickListener(view -> {
            performLightHaptic(view);
            CityLocation selectedCity = cityViewModel.getSelectedCity();
            if (selectedCity == null && !deviceLocationManager.hasLocationPermission()) {
                requestLocationAccess();
            } else {
                bottomNavigation.setSelectedItemId(R.id.nav_more);
                findViewById(R.id.cityOpenSearch).performClick();
            }
        });

        CityLocation selectedCity = cityViewModel.getSelectedCity();
        if (selectedCity != null) {
            activateCity(selectedCity, false, false);
            return;
        }
        LocationSnapshotStore.Snapshot snapshot = locationSnapshotStore.load();
        if (snapshot != null && LocationContinuityPolicy.isUsable(
                snapshot.getLatitude(), snapshot.getLongitude(), snapshot.getAccuracyMeters())) {
            latestLatitude = snapshot.getLatitude();
            latestLongitude = snapshot.getLongitude();
            latestLocationCapturedAt = snapshot.getCapturedAt();
            phase6Renderer.setLocationAccuracy(
                    snapshot.getAccuracyMeters(), deviceLocationManager.hasFineLocationPermission());
            homeLocationValue.setText(WeatherFormatter.coordinates(latestLatitude, latestLongitude));
        }
        if (deviceLocationManager.hasLocationPermission()) {
            requestCurrentLocation(false);
            return;
        }

        boolean permissionRequestedBefore = getPreferences(Context.MODE_PRIVATE)
                .getBoolean(PREF_LOCATION_PERMISSION_REQUESTED, false);
        if (!permissionRequestedBefore) {
            getPreferences(Context.MODE_PRIVATE).edit()
                    .putBoolean(PREF_LOCATION_PERMISSION_REQUESTED, true)
                    .apply();
            requestLocationPermission();
        } else {
            showLocationPermissionNeeded();
        }
    }

    private void activateCity(CityLocation city, boolean force, boolean navigateHome) {
        latestLatitude = city.getLatitude();
        latestLongitude = city.getLongitude();
        phase6Renderer.clearLocationAccuracy();
        homeLocationValue.setText(city.getDisplayName());
        weatherViewModel.refreshWeather(latestLatitude, latestLongitude, force);
        airQualityViewModel.refresh(latestLatitude, latestLongitude, force);
        if (navigateHome) bottomNavigation.setSelectedItemId(R.id.nav_home);
    }

    private void activateCurrentLocation() {
        latestLatitude = Double.NaN;
        latestLongitude = Double.NaN;
        requestLocationAccess();
        bottomNavigation.setSelectedItemId(R.id.nav_home);
    }

    private void requestLocationAccess() {
        if (deviceLocationManager.hasLocationPermission()) requestCurrentLocation(false);
        else requestLocationPermission();
    }

    private void requestLocationPermission() {
        locationPermissionLauncher.launch(new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
        });
    }

    private void requestCurrentLocation(boolean forceWeatherRefresh) {
        requestCurrentLocation(forceWeatherRefresh, false);
    }

    private void requestCurrentLocation(boolean forceWeatherRefresh, boolean silentRecheck) {
        if (cityViewModel.getSelectedCity() != null) return;
        lastForegroundLocationCheckAt = System.currentTimeMillis();

        if (!silentRecheck) {
            homeLocationValue.setText(R.string.home_location_requesting);
            if (!hasWeatherData()) homeSyncStatus.setText(R.string.home_sync_location_requesting);
        }

        deviceLocationManager.requestCurrentLocation(new DeviceLocationManager.LocationCallback() {
            @Override
            public void onLocation(Location location) {
                long now = System.currentTimeMillis();
                float accuracy = location.hasAccuracy() ? location.getAccuracy() : Float.NaN;
                double candidateLatitude = location.getLatitude();
                double candidateLongitude = location.getLongitude();
                boolean activate = forceWeatherRefresh || LocationContinuityPolicy.shouldActivate(
                        latestLatitude, latestLongitude, latestLocationCapturedAt,
                        candidateLatitude, candidateLongitude, accuracy, now
                );
                if (!LocationContinuityPolicy.isUsable(candidateLatitude, candidateLongitude, accuracy)) {
                    if (!silentRecheck) runOnUiThread(() -> renderLocationError(
                            DeviceLocationManager.LocationError.LOCATION_UNAVAILABLE));
                    return;
                }
                locationSnapshotStore.save(location, now);
                if (!activate) return;
                latestLatitude = candidateLatitude;
                latestLongitude = candidateLongitude;
                latestLocationCapturedAt = now;
                double resolvedLatitude = candidateLatitude;
                double resolvedLongitude = candidateLongitude;
                boolean precise = deviceLocationManager.hasFineLocationPermission();

                runOnUiThread(() -> {
                    if (cityViewModel.getSelectedCity() != null) return;
                    phase6Renderer.setLocationAccuracy(accuracy, precise);
                    homeLocationValue.setText(
                            WeatherFormatter.coordinates(resolvedLatitude, resolvedLongitude)
                    );
                    homeSyncStatus.setText(R.string.home_sync_location_ready);
                    weatherViewModel.refreshWeather(
                            resolvedLatitude, resolvedLongitude, forceWeatherRefresh
                    );
                    airQualityViewModel.refresh(
                            resolvedLatitude, resolvedLongitude, forceWeatherRefresh
                    );
                });

                placeNameResolver.resolve(
                        resolvedLatitude,
                        resolvedLongitude,
                        label -> runOnUiThread(() -> {
                            if (label == null || label.trim().isEmpty()) return;
                            if (cityViewModel.getSelectedCity() != null) return;
                            if (Math.abs(latestLatitude - resolvedLatitude) > 0.001d
                                    || Math.abs(latestLongitude - resolvedLongitude) > 0.001d) return;
                            homeLocationValue.setText(label);
                        })
                );
            }

            @Override
            public void onError(
                    DeviceLocationManager.LocationError error,
                    String message,
                    Throwable throwable
            ) {
                if (!silentRecheck || !hasWeatherData()) {
                    runOnUiThread(() -> renderLocationError(error));
                }
            }
        });
    }

    private void refreshWeatherManually() {
        CityLocation selectedCity = cityViewModel.getSelectedCity();
        if (selectedCity != null) {
            latestLatitude = selectedCity.getLatitude();
            latestLongitude = selectedCity.getLongitude();
            weatherViewModel.refreshWeather(latestLatitude, latestLongitude, true);
            return;
        }
        if (deviceLocationManager.hasLocationPermission()) {
            requestCurrentLocation(true);
            return;
        }
        requestLocationPermission();
    }

    private void refreshAirQualityManually() {
        CityLocation selectedCity = cityViewModel == null ? null : cityViewModel.getSelectedCity();
        if (selectedCity != null) {
            airQualityViewModel.refresh(selectedCity.getLatitude(), selectedCity.getLongitude(), true);
            return;
        }
        if (!Double.isNaN(latestLatitude) && !Double.isNaN(latestLongitude)) {
            airQualityViewModel.refresh(latestLatitude, latestLongitude, true);
            return;
        }
        if (weatherViewModel != null) {
            WeatherUiState state = weatherViewModel.getWeatherState().getValue();
            if (state != null && !Double.isNaN(state.getLatitude()) && !Double.isNaN(state.getLongitude())) {
                airQualityViewModel.refresh(state.getLatitude(), state.getLongitude(), true);
            }
        }
    }

    private void refreshAlertsManually() {
        if (weatherViewModel == null || alertViewModel == null) return;
        WeatherUiState state = weatherViewModel.getWeatherState().getValue();
        if (state != null && state.hasWeather()) {
            alertViewModel.refresh(state, true);
        }
    }

    private void renderLocationError(DeviceLocationManager.LocationError error) {
        if (cityViewModel.getSelectedCity() != null) return;
        if (error == DeviceLocationManager.LocationError.PERMISSION_REQUIRED) {
            showLocationPermissionNeeded();
            return;
        }
        if (error == DeviceLocationManager.LocationError.PLAY_SERVICES_UNAVAILABLE) {
            homeLocationValue.setText(R.string.home_location_play_services_unavailable);
            if (!hasWeatherData()) homeSyncStatus.setText(R.string.home_sync_location_service_unavailable);
            return;
        }
        homeLocationValue.setText(R.string.home_location_unavailable);
        if (!hasWeatherData()) homeSyncStatus.setText(R.string.home_sync_location_unavailable);
    }

    private void showLocationPermissionNeeded() {
        if (cityViewModel.getSelectedCity() != null) return;
        homeLocationValue.setText(R.string.home_location_permission_needed);
        if (!hasWeatherData()) homeSyncStatus.setText(R.string.home_sync_location_permission_denied);
    }

    private boolean hasWeatherData() {
        if (weatherViewModel == null) return false;
        WeatherUiState state = weatherViewModel.getWeatherState().getValue();
        return state != null && state.hasWeather();
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra("open_weather_alerts", false)) {
            bottomNavigation.post(this::openAlertsCenter);
            return;
        }

        String destination = intent.getStringExtra(WeatherWidgetUpdater.EXTRA_OPEN_DESTINATION);
        if (WeatherWidgetUpdater.DESTINATION_FORECAST.equals(destination)) {
            bottomNavigation.post(() -> bottomNavigation.setSelectedItemId(R.id.nav_forecast));
        } else if (WeatherWidgetUpdater.DESTINATION_HOME.equals(destination)) {
            bottomNavigation.post(() -> bottomNavigation.setSelectedItemId(R.id.nav_home));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    private void renderDestination(int itemId) {
        pageHome.setVisibility(itemId == R.id.nav_home ? View.VISIBLE : View.GONE);
        findViewById(R.id.homeReadabilityScrim).setVisibility(
                itemId == R.id.nav_home ? View.VISIBLE : View.GONE);
        pageForecast.setVisibility(itemId == R.id.nav_forecast ? View.VISIBLE : View.GONE);
        pageRadar.setVisibility(itemId == R.id.nav_radar ? View.VISIBLE : View.GONE);
        pageWallpaper.setVisibility(itemId == R.id.nav_wallpaper ? View.VISIBLE : View.GONE);
        pageMore.setVisibility(itemId == R.id.nav_more ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putInt(STATE_SELECTED_DESTINATION, bottomNavigation.getSelectedItemId());
        RadioGroup tabs = findViewById(R.id.forecastTabs);
        outState.putInt("forecast_tab", tabs.getCheckedRadioButtonId());
        super.onSaveInstanceState(outState);
    }
}
