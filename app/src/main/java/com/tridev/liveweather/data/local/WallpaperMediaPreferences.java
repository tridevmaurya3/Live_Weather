package com.tridev.liveweather.data.local;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.util.Objects;

/** Retains independent photo and video slots and the selected wallpaper source. */
public final class WallpaperMediaPreferences {
    private static final String SOURCE = "source";
    private static final String EFFECTS = "effects";
    private final SharedPreferences preferences;

    public enum Source {
        WEATHER("weather"), PHOTO("photo"), VIDEO("video");

        private final String key;

        Source(String key) {
            this.key = key;
        }
    }

    public WallpaperMediaPreferences(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences("wallpaper_media", Context.MODE_PRIVATE);
    }

    @Nullable
    public Uri mediaUri(Source source) {
        if (source == Source.WEATHER) return null;
        String value = preferences.getString(source.key, null);
        return value == null ? null : Uri.parse(value);
    }

    public void saveMedia(Source source, Uri uri) {
        if (source == Source.WEATHER) throw new IllegalArgumentException("A media slot is required");
        preferences.edit().putString(source.key, uri.toString()).putString(SOURCE, source.key).apply();
    }

    public void select(Source source) {
        if (source == Source.WEATHER || mediaUri(source) != null) {
            preferences.edit().putString(SOURCE, source.key).apply();
        }
    }

    public void setEffects(boolean enabled) {
        preferences.edit().putBoolean(EFFECTS, enabled).apply();
    }

    public Selection load() {
        String value = preferences.getString(SOURCE, Source.WEATHER.key);
        Source source = Source.PHOTO.key.equals(value) ? Source.PHOTO
                : Source.VIDEO.key.equals(value) ? Source.VIDEO : Source.WEATHER;
        Uri uri = mediaUri(source);
        return new Selection(uri == null ? Source.WEATHER : source, uri,
                preferences.getBoolean(EFFECTS, false));
    }

    public void register(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    public void unregister(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    public static final class Selection {
        public final Source source;
        @Nullable public final Uri uri;
        public final boolean effects;

        private Selection(Source source, @Nullable Uri uri, boolean effects) {
            this.source = source;
            this.uri = uri;
            this.effects = effects;
        }

        public boolean sameMedia(@Nullable Selection other) {
            return other != null && source == other.source && Objects.equals(uri, other.uri);
        }
    }
}
