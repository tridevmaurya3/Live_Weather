package com.tridev.liveweather.ui.gl;

/**
 * Fits a body's visible transit to the wallpaper frame. The ephemeris still controls
 * the horizon crossings, transit time, visibility and light. The screen arc is composed
 * independently of the compass panorama so low seasonal transits still reach the upper sky.
 */
final class CelestialArcProjection {
    private static final double HORIZON = 0.49;
    private static final double PEAK = 0.085;
    private static final double EDGE = 0.022;
    private static final double MIN_CULMINATION = Math.toRadians(0.5);

    private CelestialArcProjection() {}

    static Position project(double altitudeDegrees, double azimuthDegrees, double latitudeDegrees) {
        double altitude = Math.toRadians(altitudeDegrees);
        double azimuth = Math.toRadians(azimuthDegrees);
        double latitude = Math.toRadians(clamp(latitudeDegrees, -89.999, 89.999));
        double sinDeclination = Math.sin(latitude) * Math.sin(altitude)
                + Math.cos(latitude) * Math.cos(altitude) * Math.cos(azimuth);
        double declination = Math.asin(clamp(sinDeclination, -1, 1));
        double hourAngle = Math.atan2(
                -Math.cos(altitude) * Math.sin(azimuth),
                Math.cos(latitude) * Math.sin(altitude)
                        - Math.sin(latitude) * Math.cos(altitude) * Math.cos(azimuth));
        double horizonHourAngle = Math.acos(clamp(-Math.tan(latitude) * Math.tan(declination), -1, 1));
        double progress = 0.5 + 0.5 * hourAngle / Math.max(0.001, horizonHourAngle);
        double culmination = Math.PI * 0.5 - Math.abs(latitude - declination);
        double height = Math.pow(clamp(altitude / Math.max(MIN_CULMINATION, culmination), 0, 1), 0.82);
        double y = HORIZON - (HORIZON - PEAK) * height + Math.max(0, -altitudeDegrees) * 0.006;
        return new Position((float) (EDGE + (1 - 2 * EDGE) * clamp(progress, 0, 1)),
                (float) Math.min(1, y));
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    static final class Position {
        final float x;
        final float y;

        Position(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }
}
