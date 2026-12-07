package com.tridev.liveweather.wallpaper;

import android.opengl.GLES20;

import java.nio.ByteBuffer;
import java.util.Arrays;

/** Identifies top-connected sky in the cropped photo or video frame. */
final class WallpaperSkyMask {
    static final int WIDTH = 180;
    static final int HEIGHT = 320;
    private static final int PIXELS = WIDTH * HEIGHT;

    private final ByteBuffer rgba = ByteBuffer.allocateDirect(PIXELS * 4);
    private final ByteBuffer opacity = ByteBuffer.allocateDirect(PIXELS);
    private final byte[] labels = new byte[PIXELS];
    private final int[] queue = new int[PIXELS];
    private final int[] texture = new int[1];

    int texture() {
        return texture[0];
    }

    void capture(boolean video) {
        rgba.clear();
        GLES20.glReadPixels(0, 0, WIDTH, HEIGHT, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba);
        build(video);

        // Preserve the 2D photo binding. The media quad is drawn again immediately after this pass.
        GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, previousBinding, 0);
        boolean create = texture[0] == 0;
        if (create) GLES20.glGenTextures(1, texture, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0]);
        if (create) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, WIDTH, HEIGHT, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, opacity);
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, WIDTH, HEIGHT,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, opacity);
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, previousBinding[0]);
    }

    private final int[] previousBinding = new int[1];

    private void build(boolean video) {
        Arrays.fill(labels, (byte) 0);
        int bottom = HEIGHT - HEIGHT * (video ? 51 : 49) / 100;
        for (int i = bottom * WIDTH; i < PIXELS; i++) {
            int r = rgba.get(i * 4) & 255;
            int g = rgba.get(i * 4 + 1) & 255;
            int b = rgba.get(i * 4 + 2) & 255;
            boolean blue = b - r >= 10 && b - g >= 3 && g >= r && b >= 93;
            int range = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            boolean bright = b >= 165 && g >= 155 && range <= 31 && b >= g - 3 && g >= r - 13;
            if (blue || (video && bright)) labels[i] = 1;
        }
        int count = 0;
        for (int i = PIXELS - WIDTH; i < PIXELS; i++) count = enqueue(i, count);
        for (int j = 0; j < count; j++) {
            int i = queue[j];
            int x = i % WIDTH;
            int y = i / WIDTH;
            if (x > 0) count = enqueue(i - 1, count);
            if (x < WIDTH - 1) count = enqueue(i + 1, count);
            if (y > bottom) count = enqueue(i - WIDTH, count);
            if (y < HEIGHT - 1) count = enqueue(i + WIDTH, count);
        }
        opacity.clear();
        for (int i = 0; i < PIXELS; i++) {
            int alpha = 0;
            if (labels[i] == 2) {
                alpha = 255;
                int x = i % WIDTH;
                int y = i / WIDTH;
                for (int yy = Math.max(bottom, y - 1); yy <= Math.min(HEIGHT - 1, y + 1); yy++) {
                    for (int xx = Math.max(0, x - 1); xx <= Math.min(WIDTH - 1, x + 1); xx++) {
                        if (labels[yy * WIDTH + xx] != 2) alpha -= 61;
                    }
                }
            }
            opacity.put((byte) Math.max(0, alpha));
        }
        opacity.flip();
    }

    private int enqueue(int index, int count) {
        if (labels[index] == 1) {
            labels[index] = 2;
            queue[count++] = index;
        }
        return count;
    }

    void release() {
        if (texture[0] == 0) return;
        GLES20.glDeleteTextures(1, texture, 0);
        texture[0] = 0;
    }
}
