package com.tridev.liveweather.ui.gl;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tridev.liveweather.LiveWeatherApplication;
import com.tridev.liveweather.R;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Cinematic-but-natural sky, Sun and Moon pass shared by app Hero and Live Wallpaper.
 * Astronomy stays authoritative; this shader only improves atmospheric scattering,
 * twilight continuity, disc softness, lunar surface response and real thermal ambience.
 */
public final class HeroGlSkyCelestialRenderer {

    private static final float[] QUAD = {
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
    };

    private static final String VERTEX_SHADER = String.join("\n",
            "attribute vec2 aPosition;",
            "varying vec2 vUv;",
            "void main(){",
            "  vUv=aPosition*0.5+0.5;",
            "  gl_Position=vec4(aPosition,0.0,1.0);",
            "}"
    );

    private static final String FRAGMENT_SHADER = String.join("\n",
            "#ifdef GL_FRAGMENT_PRECISION_HIGH",
            "precision highp float;",
            "#else",
            "precision mediump float;",
            "#endif",
            "varying vec2 vUv;",
            "uniform vec2 uResolution;",
            "uniform vec3 uTop;",
            "uniform vec3 uMid;",
            "uniform vec3 uHorizon;",
            "uniform vec2 uSunPos;",
            "uniform float uSunVis;",
            "uniform float uSunAltitude;",
            "uniform vec2 uMoonPos;",
            "uniform float uMoonVis;",
            "uniform float uMoonIllum;",
            "uniform float uMoonRotation;",
            "uniform float uMoonAltitude;",
            "uniform sampler2D uMoonSurface;",
            "uniform float uMoonSurfaceReady;",
            "uniform float uFog;",
            "uniform float uHaze;",
            "uniform float uVisibility;",
            "uniform float uThermal;",
            "uniform float uWallpaperCelestial;",
            "",
            // Distances in the approved reference's 594-pixel-high frame.
            "float celestialExtinction(float haze,float low){",
            "  return exp(-haze*(1.05+0.65*low));",
            "}",
            "vec3 wallpaperCelestial(vec3 color,vec2 p,float aspect){",
            "  float visibilityLoss=1.0-smoothstep(0.35,0.82,uVisibility);",
            "  float haze=max(smoothstep(0.12,0.75,uHaze),max(uFog*0.92,visibilityLoss*0.52));",
            "  float lowSun=1.0-smoothstep(3.0,21.0,uSunAltitude);",
            "  float sunGate=smoothstep(-0.85,-0.18,uSunAltitude);",
            "  if(sunGate>0.0){",
            "    vec2 ray=(p-uSunPos)*vec2(aspect,1.0)*594.0;",
            "    float d=length(ray);",
            "    float transmission=celestialExtinction(haze,lowSun)*sunGate;",
            "    float daylight=smoothstep(2.0,14.0,uSunAltitude);",
            "    vec3 disc=mix(vec3(1.0,0.57,0.26),vec3(1.0,1.0,0.985),daylight);",
            "    vec3 glow=mix(vec3(1.0,0.47,0.16),vec3(1.0,0.87,0.64),daylight);",
            // The approved portrait preview has a solar disc about 11% of the screen width.
            "    float radius=594.0*min(aspect,0.62)*mix(0.059,0.054,daylight);",
            "    float core=1.0-smoothstep(radius*(0.94-0.20*haze),radius*(1.06+0.34*haze),d);",
            "    float fromLimb=max(0.0,d-radius);",
            "    float halo=0.36*exp(-fromLimb/(6.0+18.0*haze))+0.08*exp(-fromLimb/(22.0+38.0*haze));",
            "    float clear=1.0-smoothstep(0.10,0.56,haze);",
            "    float glare=mix(0.24,1.0,daylight)*clear;",
            "    float streak=0.0;",
            "    if(glare>0.001 && d>radius*0.85 && fromLimb<85.0){",
            "      float angle=atan(ray.y,ray.x+0.00001);",
            "      float warped=angle+0.12*sin(angle*3.0+0.55);",
            "      float narrow=pow(max(0.0,0.5+0.5*cos(warped*7.0+0.58)),16.0);",
            "      float soft=pow(max(0.0,0.5+0.5*cos(warped*7.0+0.58)),5.0);",
            "      float weight=0.34+0.66*pow(0.5+0.5*cos(angle*3.0-0.95),1.4);",
            "      float reach=25.0+23.0*(0.5+0.5*cos(angle*2.0+0.58));",
            "      streak=(narrow*0.40+soft*0.14)*weight*smoothstep(radius*0.85,radius+4.0,d)",
            "        *exp(-fromLimb/reach)*(1.0-smoothstep(reach,reach+38.0,fromLimb))*glare;",
            "    }",
            "    color=mix(color,clamp(color+glow*(halo*(1.0+0.72*glare)+streak),0.0,1.0),transmission);",
            "    float scattered=dot(color,vec3(0.2126,0.7152,0.0722));",
            "    vec3 filteredSky=mix(color,scattered*vec3(1.0,0.91,0.70),smoothstep(0.12,0.65,haze));",
            "    float coreTransmission=mix(transmission,1.0,1.0-smoothstep(0.18,0.72,haze));",
            "    color=mix(color,mix(filteredSky,disc,coreTransmission),core*sunGate);",
            "  }",
            "  float moonGate=smoothstep(-0.55,0.35,uMoonAltitude);",
            "  float day=smoothstep(-2.0,13.0,uSunAltitude);",
            "  float phase=clamp(uMoonIllum,0.0,1.0);",
            "  moonGate*=mix(smoothstep(0.002,0.006,phase),smoothstep(0.006,0.035,phase),day);",
            "  if(moonGate>0.0){",
            "    float lowMoon=1.0-smoothstep(1.0,19.0,uMoonAltitude);",
            "    float transmission=celestialExtinction(haze,lowMoon)*moonGate;",
            "    vec2 q=(p-uMoonPos)*vec2(aspect,1.0)*(594.0/15.0);",
            "    float r=length(q);",
            "    vec3 glow=mix(vec3(0.44,0.60,0.83),vec3(0.90,0.61,0.39),lowMoon);",
            "    color+=glow*(0.048+0.028*haze)*transmission*exp(-15.0*r/(22.0+20.0*haze))",
            "        *smoothstep(0.0,0.45,phase)*(1.0-day);",
            "    if(r<1.02){",
            "      float z=sqrt(max(0.0,1.0-r*r));",
            "      float face=2.0*phase-1.0;",
            "      vec2 lightDirection=vec2(cos(uMoonRotation),sin(uMoonRotation));",
            // The wallpaper's projected transit arcs are not a compass panorama.
            // Align the visible limb to the projected Sun when both bodies share the frame.
            "      vec2 sunward=(uSunPos-uMoonPos)*vec2(aspect,1.0);",
            "      if(sunGate>0.0 && dot(sunward,sunward)>0.000001) lightDirection=normalize(sunward);",
            "      float side=dot(q,lightDirection);",
            "      float incident=side*sqrt(max(0.0,1.0-face*face))+z*face;",
            "      float lit=smoothstep(-0.035,0.035,incident);",
            "      float light=0.020+lit*(0.57+0.37*pow(max(0.0,incident),0.58));",
            "      vec3 disc=mix(vec3(0.94,0.96,1.0),vec3(1.0,0.74,0.49),lowMoon*0.86);",
            "      float albedo=texture2D(uMoonSurface,clamp(q*0.46+0.5,0.0,1.0)).r;",
            "      float textureLight=mix(0.73,0.43+0.70*albedo,uMoonSurfaceReady);",
            "      vec3 lunar=disc*light*(0.72+0.28*z)*textureLight;",
            "      vec3 daylightMoon=mix(color,vec3(0.89,0.94,0.98),lit*(0.22+0.27*textureLight));",
            "      float skyBrightness=smoothstep(-8.0,2.0,uSunAltitude);",
            "      color=mix(color,mix(lunar,daylightMoon,skyBrightness),",
            "          (1.0-smoothstep(0.95,1.02,r))*transmission);",
            "    }",
            "  }",
            "  return color;",
            "}",
            "void main(){",
            "  vec2 p=vec2(vUv.x,1.0-vUv.y);",
            "  float aspect=uResolution.x/max(1.0,uResolution.y);",
            "  float vertical=1.0-p.y;",
            "  vec3 sky=mix(uHorizon,uMid,smoothstep(0.18,0.66,vertical));",
            "  sky=mix(sky,uTop,smoothstep(0.42,1.0,vertical));",
            "",
            "  float horizon=smoothstep(0.47,0.98,p.y);",
            "  float deepHorizon=smoothstep(0.67,1.0,p.y);",
            "  float haze=(uFog*0.40+uHaze*0.25+(1.0-uVisibility)*0.085)*horizon;",
            "  vec3 neutralHaze=mix(vec3(0.52,0.59,0.65),vec3(0.46,0.53,0.59),1.0-uVisibility);",
            "  sky=mix(sky,neutralHaze,clamp(haze,0.0,0.43));",
            "",
            "  float warmAir=max(0.0,uThermal);",
            "  float coldAir=max(0.0,-uThermal);",
            "  sky=mix(sky,vec3(0.76,0.64,0.50),deepHorizon*warmAir*0.030*(1.0-uFog));",
            "  sky=mix(sky,vec3(0.50,0.63,0.77),horizon*coldAir*0.022*(1.0-uHaze));",
            "",
            "  float astronomicalNight=1.0-smoothstep(-18.0,-8.0,uSunAltitude);",
            "  float twilight=smoothstep(-15.0,-2.0,uSunAltitude)*(1.0-smoothstep(2.0,16.0,uSunAltitude));",
            "  float azDistance=abs(p.x-uSunPos.x);",
            "  float twilightBand=exp(-abs(p.y-0.52)*6.2-azDistance*7.0)*twilight;",
            "  sky+=vec3(0.022,0.044,0.074)*horizon*astronomicalNight*(1.0-uHaze*0.55)*0.34;",
            "  sky+=vec3(0.20,0.082,0.025)*twilightBand*mix(0.24,0.78,uVisibility)*(1.0-uFog*0.75);",
            "  if(uWallpaperCelestial>0.5){",
            "    float horizonWarmth=smoothstep(-10.0,-2.0,uSunAltitude)*(1.0-smoothstep(1.0,13.0,uSunAltitude));",
            "    horizonWarmth*=1.0-smoothstep(0.20,0.92,uFog);",
            "    float skyHeight=max(0.0,0.50-p.y);",
            "    float across=exp(-azDistance*1.9);",
            "    float redBand=exp(-skyHeight*6.0)*horizonWarmth*(0.38+0.62*across);",
            "    float amberBand=exp(-skyHeight*20.0)*horizonWarmth*across;",
            "    sky=mix(sky,vec3(0.90,0.29,0.29),redBand*0.94);",
            "    sky=mix(sky,vec3(1.0,0.56,0.26),amberBand*0.70);",
            "    float clearDay=smoothstep(0.0,14.0,uSunAltitude)*(1.0-smoothstep(0.06,0.42,max(uHaze,max(uFog,1.0-uVisibility))));",
            "    sky*=mix(vec3(1.0),vec3(0.91,1.01,1.07),clearDay);",
            "    gl_FragColor=vec4(clamp(wallpaperCelestial(sky,p,aspect),0.0,1.0),1.0);",
            "    return;",
            "  }",
            "  vec3 color=sky;",
            "",
            "  float sunVis=clamp(uSunVis,0.0,1.0);",
            "  vec2 sp=(p-uSunPos)*vec2(aspect,1.0);",
            "  float sd=length(sp);",
            "  float lowSun=1.0-smoothstep(2.0,19.0,uSunAltitude);",
            "  float nearHorizon=1.0-smoothstep(-1.5,8.0,uSunAltitude);",
            "  vec3 sunDiscColor=mix(vec3(1.0,0.94,0.67),vec3(1.0,0.56,0.20),lowSun*0.86);",
            "  vec3 sunGlowColor=mix(vec3(1.0,0.72,0.30),vec3(1.0,0.40,0.12),lowSun*0.78);",
            "  float extinction=1.0-clamp(uFog*0.32+uHaze*0.24+(1.0-uVisibility)*0.16,0.0,0.58);",
            "  float sunGlow=exp(-sd*9.0)*sunVis*extinction;",
            "  float sunWideGlow=exp(-sd*3.4)*sunVis*(0.035+nearHorizon*0.095)*extinction;",
            "  float aureole=exp(-sd*1.5)*sunVis*nearHorizon*deepHorizon*0.030*extinction;",
            "  float sunDisc=1.0-smoothstep(0.017,0.022,sd);",
            "  float sunLimb=1.0-smoothstep(0.013,0.019,sd);",
            "  color+=sunGlowColor*sunGlow*0.73;",
            "  color+=sunGlowColor*sunWideGlow;",
            "  color+=vec3(1.0,0.42,0.12)*aureole;",
            "  color=mix(color,sunDiscColor*(0.94+0.06*sunLimb),sunDisc*sunVis*extinction*smoothstep(-0.85,-0.18,uSunAltitude));",
            "",
            "  float moonVis=clamp(uMoonVis,0.0,1.0)*smoothstep(-0.55,0.35,uMoonAltitude);",
            "  vec2 mp=(p-uMoonPos)*vec2(aspect,1.0);",
            "  float md=length(mp);",
            "  float moonRadius=0.023;",
            "  vec2 q=mp/moonRadius;",
            "  float q2=dot(q,q);",
            "  float twilightDark=1.0-smoothstep(-4.0,3.0,uSunAltitude);",
            "  float warmMoon=1.0-smoothstep(5.0,24.0,uMoonAltitude);",
            "  vec3 moonBase=mix(vec3(0.89,0.93,0.99),vec3(0.97,0.83,0.66),warmMoon*0.34);",
            "  if(q2<1.0 && moonVis>0.0001){",
            "    float z=sqrt(max(0.0,1.0-q2));",
            "    float side=dot(q,vec2(cos(uMoonRotation),sin(uMoonRotation)));",
            "    float face=2.0*clamp(uMoonIllum,0.0,1.0)-1.0;",
            "    float incident=side*sqrt(max(0.0,1.0-face*face))+z*face;",
            "    float lit=smoothstep(-0.022,0.022,incident);",
            "    float earthshine=(0.004+0.022*astronomicalNight)*(1.0-uMoonIllum*0.58);",
            "    float phaseLight=earthshine+lit*(0.40+0.42*pow(max(0.0,incident),0.58));",
            "    float limb=1.0-smoothstep(0.90,1.0,sqrt(q2));",
            "    float limbShade=0.73+0.27*z;",
            "    vec2 surfaceUv=clamp(q*0.5+0.5,0.0,1.0);",
            "    float albedo=texture2D(uMoonSurface,surfaceUv).r;",
            "    float surface=mix(0.66,mix(0.19,0.96,albedo*albedo),uMoonSurfaceReady);",
            "    vec3 moonColor=moonBase*phaseLight*limbShade*surface;",
            "    float nightDisk=twilightDark*smoothstep(0.006,0.035,uMoonIllum);",
            "    float dayMoon=smoothstep(-2.0,13.0,uSunAltitude);",
            "    vec3 sunlitMoon=color+(vec3(0.95,0.98,1.0)-color)*(0.33+0.59*surface);",
            "    vec3 apparentMoon=mix(moonColor,sunlitMoon,dayMoon);",
            "    color=mix(color,apparentMoon,moonVis*limb*max(lit,nightDisk*0.88));",
            "  }",
            "  float haloStrength=moonVis*(0.024+uMoonIllum*0.16)*mix(0.26,1.0,twilightDark)*(1.0-uFog*0.38);",
            "  float halo=exp(-md*7.5)*haloStrength+exp(-md*3.0)*haloStrength*0.19;",
            "  color+=vec3(0.30,0.40,0.58)*halo;",
            "  gl_FragColor=vec4(clamp(color,0.0,1.0),1.0);",
            "}"
    );

