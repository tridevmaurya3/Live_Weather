package com.tridev.liveweather.ui.gl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Shared storm/lightning pass with truth-gated electrical activity and cinematic exposure.
 * Fog/low visibility diffuse the flash through the cloud volume while clear air preserves
 * a sharper bolt. Electrical display options never alter the underlying storm truth.
 */
public final class HeroGlPortableStormRenderer {

    private static final float[] QUAD={-1f,-1f,1f,-1f,-1f,1f,1f,1f};

    private static final String VS=String.join("\n","attribute vec2 aPosition;","varying vec2 vUv;","void main(){vUv=aPosition*0.5+0.5;gl_Position=vec4(aPosition,0.0,1.0);}");

    private static final String FS=String.join("\n",
            "#ifdef GL_FRAGMENT_PRECISION_HIGH","precision highp float;","#else","precision mediump float;","#endif",
            "varying vec2 vUv;uniform sampler2D uNoise;uniform vec2 uResolution;uniform float uTime;uniform float uStorm;uniform float uCloudDensity;uniform float uCloudCeiling;uniform float uCloudNear;uniform float uRain;uniform float uFog;uniform float uVisibility;uniform float uWind;uniform float uWindDir;uniform float uSceneLight;uniform float uElectricalEnabled;uniform float uDetail;",
            "float pick(float key,float salt){",
            "  return fract(sin(key*17.13+salt*43.71)*3512.37);",
            "}",
            "float channel(vec2 p,vec2 origin,float height,float drift,float key,float width,float roughness){",
            "  float t=(p.y-origin.y)/height;",
            "  if(t<0.0||t>1.0)return 0.0;",
            "  float segment=t*13.0;",
            "  float n=floor(segment);",
            "  float a=(pick(key,n+0.71)-0.5)*smoothstep(0.0,3.0,n);",
            "  float b=(pick(key,n+1.71)-0.5)*smoothstep(0.0,3.0,n+1.0);",
            "  float x=origin.x+drift*t+mix(a,b,fract(segment))*roughness;",
            "  float d=abs(p.x-x)*uResolution.x;",
            "  return (1.0-smoothstep(width*0.37,width+0.70,d))*(1.0-t*t*0.46);",
            "}",
            "void main(){",
            "  vec2 p=vec2(vUv.x,1.0-vUv.y);",
            "  float storm=clamp(uStorm,0.0,1.0);",
            "  float cycle=mix(16.8,7.9,smoothstep(0.20,0.98,storm));",
            "  float eventId=floor(uTime/cycle);",
            "  float phase=mod(uTime,cycle);",
            "  float elapsed=phase-mix(1.7,3.8,pick(eventId,0.62));",
            "  if(uElectricalEnabled<0.5||elapsed<0.0||elapsed>0.48){",
            "    gl_FragColor=vec4(0.0);return;",
            "  }",
            "  float pulse=exp(-elapsed*15.5);",
            "  if(elapsed>0.18)pulse+=0.34*exp(-(elapsed-0.18)*23.0);",
            "  float anchor=mix(0.23,0.77,pick(eventId,1.42));",
            "  float endY=mix(0.34,0.60,pick(eventId,0.87));",
            "  float drift=mix(-0.12,0.12,pick(eventId,1.02));",
            "  vec2 origin=vec2(anchor,0.11);",
            "  float width=mix(0.72,1.72,storm)*uResolution.x/360.0;",
            "  float bolt=channel(p,origin,endY-origin.y,drift,eventId+1.6,width,0.066);",
            "  float junction=5.0/13.0;",
            "  vec2 forkOrigin=origin+vec2(drift*junction+(pick(eventId+1.6,5.71)-0.5)*0.066,(endY-origin.y)*junction);",
            "  if(uDetail>0.62){",
            "    float branch=drift<0.0?0.13:-0.13;",
            "    bolt=max(bolt,channel(p,forkOrigin,(endY-origin.y)*0.49,branch,eventId+4.3,width*0.62,0.044)*0.65);",
            "  }",
            "  float diffusion=clamp(uFog*0.65+(1.0-uVisibility)*0.43+uRain*0.14,0.0,1.0);",
            "  float overcast=clamp(uCloudCeiling*0.64+uCloudNear*0.23+uCloudDensity*0.13,0.0,1.0);",
            "  vec2 air=p*vec2(0.69,1.03)+vec2(sin(uWindDir),cos(uWindDir))*uTime*uWind*0.005;",
            "  float textureLight=smoothstep(0.25,0.74,texture2D(uNoise,air).r);",
            "  float distance=length((p-vec2(anchor,0.23))*vec2(uResolution.x/uResolution.y,1.0));",
            "  float cloudFlash=exp(-distance*mix(11.0,5.2,diffusion))*(1.0-smoothstep(0.35,0.63,p.y));",
            "  cloudFlash*=mix(0.42,1.0,textureLight)*mix(0.56,1.0,overcast);",
            "  bolt*=pulse*storm*(1.0-diffusion*0.68)*smoothstep(0.13,0.26,p.y);",
            "  float spill=(1.0-smoothstep(0.20,0.65,p.y))*exp(-distance*2.8);",
            "  float glow=(cloudFlash*0.52+spill*0.16)*pulse*storm*(1.10-uSceneLight*0.28);",
            "  gl_FragColor=vec4(mix(vec3(0.70,0.79,0.94),vec3(0.95,0.97,1.0),clamp(bolt,0.0,1.0)),clamp(bolt+glow,0.0,0.89));",
            "}");

