package com.tridev.liveweather.ui.gl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Depth-aware snowfall with unified wind turbulence, thermal tone and governor-controlled detail.
 * R9 consumes the centralized visual wind sample so snow shares the same gust phase as rain,
 * fog/haze, scenery, storms and clouds while preserving flake-scale local wobble.
 */
public final class HeroGlSnowRenderer {

    private static final float[] QUAD={-1f,-1f,1f,-1f,-1f,1f,1f,1f};
    private static final String VS=String.join("\n","attribute vec2 aPosition;","varying vec2 vUv;","void main(){vUv=aPosition*0.5+0.5;gl_Position=vec4(aPosition,0.0,1.0);}");
    private static final String FS=String.join("\n",
            "#ifdef GL_FRAGMENT_PRECISION_HIGH","precision highp float;","#else","precision mediump float;","#endif",
            "varying vec2 vUv;uniform sampler2D uNoise;uniform float uTime;uniform float uSnow;uniform float uHail;uniform float uGrains;uniform float uWind;uniform float uWindDir;uniform float uTurbulence;uniform float uSceneLight;uniform float uVisibility;uniform float uThermal;uniform float uDetail;",
            "float cellRnd(vec2 id, float seed) {",
            "  vec2 key=vec2(id.x+id.y*0.732, id.y-id.x*0.618);",
            "  return texture2D(uNoise, fract(key*0.137+vec2(seed*0.071,seed*0.113))).r;",
            "}",
            "float flake(vec2 p,float cols,float rows,float speed,float seed,float radius,float density,float drift,float wobble,float gust) {",
            "  vec2 q=p*vec2(cols,rows);",
            "  q.x-=uTime*drift;",
            "  q.y-=uTime*speed;",
            "  vec2 id=floor(q);",
            "  float x=cellRnd(id,seed);",
            "  float y=cellRnd(id,seed+13.7);",
            "  float h=cellRnd(id,seed+29.3);",
            "  vec2 center=vec2(0.14)+vec2(x,y)*0.72;",
            "  vec2 f=fract(q)-center;",
            "  f.x+=sin(uTime*(0.7+h)+y*6.28)*wobble+sin(uTime+h*9.0)*gust;",
            "  float size=radius*mix(0.50,1.25,h);",
            "  float soft=1.0-smoothstep(size*0.24,size,length(f*vec2(1.0,1.18)));",
            "  return soft*smoothstep(0.54-density*0.44,0.64-density*0.47,h);",
            "}",
            "float hailFall(vec2 p,vec2 cells,float speed,float seed,float radius,float density,float drift){",
            "  vec2 q=p*cells-uTime*vec2(drift,speed);",
            "  q.y+=fract(sin(floor(q.x)*33.37+seed)*1137.13)*0.94;",
            "  vec2 id=floor(q);",
            "  float a=cellRnd(id,seed), b=cellRnd(id,seed+18.1), c=cellRnd(id,seed+37.6);",
            "  vec2 d=fract(q)-vec2(a,b)*0.74-0.13;",
            "  float r=radius*mix(0.52,1.10,c);",
            "  float ice=1.0-smoothstep(r*0.45,r,length(vec2(d.x,d.y*0.88)));",
            "  return ice*smoothstep(0.62-density*0.45,0.72-density*0.46,c);",
            "}",
            "float hailImpact(vec2 p,float strength){",
            "  vec2 grid=p*vec2(18.0,28.0);",
            "  vec2 id=floor(grid);",
            "  float a=cellRnd(id,31.4), b=cellRnd(id,42.9);",
            "  float age=fract(uTime*(1.1+1.6*a)+b*6.4);",
            "  vec2 local=fract(grid)-vec2(0.15+a*0.7,0.68+b*0.2);",
            "  local-=vec2((b-0.5)*0.30*age,-sin(age*3.14159)*0.34);",
            "  float size=mix(0.052,0.104,strength);",
            "  float pellet=1.0-smoothstep(size*0.5,size,length(local));",
            "  return pellet*(1.0-age)*smoothstep(0.73,0.98,p.y)*smoothstep(0.44-strength*0.20,0.53,a);",
            "}",
            "void main(){vec2 p=vec2(vUv.x,1.0-vUv.y);float snow=clamp(uSnow,0.0,1.0);if(max(snow,max(uHail,uGrains))<0.004){gl_FragColor=vec4(0.0);return;}float detail=clamp(uDetail,0.5,1.0);float side=sin(uWindDir);float drift=side*(0.07+uWind*0.46);float gust=(0.002+uWind*0.010)*(0.60+0.70*uTurbulence);",
            " float far=flake(p+vec2(0.11,0.03),34.0,29.0,0.50+snow*0.22,2.9,0.082,0.24+snow*0.24,drift*0.52,0.035,gust*0.45);float mid=flake(p+vec2(0.29,0.13),23.0,19.0,0.70+snow*0.29,8.7,0.091,0.20+snow*0.34,drift*0.78,0.050,gust*0.72);float near=0.0;if(detail>0.62){near=flake(p+vec2(0.47,0.21),14.0,12.0,0.91+snow*0.42,15.4,0.115,0.15+snow*0.42,drift*1.10,0.070,gust);}",
            " float hailAlpha=0.0;if(uHail>0.004){float farIce=hailFall(p,vec2(30.0,24.0),6.4,26.4,0.089,0.38+uHail*0.46,drift);float nearIce=hailFall(p+vec2(0.24,0.13),vec2(16.0,14.0),5.5,35.2,0.109+uHail*0.043,0.34+uHail*0.43,drift*1.3);hailAlpha=(farIce*0.72+nearIce*0.88+hailImpact(p,uHail)*0.85)*sqrt(uHail);}float ice=hailAlpha;if(uGrains>0.004){ice+=flake(p,43.0,33.0,1.50,19.1,0.060,0.34+uGrains*0.42,drift,0.01,0.01)*uGrains*0.72;}float flakeAlpha=clamp((far*0.24+mid*0.48+near*0.76)*snow*(1.0-uGrains*0.75)+ice,0.0,0.88);float lowVis=1.0-uVisibility;float depthMist=smoothstep(0.56,1.0,p.y)*smoothstep(0.34,0.92,snow)*(0.012+snow*0.046)*(0.58+0.42*lowVis);float cold=max(0.0,-uThermal);vec3 flakeColor=mix(vec3(0.78,0.86,0.92),vec3(0.97,0.99,1.0),0.42+uSceneLight*0.42);flakeColor=mix(flakeColor,vec3(0.88,0.95,1.0),cold*0.16);float alpha=1.0-(1.0-flakeAlpha)*(1.0-depthMist);vec3 color=mix(vec3(0.70,0.79,0.86),flakeColor,flakeAlpha/max(alpha,0.001));color=mix(color,vec3(0.92,0.96,1.0),clamp(hailAlpha/max(alpha,0.001),0.0,1.0)*0.58);gl_FragColor=vec4(clamp(color,0.0,1.0),clamp(alpha,0.0,0.90));}");

