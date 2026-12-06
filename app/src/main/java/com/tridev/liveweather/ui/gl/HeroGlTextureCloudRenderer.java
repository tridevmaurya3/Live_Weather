package com.tridev.liveweather.ui.gl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;


import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Seamless layered density fields lit in the same sky projection as the Sun and Moon. */
public final class HeroGlTextureCloudRenderer {

    private static final float[] QUAD = {-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f};

    private static final String VS = String.join("\n",
            "attribute vec2 aPosition;",
            "varying vec2 vUv;",
            "void main(){vUv=aPosition*0.5+0.5;gl_Position=vec4(aPosition,0.0,1.0);}");

    private static final String FS = String.join("\n",
            "#ifdef GL_FRAGMENT_PRECISION_HIGH",
            "precision highp float;",
            "#else",
            "precision mediump float;",
            "#endif",
            "varying vec2 vUv;",
            "uniform sampler2D uNoise;",
            "uniform vec2 uResolution;",
            "uniform float uTime;",
            "uniform float uCloud;",
            "uniform float uDensity;",
            "uniform float uFarLayer;",
            "uniform float uMidLayer;",
            "uniform float uNearLayer;",
            "uniform float uStormCeiling;",
            "uniform float uRain;",
            "uniform float uStorm;",
            "uniform float uBrightness;",
            "uniform float uWind;",
            "uniform float uWindDir;",
            "uniform float uParallax;",
            "uniform float uDetail;",
            "uniform float uSceneLight;",
            "uniform vec2 uSunPos;",
            "uniform float uSunVis;",
            "uniform float uSunAltitude;",
            "uniform vec2 uMoonPos;",
            "uniform float uMoonVis;",
            "float noiseAt(vec2 p) { return texture2D(uNoise, p).r; }",
            "float densityAt(vec2 p) {",
            "  float n=noiseAt(p)*0.53+noiseAt(p*2.13+vec2(0.31,0.27))*0.25;",
            "  n+=noiseAt(p*4.41+vec2(0.13,0.57))*0.14;",
            "  n+=mix(0.5,noiseAt(p*9.53),uDetail)*0.08;",
            "  return n;",
            "}",
            "vec4 layer(vec2 p,vec2 flow,vec2 lightDir,float amount,float height,float scale,float sheet) {",
            "  float band=1.0-smoothstep(0.06,0.42,abs(p.y-height));",
            "  vec2 q=vec2(p.x*scale,p.y*mix(scale,scale*2.10,sheet))+flow;",
            "  float threshold=mix(0.69,0.38,amount)+mix(0.18,0.065,sheet)*(1.0-band);",
            "  float lower=smoothstep(height+0.07,height+0.34,p.y)*(1.0-sheet)*0.16;",
            "  float density=densityAt(q)-threshold-lower-uStorm*0.035;",
            "  float alpha=1.0-exp(-max(0.0,density)*mix(16.0,29.0,sheet));",
            "  float lightDensity=densityAt(q+lightDir*0.025)-threshold;",
            "  float rim=clamp((density-lightDensity)*13.0+0.38,0.0,1.0);",
            "  float day=smoothstep(-13.0,11.0,uSunAltitude);",
            "  float darkWeather=clamp(uStorm*0.65+uRain*0.36+uStormCeiling*0.28,0.0,1.0);",
            "  float sun=clamp(uSunVis*(1.0-darkWeather),0.0,1.0);",
            "  float twilight=1.0-smoothstep(0.0,17.0,abs(uSunAltitude));",
            "  vec3 shade=mix(vec3(0.095,0.12,0.18),vec3(0.54,0.62,0.73),day);",
            "  shade*=mix(0.49,1.0,1.0-darkWeather);",
            "  shade*=mix(0.62,1.14,uSceneLight);",
            "  vec3 lit=mix(vec3(0.96,0.97,0.99),vec3(1.0,0.72,0.46),twilight*0.58);",
            "  float directLight=day*(0.30+0.59*rim)*mix(0.48,1.0,uBrightness)*(0.32+sun*0.68);",
            "  vec3 color=mix(shade,lit,directLight);",
            "  color=mix(color,mix(vec3(0.12,0.15,0.19),vec3(0.32,0.36,0.40),rim),darkWeather*0.74);",
            "  float nearMoon=1.0-smoothstep(0.04,0.55,length(p-uMoonPos));",
            "  color+=vec3(0.12,0.17,0.25)*uMoonVis*nearMoon*rim*(1.0-day)*0.35;",
            "  return vec4(clamp(color,0.0,1.0),alpha*mix(0.27,0.99,smoothstep(0.015,0.44,amount)));",
            "}",
            "void over(inout vec4 sum,vec4 cloud) {",
            "  sum.rgb=mix(sum.rgb,cloud.rgb,cloud.a);",
            "  sum.a=cloud.a+sum.a*(1.0-cloud.a);",
            "}",
            "void main() {",
            "  vec2 p=vec2(vUv.x,1.0-vUv.y);",
            "  float aspect=uResolution.x/max(1.0,uResolution.y);",
            "  vec2 lightDir=normalize((uSunPos-p)*vec2(aspect,1.0)+vec2(0.001,-0.14));",
            "  float sheet=max(smoothstep(0.53,0.98,uCloud),uStormCeiling);",
            "  float base=clamp(uCloud*0.75+uDensity*0.25,0.0,1.0);",
            "  vec2 wind=vec2(sin(uWindDir),cos(uWindDir)*0.24);",
            "  vec2 flow=-wind*uTime*(0.003+0.014*uWind);",
            "  vec2 pan=vec2((uParallax-0.5)*0.09,0.0);",
            "  vec4 sum=vec4(0.0);",
            "  over(sum,layer(p,flow*0.36+pan*0.28+vec2(0.17,0.11),lightDir,base*0.57+uFarLayer*0.38,0.20,0.86,0.75));",
            "  over(sum,layer(p,flow*0.69+pan*0.58+vec2(0.67,0.36),lightDir,base*0.66+uMidLayer*0.31,0.35,0.65,sheet));",
            "  over(sum,layer(p,flow+pan+vec2(0.32,0.73),lightDir,base*0.71+uNearLayer*0.27,0.45,0.48,sheet));",
            "  float ceiling=max(uStorm*0.80,sheet*max(uRain,0.42));",
            "  float blanket=ceiling*(1.0-smoothstep(0.28,0.67,p.y));",
            "  vec3 gray=mix(vec3(0.32,0.37,0.43),vec3(0.17,0.20,0.24),uStorm);",
            "  gray*=mix(0.30,1.0,smoothstep(-13.0,10.0,uSunAltitude));",
            "  sum.rgb=mix(sum.rgb,gray*sum.a,uStorm*0.24)+gray*blanket*(1.0-sum.a);",
            "  sum.a+=blanket*(1.0-sum.a);",
            "  float fade=1.0-smoothstep(0.63,0.91,p.y);",
            "  gl_FragColor=vec4(sum.rgb/max(sum.a,0.001),sum.a*fade*smoothstep(0.015,0.09,uCloud));",
            "}");

