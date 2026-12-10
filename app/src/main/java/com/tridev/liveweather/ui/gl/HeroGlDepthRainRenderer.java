package com.tridev.liveweather.ui.gl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Shared depth-aware rain, wet-glass and lower-world impact pass for Hero and Wallpaper.
 *
 * Device-video correction: top-origin scene coordinates mean increasing Y is downward.
 * Rain phase therefore advances with -time so the visible droplets travel with gravity.
 * Streaks are intentionally short, translucent and depth-weighted rather than bright
 * white lines laid over the scene. R9 consumes the centralized coherent visual wind
 * sample shared by snowfall, atmosphere, scenery, storms and clouds.
 */
public final class HeroGlDepthRainRenderer {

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
            "uniform float uWallpaper;",
            "uniform float uSunAltitude;",
            "uniform float uRain;",
            "uniform float uDrizzle;",
            "uniform float uStorm;",
            "uniform float uWindDir;",
            "uniform float uFallScale;",
            "uniform float uLeanScale;",
            "uniform float uVisibility;",
            "uniform float uSceneLight;",
            "uniform float uDetail;",
            "float rnd(vec2 cell,float seed){",
            "  vec3 v=fract(vec3(cell.x,cell.y,cell.x+cell.y)*vec3(0.1031,0.1137,0.1379)+seed);",
            "  v+=dot(v,v.yzx+19.19);",
            "  return fract((v.x+v.y)*v.z);",
            "}",
            "float rainBand(vec2 p,vec2 grid,float speed,float pixels,float trail,float lean,float seed,float density){",
            "  // Advect cell IDs with the drops so their shape and brightness stay fixed in flight.",
            "  vec2 q=vec2(p.x-p.y*lean,p.y-uTime*speed)*grid;",
            "  q.y+=rnd(vec2(floor(q.x),0.0),seed+0.49)*0.92;",
            "  vec2 cell=floor(q);",
            "  vec2 f=fract(q);",
            "  float x=rnd(cell,seed);",
            "  float y=rnd(cell,seed+0.31);",
            "  float rank=rnd(cell,seed+0.67);",
            "  float center=0.15+x*0.70;",
            "  float halfWidth=pixels*grid.x/max(1.0,uResolution.x);",
            "  float lens=abs(f.x-center);",
            "  float width=1.0-smoothstep(halfWidth*0.24,halfWidth,lens);",
            "  float head=0.78+y*0.17;",
            "  float tail=head-trail*(0.63+y*0.37);",
            "  float streak=smoothstep(tail,tail+0.11,f.y)*(1.0-smoothstep(head-0.07,head,f.y));",
            "  return width*streak*step(rank,density)*mix(0.62,1.0,y);",
            "}",
            "float groundSplash(vec2 p,float amount){",
            "  vec2 q=p*vec2(20.0,18.0);",
            "  vec2 cell=floor(q);",
            "  float a=rnd(cell,0.14);",
            "  float b=rnd(cell,0.67);",
            "  float life=fract(uTime*(1.5+a*1.0)+b);",
            "  vec2 d=(fract(q)-vec2(0.22+a*0.56,0.29+b*0.42))*vec2(1.0,1.7);",
            "  float radius=life*(0.14+0.14*amount);",
            "  float ripple=1.0-smoothstep(0.015,0.048,abs(length(d)-radius));",
            "  float impact=(1.0-smoothstep(0.02,0.095,length(d+vec2(0.0,life*0.44))))*(1.0-smoothstep(0.12,0.36,life));",
            "  return max(ripple*0.53,impact)*pow(1.0-life,1.7)*step(a,0.20+amount*0.63);",
            "}",
            "float glassWater(vec2 p,float wet){",
            "  vec2 cell=floor(p*vec2(13.0,17.0));",
            "  float rank=rnd(cell,1.83);",
            "  vec2 center=vec2(0.25+0.50*rnd(cell,2.42),0.25+0.50*rnd(cell,3.11));",
            "  vec2 bead=(fract(p*vec2(13.0,17.0))-center)*vec2(1.0,1.25);",
            "  float size=mix(0.042,0.096,rnd(cell,4.18))*mix(0.87,1.15,wet);",
            "  float speck=(1.0-smoothstep(size*0.54,size,length(bead)))*step(rank,mix(0.24,0.50,wet));",
            "  float runners=0.0;",
            "  for(int i=0;i<7;i++){",
            "    float lane=float(i);",
            "    if(i>=4 && wet<0.45) continue;",
            "    float seed=rnd(vec2(lane,2.0),3.1);",
            "    float t=fract(uTime/(6.4+seed*3.0)+seed);",
            "    float head=-0.05+0.87*t+0.44*t*t;",
            "    float x=(lane+0.55)/7.0+0.022*sin(seed*8.0)+0.008*sin(22.0*p.y+seed*8.0);",
            "    float dy=head-p.y;",
            "    float radius=mix(0.009,0.016,seed)*mix(0.90,1.15,wet);",
            "    float distance=length(vec2((p.x-x)/radius,dy/(radius*0.91)));",
            "    float rim=(1.0-smoothstep(0.72,1.0,distance))*(0.20+0.80*smoothstep(0.36,0.76,distance));",
            "    float tail=(1.0-smoothstep(0.001,0.004,abs(p.x-x)))*smoothstep(0.004,0.018,dy)",
            "      *(1.0-smoothstep(0.019,mix(0.080,0.143,wet),dy));",
            "    runners=max(runners,rim*0.43+tail*0.15);",
            "  }",
            "  return max(speck*0.22,runners);",
            "}",
            "void main(){",
            "  float rain=clamp(uRain,0.0,1.0);",
            "  float drizzle=clamp(uDrizzle,0.0,1.0);",
            "  float wet=max(rain,drizzle*0.68);",
            "  if(wet<0.004){gl_FragColor=vec4(0.0);return;}",
            "  vec2 p=vec2(vUv.x,1.0-vUv.y);",
            "  float lean=sin(uWindDir)*uLeanScale;",
            "  float fall=uFallScale;",
            "  float night=uWallpaper*(1.0-smoothstep(-12.0,-3.0,uSunAltitude));",
            "  lean=mix(lean,clamp(lean+0.10,-0.30,0.30),night);",
            "  float rainGate=smoothstep(0.008,0.33,rain);",
            "  float fineGate=smoothstep(0.006,0.31,drizzle)*(1.0-0.7*rainGate);",
            "  float nearDrop=rainBand(p,vec2(15.0,9.0),0.98*fall,1.42,0.76,lean,0.43,0.18+rain*0.44);",
            "  float mid=rainBand(p+vec2(0.27,0.37),vec2(27.0,16.0),0.64*fall,1.08,0.78,lean*0.82,0.77,0.34+rain*0.49);",
            "  float farDrop=rainBand(p+vec2(0.11,0.13),vec2(41.0,26.0),0.39*fall,0.75,0.71,lean*0.66,0.29,0.41+rain*0.53);",
            "  float fine=rainBand(p+vec2(0.38,0.51),vec2(41.0,33.0),0.35*fall,0.92,0.64,lean*0.74,0.19,0.37+drizzle*0.56);",
            "  float streak=(nearDrop*(0.26+rain*0.18)+mid*(0.41+rain*0.15)+farDrop*0.27)*rainGate+fine*fineGate*0.50;",
            "  streak*=mix(1.0,0.48,night);",
            "  float curtain=texture2D(uNoise,p*vec2(0.90,0.26)+vec2(-lean*0.18,-0.014)*uTime).r;",
            "  float stormCurtain=mix(0.46,0.82,smoothstep(0.24,0.74,curtain));",
            "  streak*=mix(1.0,stormCurtain,smoothstep(0.30,0.90,uStorm));",
            "  float depth=smoothstep(0.57,0.97,p.y);",
            "  float groundMask=depth*(1.0-smoothstep(0.15,0.54,abs(p.x-0.54)));",
            "  float splash=groundSplash(p,wet)*groundMask*smoothstep(0.08,0.54,wet)*mix(0.59,1.0,uDetail);",
            "  float bright=mix(0.78,0.98,clamp(uSceneLight,0.0,1.0));",
            "  float spray=texture2D(uNoise,p*vec2(0.78,0.37)+vec2(-lean,-0.025)*uTime).r;",
            "  float veil=(0.019+spray*0.029)*smoothstep(0.37,0.95,rain)*mix(1.0,0.64,uVisibility);",
            "  float alpha=clamp(streak+splash*0.44*(1.0-uWallpaper),0.0,0.73);",
            "  vec3 mist=vec3(0.46,0.52,0.58);",
            "  vec3 water=vec3(bright)*mix(vec3(0.96,0.98,1.0),vec3(0.83,0.92,1.0),uStorm*0.25);",
            "  float glassGate=smoothstep(0.015,0.16,wet)*(1.0-uWallpaper);",
            "  float film=(0.020+0.029*wet)*glassGate;",
            "  float droplets=glassGate>0.001?glassWater(p,wet)*glassGate:0.0;",
            "  float opacity=max(0.001,alpha+veil+film+droplets);",
            "  vec3 color=(mist*(veil+film)+water*alpha+vec3(0.80,0.88,0.94)*droplets)/opacity;",
            "  gl_FragColor=vec4(color,clamp(opacity,0.0,0.82));",
            "}");

    private final FloatBuffer quad;
    private int program;
    private int noiseTexture;
    private int aPosition;
    private int uNoise;
    private int uResolution;
    private int uTime;
    private int uWallpaper;
    private int uSunAltitude;
    private boolean wallpaperMotion;
    private int uRain;
    private int uDrizzle;
    private int uStorm;
    private int uWindDir;
    private int uFallScale;
    private int uLeanScale;
    private int uVisibility;
    private int uSceneLight;
    private int uDetail;
    private int width = 1;
    private int height = 1;
    private volatile float detailScale = 1f;
    @Nullable private volatile GlSceneSnapshot snapshot;

    public HeroGlDepthRainRenderer() {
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

    void setWallpaperMotion(boolean enabled) {
        wallpaperMotion = enabled;
    }

    public void onSurfaceCreated() {
        program = createProgram(VS, FS);
        noiseTexture = GlDeterministicTextureFactory.createCloudNoiseTexture();
        aPosition = GLES20.glGetAttribLocation(program, "aPosition");
        uNoise = u("uNoise");
        uResolution = u("uResolution");
        uTime = u("uTime");
        uWallpaper = u("uWallpaper");
        uSunAltitude = u("uSunAltitude");
        uRain = u("uRain");
        uDrizzle = u("uDrizzle");
        uStorm = u("uStorm");
        uWindDir = u("uWindDir");
        uFallScale = u("uFallScale");
        uLeanScale = u("uLeanScale");
        uVisibility = u("uVisibility");
        uSceneLight = u("uSceneLight");
        uDetail = u("uDetail");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
    }

    public void onSurfaceChanged(int width, int height) {
        this.width = Math.max(1, width);
        this.height = Math.max(1, height);
        GLES20.glViewport(0, 0, this.width, this.height);
    }

    public void drawFrame() {
        GlSceneSnapshot state = snapshot;
        if (program == 0 || noiseTexture == 0 || state == null
                || (state.rainIntensity <= 0.003f && state.drizzleIntensity <= 0.003f)) {
            return;
        }

        float renderSeconds = UnifiedWindController.sharedMonotonicSeconds();
        float fallScale = PrecipitationDynamicsPolicy.fallSpeedScale(
                state.rainIntensity, state.drizzleIntensity, state.windStrength);
        float leanScale = PrecipitationDynamicsPolicy.leanScale(
                state.windStrength, state.stormIntensity);

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, noiseTexture);
        GLES20.glUniform1i(uNoise, 0);
        GLES20.glUniform2f(uResolution, width, height);
        GLES20.glUniform1f(uWallpaper, wallpaperMotion ? 1f : 0f);
        GLES20.glUniform1f(uSunAltitude, state.sunAltitude);
        GLES20.glUniform1f(uTime, renderSeconds);
        GLES20.glUniform1f(uRain, state.rainIntensity);
        GLES20.glUniform1f(uDrizzle, state.drizzleIntensity);
        GLES20.glUniform1f(uStorm, state.stormIntensity);
        GLES20.glUniform1f(uWindDir, state.windDirectionRadians);
        GLES20.glUniform1f(uFallScale, fallScale);
        GLES20.glUniform1f(uLeanScale, leanScale);
        GLES20.glUniform1f(uVisibility, state.visibilityFactor);
        GLES20.glUniform1f(uSceneLight, state.sceneLight);
        GLES20.glUniform1f(uDetail, detailScale);

        quad.position(0);
        GLES20.glEnableVertexAttribArray(aPosition);
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPosition);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    public void release() {
        if (noiseTexture != 0) {
            int[] ids = {noiseTexture};
            GLES20.glDeleteTextures(1, ids, 0);
            noiseTexture = 0;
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
            throw new IllegalStateException("Depth rain program link failed: " + log);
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
            throw new IllegalStateException("Depth rain shader compile failed: " + log);
        }
        return shader;
    }
}