    private final FloatBuffer quad;
    private int uHail, uGrains;
    private int program,noiseTexture,aPosition,uNoise,uTime,uSnow,uWind,uWindDir,uTurbulence,uSceneLight,uVisibility,uThermal,uDetail;
    private volatile float detailScale=1f;
    @Nullable private volatile GlSceneSnapshot snapshot;

    public HeroGlSnowRenderer(){ByteBuffer bytes=ByteBuffer.allocateDirect(QUAD.length*4).order(ByteOrder.nativeOrder());quad=bytes.asFloatBuffer();quad.put(QUAD).position(0);}
    public void setSnapshot(@Nullable GlSceneSnapshot value){snapshot=value;}
    public void setDetailScale(float value){detailScale=clamp(value,0.5f,1f);}

    public void onSurfaceCreated(){
        program=createProgram(VS,FS);
        noiseTexture=GlDeterministicTextureFactory.createCloudNoiseTexture();
        aPosition=GLES20.glGetAttribLocation(program,"aPosition");
        uHail=u("uHail"); uGrains=u("uGrains");
        uNoise=u("uNoise");uTime=u("uTime");uSnow=u("uSnow");uWind=u("uWind");uWindDir=u("uWindDir");uTurbulence=u("uTurbulence");uSceneLight=u("uSceneLight");uVisibility=u("uVisibility");uThermal=u("uThermal");uDetail=u("uDetail");
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glDisable(GLES20.GL_CULL_FACE);
    }