    private final FloatBuffer quad;
    private int program,noiseTexture,width=1,height=1,aPosition,uNoise,uResolution,uTime,uStorm,uCloudDensity,uCloudCeiling,uCloudNear,uRain,uFog,uVisibility,uWind,uWindDir,uSceneLight,uElectricalEnabled,uDetail;
    private long startNanos;private boolean electricalEnabled=true;private volatile float detailScale=1f;@Nullable private volatile GlSceneSnapshot snapshot;
    public HeroGlPortableStormRenderer(){ByteBuffer b=ByteBuffer.allocateDirect(QUAD.length*4).order(ByteOrder.nativeOrder());quad=b.asFloatBuffer();quad.put(QUAD).position(0);}public void setSnapshot(@Nullable GlSceneSnapshot value){snapshot=value;}public void setElectricalEnabled(boolean enabled){electricalEnabled=enabled;}public void setDetailScale(float value){detailScale=clamp(value,0.5f,1f);}
    public void onSurfaceCreated(){program=createProgram(VS,FS);noiseTexture=GlDeterministicTextureFactory.createCloudNoiseTexture();aPosition=GLES20.glGetAttribLocation(program,"aPosition");uNoise=u("uNoise");uResolution=u("uResolution");uTime=u("uTime");uStorm=u("uStorm");uCloudDensity=u("uCloudDensity");uCloudCeiling=u("uCloudCeiling");uCloudNear=u("uCloudNear");uRain=u("uRain");uFog=u("uFog");uVisibility=u("uVisibility");uWind=u("uWind");uWindDir=u("uWindDir");uSceneLight=u("uSceneLight");uElectricalEnabled=u("uElectricalEnabled");uDetail=u("uDetail");startNanos=System.nanoTime();GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glDisable(GLES20.GL_CULL_FACE);}
    public void onSurfaceChanged(int w,int h){width=Math.max(1,w);height=Math.max(1,h);GLES20.glViewport(0,0,width,height);}
    public void drawFrame(){GlSceneSnapshot s=snapshot;if(program==0||noiseTexture==0||s==null||s.stormIntensity<0.02f)return;GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,noiseTexture);GLES20.glUniform1i(uNoise,0);GLES20.glUniform2f(uResolution,width,height);GLES20.glUniform1f(uTime,(System.nanoTime()-startNanos)/1_000_000_000f);GLES20.glUniform1f(uStorm,s.stormIntensity);GLES20.glUniform1f(uCloudDensity,s.cloudDensity);GLES20.glUniform1f(uCloudCeiling,s.cloudStormCeiling);GLES20.glUniform1f(uCloudNear,s.cloudNearLayer);GLES20.glUniform1f(uRain,s.rainIntensity);GLES20.glUniform1f(uFog,s.fogIntensity);GLES20.glUniform1f(uVisibility,s.visibilityFactor);GLES20.glUniform1f(uWind,s.windStrength);GLES20.glUniform1f(uWindDir,s.windDirectionRadians);GLES20.glUniform1f(uSceneLight,s.sceneLight);GLES20.glUniform1f(uElectricalEnabled,electricalEnabled?1f:0f);GLES20.glUniform1f(uDetail,detailScale);quad.position(0);GLES20.glEnableVertexAttribArray(aPosition);GLES20.glVertexAttribPointer(aPosition,2,GLES20.GL_FLOAT,false,0,quad);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(aPosition);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,0);GLES20.glDisable(GLES20.GL_BLEND);}
    public void release(){if(noiseTexture!=0){int[] ids={noiseTexture};GLES20.glDeleteTextures(1,ids,0);noiseTexture=0;}if(program!=0){GLES20.glDeleteProgram(program);program=0;}}
    private int u(@NonNull String name){return GLES20.glGetUniformLocation(program,name);}private static float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private static int createProgram(String vs,String fs){int v=compile(GLES20.GL_VERTEX_SHADER,vs),f=compile(GLES20.GL_FRAGMENT_SHADER,fs),p=GLES20.glCreateProgram();GLES20.glAttachShader(p,v);GLES20.glAttachShader(p,f);GLES20.glLinkProgram(p);int[] st=new int[1];GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,st,0);GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);if(st[0]==0){String log=GLES20.glGetProgramInfoLog(p);GLES20.glDeleteProgram(p);throw new IllegalStateException("OpenGL portable storm program link failed: "+log);}return p;}
    private static int compile(int type,String src){int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,src);GLES20.glCompileShader(s);int[] st=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,st,0);if(st[0]==0){String log=GLES20.glGetShaderInfoLog(s);GLES20.glDeleteShader(s);throw new IllegalStateException("OpenGL portable storm shader compile failed: "+log);}return s;}
}