    private final FloatBuffer quad;
    private int program;
    private int texture;
    private int aPosition;
    private int uNoise;
    private int uResolution;
    private int uTime;
    private int uCloud;
    private int uDensity;
    private int uFarLayer;
    private int uMidLayer;
    private int uNearLayer;
    private int uStormCeiling;
    private int uRain;
    private int uStorm;
    private int uBrightness;
    private int uWind;
    private int uWindDir;
    private int uParallax;
    private int uDetail;
    private int uSceneLight;
    private int uSunPos;
    private int uSunVis;
    private int uSunAltitude;
    private int uMoonPos;
    private int uMoonVis;

    private int width = 1;
    private int height = 1;
    private long startNanos;
    private volatile float detailScale = 1f;
    @Nullable private volatile GlSceneSnapshot snapshot;

    public HeroGlTextureCloudRenderer() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(QUAD.length * 4).order(ByteOrder.nativeOrder());
        quad = buffer.asFloatBuffer();
        quad.put(QUAD).position(0);
    }

    public void setSnapshot(@Nullable GlSceneSnapshot value) {
        snapshot = value;
    }

    public void setDetailScale(float value) {
        detailScale = clamp(value, 0.5f, 1f);
    }

    public void onSurfaceCreated() {
        program = createProgram(VS, FS);
        texture = GlDeterministicTextureFactory.createCloudNoiseTexture();
        aPosition = GLES20.glGetAttribLocation(program, "aPosition");
        uNoise = u("uNoise");
        uResolution = u("uResolution");
        uTime = u("uTime");
        uCloud = u("uCloud");
        uDensity = u("uDensity");
        uFarLayer = u("uFarLayer");
        uMidLayer = u("uMidLayer");
        uNearLayer = u("uNearLayer");
        uStormCeiling = u("uStormCeiling");
        uRain = u("uRain");
        uStorm = u("uStorm");
        uBrightness = u("uBrightness");
        uWind = u("uWind");
        uWindDir = u("uWindDir");
        uParallax = u("uParallax");
        uDetail = u("uDetail");
        uSceneLight = u("uSceneLight");
        uSunPos = u("uSunPos");
        uSunVis = u("uSunVis");
        uSunAltitude = u("uSunAltitude");
        uMoonPos = u("uMoonPos");
        uMoonVis = u("uMoonVis");
        startNanos = System.nanoTime();
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
    }

    public void onSurfaceChanged(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        GLES20.glViewport(0, 0, this.width, this.height);
    }

    public void drawFrame() {
        GlSceneSnapshot scene = snapshot;
        if (program == 0 || texture == 0 || scene == null || scene.cloudCover < 0.015f) {
            return;
        }

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);

        GLES20.glUniform1i(uNoise, 0);
        GLES20.glUniform2f(uResolution, width, height);
        GLES20.glUniform1f(uTime, (System.nanoTime() - startNanos) / 1_000_000_000f);
        GLES20.glUniform1f(uCloud, scene.cloudCover);
        GLES20.glUniform1f(uDensity, scene.cloudDensity);
        GLES20.glUniform1f(uFarLayer, scene.cloudFarLayer);
        GLES20.glUniform1f(uMidLayer, scene.cloudMidLayer);
        GLES20.glUniform1f(uNearLayer, scene.cloudNearLayer);
        GLES20.glUniform1f(uStormCeiling, scene.cloudStormCeiling);
        GLES20.glUniform1f(uRain, Math.max(scene.rainIntensity, scene.drizzleIntensity * 0.6f));
        GLES20.glUniform1f(uStorm, scene.stormIntensity);
        GLES20.glUniform1f(uBrightness, scene.cloudBrightness);
        GLES20.glUniform1f(uWind, scene.windStrength);
        GLES20.glUniform1f(uWindDir, scene.windDirectionRadians);
        GLES20.glUniform1f(uParallax, scene.parallax);
        GLES20.glUniform1f(uDetail, detailScale);
        GLES20.glUniform1f(uSceneLight, scene.sceneLight);
        GLES20.glUniform2f(uSunPos, scene.sunX, scene.sunY);
        GLES20.glUniform1f(uSunVis, scene.sunVisibility);
        GLES20.glUniform1f(uSunAltitude, scene.sunAltitude);
        GLES20.glUniform2f(uMoonPos, scene.moonX, scene.moonY);
        GLES20.glUniform1f(uMoonVis, scene.moonVisibility);

        quad.position(0);
        GLES20.glEnableVertexAttribArray(aPosition);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPosition);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    public void release() {
        if (texture != 0) {
            int[] ids = {texture};
            GLES20.glDeleteTextures(1, ids, 0);
            texture = 0;
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
    }

    private int u(@NonNull String name) {
        return GLES20.glGetUniformLocation(program, name);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int createProgram(String vertexSource, String fragmentSource) {
        int vertex = compile(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compile(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
        int result = GLES20.glCreateProgram();
        GLES20.glAttachShader(result, vertex);
        GLES20.glAttachShader(result, fragment);
        GLES20.glLinkProgram(result);
        int[] status = new int[1];
        GLES20.glGetProgramiv(result, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vertex);
        GLES20.glDeleteShader(fragment);
        if (status[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(result);
            GLES20.glDeleteProgram(result);
            throw new IllegalStateException("Texture cloud program link failed: " + log);
        }
        return result;
    }

    private static int compile(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("Texture cloud shader compile failed: " + log);
        }
        return shader;
    }
}