    private final FloatBuffer quadBuffer;
    private int program;
    private int moonSurface;
    private int uMoonSurface;
    private int uMoonSurfaceReady;
    private int width = 1;
    private int height = 1;
    private int aPosition;
    private int uResolution;
    private int uTop;
    private int uMid;
    private int uHorizon;
    private int uSunPos;
    private int uSunVis;
    private int uSunAltitude;
    private int uMoonPos;
    private int uMoonVis;
    private int uMoonIllum;
    private int uMoonRotation;
    private int uMoonAltitude;
    private int uFog;
    private int uHaze;
    private int uVisibility;
    private int uThermal;
    private int uWallpaperCelestial;
    private boolean wallpaperCelestial;

    @Nullable
    private volatile GlSceneSnapshot snapshot;

    public HeroGlSkyCelestialRenderer() {
        ByteBuffer bytes = ByteBuffer.allocateDirect(QUAD.length * 4).order(ByteOrder.nativeOrder());
        quadBuffer = bytes.asFloatBuffer();
        quadBuffer.put(QUAD).position(0);
    }

    public void setSnapshot(@Nullable GlSceneSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    void setWallpaperCelestial(boolean enabled) {
        wallpaperCelestial = enabled;
    }

    public void onSurfaceCreated() {
        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        moonSurface = loadMoonSurface();
        uMoonSurface = uniform("uMoonSurface");
        uMoonSurfaceReady = uniform("uMoonSurfaceReady");
        aPosition = GLES20.glGetAttribLocation(program, "aPosition");
        uResolution = uniform("uResolution");
        uTop = uniform("uTop");
        uMid = uniform("uMid");
        uHorizon = uniform("uHorizon");
        uSunPos = uniform("uSunPos");
        uSunVis = uniform("uSunVis");
        uSunAltitude = uniform("uSunAltitude");
        uMoonPos = uniform("uMoonPos");
        uMoonVis = uniform("uMoonVis");
        uMoonIllum = uniform("uMoonIllum");
        uMoonRotation = uniform("uMoonRotation");
        uMoonAltitude = uniform("uMoonAltitude");
        uFog = uniform("uFog");
        uHaze = uniform("uHaze");
        uVisibility = uniform("uVisibility");
        uThermal = uniform("uThermal");
        uWallpaperCelestial = uniform("uWallpaperCelestial");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
    }

    public void onSurfaceChanged(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        GLES20.glViewport(0, 0, this.width, this.height);
    }

    public void drawFrame() {
        GLES20.glClearColor(0.02f, 0.04f, 0.08f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        GlSceneSnapshot state = snapshot;
        if (program == 0 || state == null) return;

        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, moonSurface);
        GLES20.glUniform1i(uMoonSurface, 0);
        GLES20.glUniform1f(uMoonSurfaceReady, moonSurface != 0 ? 1f : 0f);
        GLES20.glUniform2f(uResolution, width, height);
        GLES20.glUniform3f(uTop, state.topR, state.topG, state.topB);
        GLES20.glUniform3f(uMid, state.midR, state.midG, state.midB);
        GLES20.glUniform3f(uHorizon, state.horizonR, state.horizonG, state.horizonB);
        GLES20.glUniform2f(uSunPos, state.sunX, state.sunY);
        GLES20.glUniform1f(uSunVis, state.sunVisibility);
        GLES20.glUniform1f(uSunAltitude, state.sunAltitude);
        GLES20.glUniform2f(uMoonPos, state.moonX, state.moonY);
        GLES20.glUniform1f(uMoonVis, state.moonVisibility);
        GLES20.glUniform1f(uMoonIllum, state.moonIllumination);
        GLES20.glUniform1f(uMoonRotation, state.moonLightRotationRadians);
        GLES20.glUniform1f(uMoonAltitude, state.moonAltitude);
        GLES20.glUniform1f(uFog, state.fogIntensity);
        GLES20.glUniform1f(uHaze, state.airHazeIntensity);
        GLES20.glUniform1f(uVisibility, state.visibilityFactor);
        GLES20.glUniform1f(uThermal, state.thermalBias);
        GLES20.glUniform1f(uWallpaperCelestial, wallpaperCelestial ? 1f : 0f);

        quadBuffer.position(0);
        GLES20.glEnableVertexAttribArray(aPosition);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quadBuffer);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPosition);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
    }

    public void release() {
        if (moonSurface != 0) {
            GLES20.glDeleteTextures(1, new int[]{moonSurface}, 0);
            moonSurface = 0;
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
    }

    private static int loadMoonSurface() {
        Bitmap bitmap = BitmapFactory.decodeResource(
                LiveWeatherApplication.appContext().getResources(), R.drawable.lunar_nearside);
        if (bitmap == null) return 0;
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        bitmap.recycle();
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        return ids[0];
    }

    private int uniform(@NonNull String name) {
        return GLES20.glGetUniformLocation(program, name);
    }

    private static int createProgram(String vertexSource, String fragmentSource) {
        int vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource);
        int fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource);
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
            throw new IllegalStateException("OpenGL sky/celestial program link failed: " + log);
        }
        return result;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("OpenGL sky/celestial shader compile failed: " + log);
        }
        return shader;
    }
}