    public void onSurfaceChanged(int width,int height){GLES20.glViewport(0,0,Math.max(1,width),Math.max(1,height));}

    public void drawFrame(){
        GlSceneSnapshot s=snapshot;
        if(program==0||noiseTexture==0||s==null||Math.max(s.snowIntensity,Math.max(s.hailIntensity,s.snowGrainIntensity))<=0.003f)return;
        float renderSeconds=UnifiedWindController.sharedMonotonicSeconds();
        float turbulence=PrecipitationDynamicsPolicy.snowTurbulence(s.windStrength,s.stormIntensity,s.snowIntensity);
        GLES20.glEnable(GLES20.GL_BLEND);GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA,GLES20.GL_ONE_MINUS_SRC_ALPHA);GLES20.glUseProgram(program);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,noiseTexture);GLES20.glUniform1i(uNoise,0);
        GLES20.glUniform1f(uTime,renderSeconds);GLES20.glUniform1f(uSnow,s.snowIntensity);GLES20.glUniform1f(uWind,s.windStrength);GLES20.glUniform1f(uWindDir,s.windDirectionRadians);GLES20.glUniform1f(uTurbulence,turbulence);GLES20.glUniform1f(uSceneLight,s.sceneLight);GLES20.glUniform1f(uVisibility,s.visibilityFactor);GLES20.glUniform1f(uThermal,s.thermalBias);GLES20.glUniform1f(uDetail,detailScale);
        GLES20.glUniform1f(uHail,s.hailIntensity);
        GLES20.glUniform1f(uGrains,s.snowGrainIntensity);
        quad.position(0);GLES20.glEnableVertexAttribArray(aPosition);GLES20.glVertexAttribPointer(aPosition,2,GLES20.GL_FLOAT,false,0,quad);GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP,0,4);GLES20.glDisableVertexAttribArray(aPosition);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,0);GLES20.glDisable(GLES20.GL_BLEND);
    }

    public void release(){if(noiseTexture!=0){int[] ids={noiseTexture};GLES20.glDeleteTextures(1,ids,0);noiseTexture=0;}if(program!=0){GLES20.glDeleteProgram(program);program=0;}}
    private int u(@NonNull String name){return GLES20.glGetUniformLocation(program,name);}private static float clamp(float v,float min,float max){return Math.max(min,Math.min(max,v));}
    private static int createProgram(String vs,String fs){int v=compile(GLES20.GL_VERTEX_SHADER,vs),f=compile(GLES20.GL_FRAGMENT_SHADER,fs),p=GLES20.glCreateProgram();GLES20.glAttachShader(p,v);GLES20.glAttachShader(p,f);GLES20.glLinkProgram(p);int[] st=new int[1];GLES20.glGetProgramiv(p,GLES20.GL_LINK_STATUS,st,0);GLES20.glDeleteShader(v);GLES20.glDeleteShader(f);if(st[0]==0){String log=GLES20.glGetProgramInfoLog(p);GLES20.glDeleteProgram(p);throw new IllegalStateException("OpenGL snow program link failed: "+log);}return p;}
    private static int compile(int type,String src){int s=GLES20.glCreateShader(type);GLES20.glShaderSource(s,src);GLES20.glCompileShader(s);int[] st=new int[1];GLES20.glGetShaderiv(s,GLES20.GL_COMPILE_STATUS,st,0);if(st[0]==0){String log=GLES20.glGetShaderInfoLog(s);GLES20.glDeleteShader(s);throw new IllegalStateException("OpenGL snow shader compile failed: "+log);}return s;}
}
