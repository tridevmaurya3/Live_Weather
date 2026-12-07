package com.tridev.liveweather.wallpaper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Build;
import android.os.Handler;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.Nullable;

import com.tridev.liveweather.data.local.WallpaperMediaPreferences;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Personal wallpaper frames rendered on the same EGL thread as the weather scene. */
final class WallpaperMediaRenderer {
    private static final String TAG = "WallpaperMedia";
    private static final String VERTEX = "attribute vec2 aPosition; varying vec2 vUv;"
            + "void main(){gl_Position=vec4(aPosition,0.0,1.0);vUv=aPosition*0.5+0.5;}";
    private static final String FRAGMENT = "precision mediump float; varying vec2 vUv;"
            + "uniform SAMPLER uTexture; uniform vec2 uCrop; uniform mat4 uTransform;"
            + "void main(){vec2 p=0.5+(vUv-0.5)*uCrop;"
            + "gl_FragColor=vec4(texture2D(uTexture,(uTransform*vec4(p,0.0,1.0)).xy).rgb,1.0);}";
    private static final float[] PHOTO_TRANSFORM = {
            1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1
    };

    private final Context context;
    private final Handler handler;
    private final FloatBuffer quad = ByteBuffer.allocateDirect(8 * Float.BYTES)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final WallpaperSkyMask skyMask = new WallpaperSkyMask();
    private boolean maskDirty = true;
    private int maskScreenWidth;
    private int maskScreenHeight;
    private final float[] videoTransform = new float[16];
    @Nullable private WallpaperMediaPreferences.Selection selected;
    @Nullable private WallpaperMediaPreferences.Selection loaded;
    @Nullable private MediaPlayer player;
    @Nullable private SurfaceTexture videoTexture;
    @Nullable private Surface videoSurface;
    private int texture;
    private int program;
    private int position;
    private int crop;
    private int transform;
    private int sampler;
    private int imageWidth;
    private int imageHeight;
    private boolean visible;
    private boolean prepared;
    private boolean framePending;
    private boolean frameReady;
    private boolean failed;

    WallpaperMediaRenderer(Context context, Handler handler) {
        this.context = context.getApplicationContext();
        this.handler = handler;
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
    }

    void select(WallpaperMediaPreferences.Selection selection) {
        selected = selection;
    }

    void setVisible(boolean visible) {
        this.visible = visible;
        if (player == null || !prepared || failed) return;
        try {
            if (visible && !player.isPlaying()) player.start();
            else if (!visible && player.isPlaying()) player.pause();
        } catch (IllegalStateException error) {
            fail(error);
        }
    }

    boolean draw(int width, int height, boolean weatherEffects) {
        if (selected == null) return false;
        if (!selected.sameMedia(loaded)) {
            release();
            loaded = selected;
            if (loaded.uri != null) {
                try {
                    initialize(loaded.uri, loaded.source == WallpaperMediaPreferences.Source.VIDEO);
                } catch (IOException | RuntimeException error) {
                    fail(error);
                }
            }
        }
        if (failed || program == 0) return false;
        boolean video = videoTexture != null;
        if (video && framePending) {
            try {
                videoTexture.updateTexImage();
                videoTexture.getTransformMatrix(videoTransform);
                framePending = false;
                frameReady = true;
                maskDirty = true;
            } catch (RuntimeException error) {
                fail(error);
            }
        }
        if (failed || !frameReady || imageWidth <= 0 || imageHeight <= 0) return false;

        float screenRatio = (float) width / height;
        float imageRatio = (float) imageWidth / imageHeight;
        int target = video ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(target, texture);
        GLES20.glUniform1i(sampler, 0);
        GLES20.glUniform2f(crop, Math.min(1f, screenRatio / imageRatio),
                Math.min(1f, imageRatio / screenRatio));
        GLES20.glUniformMatrix4fv(transform, 1, false, video ? videoTransform : PHOTO_TRANSFORM, 0);
        quad.position(0);
        GLES20.glEnableVertexAttribArray(position);
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad);
        if (weatherEffects && (maskDirty || maskScreenWidth != width || maskScreenHeight != height)) {
            if (width >= WallpaperSkyMask.WIDTH && height >= WallpaperSkyMask.HEIGHT) {
                GLES20.glViewport(0, 0, WallpaperSkyMask.WIDTH, WallpaperSkyMask.HEIGHT);
                try {
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                    skyMask.capture(video);
                } finally {
                    GLES20.glViewport(0, 0, width, height);
                }
                maskDirty = false;
                maskScreenWidth = width;
                maskScreenHeight = height;
            } else {
                skyMask.release();
            }
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(position);
        GLES20.glBindTexture(target, 0);
        return true;
    }

    int skyMaskTexture() {
        return skyMask.texture();
    }

    private void initialize(Uri uri, boolean video) throws IOException {
        String fragment = FRAGMENT.replace("SAMPLER", video ? "samplerExternalOES" : "sampler2D");
        if (video) fragment = "#extension GL_OES_EGL_image_external : require\n" + fragment;
        program = link(fragment);
        position = GLES20.glGetAttribLocation(program, "aPosition");
        sampler = GLES20.glGetUniformLocation(program, "uTexture");
        crop = GLES20.glGetUniformLocation(program, "uCrop");
        transform = GLES20.glGetUniformLocation(program, "uTransform");

        int target = video ? GLES11Ext.GL_TEXTURE_EXTERNAL_OES : GLES20.GL_TEXTURE_2D;
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        texture = ids[0];
        GLES20.glBindTexture(target, texture);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        try {
            if (video) {
                initializeVideo(uri);
            } else {
                Bitmap bitmap = decodePhoto(uri);
                try {
                    imageWidth = bitmap.getWidth();
                    imageHeight = bitmap.getHeight();
                    GLUtils.texImage2D(target, 0, bitmap, 0);
                    frameReady = true;
                } finally {
                    bitmap.recycle();
                }
            }
        } finally {
            GLES20.glBindTexture(target, 0);
        }
    }

    private void initializeVideo(Uri uri) throws IOException {
        videoTexture = new SurfaceTexture(texture);
        videoTexture.setOnFrameAvailableListener(source -> {
            if (source == videoTexture) framePending = true;
        }, handler);
        videoSurface = new Surface(videoTexture);
        MediaPlayer media = new MediaPlayer();
        player = media;
        media.setDataSource(context, uri);
        media.setSurface(videoSurface);
        media.setOnErrorListener((source, what, extra) -> {
            if (source == player) fail(new IOException("Video playback error " + what + "/" + extra));
            return true;
        });
        media.setOnVideoSizeChangedListener((source, width, height) -> {
            if (source == player) {
                imageWidth = width;
                imageHeight = height;
            }
        });
        media.setOnPreparedListener(source -> {
            if (source != player || failed) return;
            try {
                imageWidth = source.getVideoWidth();
                imageHeight = source.getVideoHeight();
                if (imageWidth <= 0 || imageHeight <= 0) {
                    fail(new IOException("No video track"));
                    return;
                }
                prepared = true;
                source.setVolume(0f, 0f);
                source.setLooping(true);
                if (visible) source.start();
            } catch (RuntimeException error) {
                fail(error);
            }
        });
        media.prepareAsync();
    }

    private Bitmap decodePhoto(Uri uri) throws IOException {
        int[] maxTexture = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxTexture, 0);
        int limit = Math.min(2048, maxTexture[0]);
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.getContentResolver(), uri),
                    (decoder, info, source) -> {
                        int w = info.getSize().getWidth();
                        int h = info.getSize().getHeight();
                        float scale = Math.min(1f, (float) limit / Math.max(w, h));
                        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        decoder.setTargetSize(Math.max(1, Math.round(w * scale)),
                                Math.max(1, Math.round(h * scale)));
                    });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, options);
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > limit) {
            options.inSampleSize *= 2;
        }
        Bitmap bitmap;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(input, null, options);
        }
        if (bitmap == null) throw new IOException("Could not decode photo");
        return orientPhoto(uri, bitmap);
    }

    private Bitmap orientPhoto(Uri uri, Bitmap bitmap) {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) return bitmap;
            ExifInterface exif = new ExifInterface(input);
            int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90
                    || orientation == ExifInterface.ORIENTATION_TRANSPOSE) matrix.setRotate(90);
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180
                    || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL) matrix.setRotate(180);
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270
                    || orientation == ExifInterface.ORIENTATION_TRANSVERSE) matrix.setRotate(270);
            if (orientation == ExifInterface.ORIENTATION_FLIP_HORIZONTAL
                    || orientation == ExifInterface.ORIENTATION_FLIP_VERTICAL
                    || orientation == ExifInterface.ORIENTATION_TRANSPOSE
                    || orientation == ExifInterface.ORIENTATION_TRANSVERSE) matrix.postScale(-1, 1);
            if (matrix.isIdentity()) return bitmap;
            Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(),
                    matrix, true);
            if (rotated != bitmap) bitmap.recycle();
            return rotated;
        } catch (IOException | RuntimeException ignored) {
            return bitmap;
        }
    }

    private void fail(Exception error) {
        failed = true;
        stopVideo();
        Log.w(TAG, "Personal wallpaper unavailable; using the weather scene", error);
    }

    void release() {
        skyMask.release();
        maskDirty = true;
        stopVideo();
        if (texture != 0) GLES20.glDeleteTextures(1, new int[]{texture}, 0);
        if (program != 0) GLES20.glDeleteProgram(program);
        texture = 0;
        program = 0;
        loaded = null;
        failed = false;
        frameReady = false;
        imageWidth = 0;
        imageHeight = 0;
    }

    private void stopVideo() {
        if (player != null) player.release();
        if (videoSurface != null) videoSurface.release();
        if (videoTexture != null) videoTexture.release();
        player = null;
        videoSurface = null;
        videoTexture = null;
        prepared = false;
        framePending = false;
    }

    private static int link(String fragment) {
        int vertex = compile(GLES20.GL_VERTEX_SHADER, VERTEX);
        int pixel = 0;
        try {
            pixel = compile(GLES20.GL_FRAGMENT_SHADER, fragment);
            int program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vertex);
            GLES20.glAttachShader(program, pixel);
            GLES20.glLinkProgram(program);
            int[] status = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
            if (status[0] != 0) return program;
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException(log);
        } finally {
            GLES20.glDeleteShader(vertex);
            if (pixel != 0) GLES20.glDeleteShader(pixel);
        }
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] != 0) return shader;
        String log = GLES20.glGetShaderInfoLog(shader);
        GLES20.glDeleteShader(shader);
        throw new IllegalStateException(log);
    }
}
