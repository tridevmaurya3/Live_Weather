package com.tridev.liveweather.ui.gl;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import com.tridev.liveweather.LiveWeatherApplication;
import com.tridev.liveweather.R;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.tridev.liveweather.domain.scene.SceneryMode;
import com.tridev.liveweather.domain.scene.SceneryRuntimeState;
import com.tridev.liveweather.domain.scene.SceneryVariantRuntimeState;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Deterministic atmospheric world shared by app Hero and Live Wallpaper.
 *
 * Scenery S8 keeps the S7 weather/material truth intact while stabilizing secondary
 * procedural detail. High-frequency micro-detail now follows the shared performance
 * detail tier and uses softer continuous masks to reduce shimmer/moire on real devices.
 * R8.2 adds physical retained ground moisture and puddle reflections without changing
 * resolved weather truth or the frozen cloud layer.
 * Stage 15 applies the already-smoothed measured visibility as distance-dependent
 * atmospheric transmission inside this existing pass; no extra framebuffer or draw call.
 * Celestial-occlusion Stages 4-5 preserve atmospheric terrain transmission while making the
 * physical mountain silhouette opaque to direct Sun/Moon discs and their immediate halos.
 */
public final class HeroGlAnalyticWorldRenderer {

    private static final long SCENERY_TRANSITION_NANOS = 1_800_000_000L;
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
            "uniform vec2 uResolution;",
            "uniform float uSunAltitude;",
            "uniform vec2 uSunPos;",
            "uniform float uSunVis;",
            "uniform vec2 uMoonPos;",
            "uniform float uMoonVis;",
            "uniform float uMoonIllum;",
            "uniform float uMoonAltitude;",
            "uniform float uCloud;",
            "uniform float uRain;",
            "uniform float uDrizzle;",
            "uniform float uSnow;",
            "uniform float uStorm;",
            "uniform float uFog;",
            "uniform float uHaze;",
            "uniform float uFarTransmission;",
            "uniform float uMidTransmission;",
            "uniform float uNearTransmission;",
            "uniform float uMicroVisibility;",
            "uniform float uSceneLight;",
            "uniform float uThermal;",
            "uniform float uParallax;",
            "uniform float uWind;",
            "uniform float uWindDir;",
            "uniform float uTime;",
            "uniform float uWallpaper;",
            "uniform vec3 uLakeMotion;",
            "uniform float uDetail;",
            "uniform float uGroundWetness;",
            "uniform float uPuddleCoverage;",
            "uniform float uVegetationVitality;",
            "uniform float uVegetationDryStress;",
            "uniform float uVegetationColdStress;",
            "uniform float uSceneryFrom;",
            "uniform float uSceneryTo;",
            "uniform float uSceneryMix;",
            "uniform float uVariantFrom;",
            "uniform float uVariantTo;",
            "const float TAU=6.28318530718;",
            "float modeAt(float scene,float id){return 1.0-step(0.45,abs(scene-id));}",
            "float mode(float id){return mix(modeAt(uSceneryFrom,id),modeAt(uSceneryTo,id),uSceneryMix);}",
            "vec3 vegetationMaterial(vec3 base,float vitality,float dryStress,float coldStress){",
            " float luma=dot(base,vec3(0.299,0.587,0.114));",
            " vec3 dryTone=vec3(luma*1.10,luma*0.92,luma*0.48);",
            " vec3 coldTone=vec3(luma)*vec3(0.90,0.96,1.04);",
            " base=mix(base,dryTone,clamp(dryStress,0.0,1.0)*0.46);",
            " base=mix(base,coldTone,clamp(coldStress,0.0,1.0)*0.30);",
            " float lush=max(0.0,clamp(vitality,0.0,1.0)-0.70);",
            " return mix(base,base*vec3(0.94,1.07,0.96),lush*0.22);",
            "}",
            "uniform sampler2D uLandscape;",
            "uniform float uLandscapeReady;",
            "uniform float uIce;",
            "uniform vec3 uHorizonLight;",
            "float leafCoverage(vec3 sampleColor){",
            " float green=sampleColor.g-sampleColor.r;",
            " return smoothstep(0.018,0.089,green)*smoothstep(0.028,0.10,sampleColor.g-sampleColor.b);",
            "}",
            "float lakeCoverage(vec2 p,vec3 sampleColor){",
            " float openWater=smoothstep(0.535,0.595,p.y)*(1.0-smoothstep(0.83,0.98,p.y));",
            " return openWater*smoothstep(0.020,0.083,sampleColor.b-sampleColor.r);",
            "}",
            "float lakeImpact(vec2 p,float amount,float depth){",
            " vec2 q=p*vec2(26.0,36.0);",
            " vec2 cell=floor(q);",
            " float seed=fract(52.9829189*fract(dot(cell,vec2(0.06711056,0.00583715))));",
            " float age=fract(uTime/mix(0.55,0.90,seed)+seed*13.7);",
            " vec2 center=vec2(0.28+seed*0.44,0.30+fract(seed*7.31)*0.40);",
            " float d=length((fract(q)-center)*vec2(1.0,1.55));",
            " float radius=age*mix(0.15,0.29,depth);",
            " float ring=1.0-smoothstep(0.025,0.060,abs(d-radius));",
            " return ring*sin(age*3.141593)*(1.0-age)*smoothstep(seed-0.12,seed+0.12,amount);",
            "}",
            "vec3 wallpaperWave(vec2 p,float depth){",
            " float perspective=log(1.0+3.0*depth);",
            " float a=17.0*perspective+p.x*8.3-uLakeMotion.x;",
            " float b=22.0*perspective-p.x*13.3-uLakeMotion.y;",
            " return vec3(0.38*cos(a)+0.3*sin(b),sin(a)+0.40*sin(b),cos(a)+0.40*cos(b));",
            "}",
            "vec4 terrainPhoto(vec2 p,float modeId){",
            " float tile=modeId==2.0?0.0:modeId==3.0?1.0:modeId==7.0?2.0:3.0;",
            " float depth=smoothstep(0.36,1.0,p.y);",
            " float x=0.5+(p.x-0.5)*0.955;",
            " vec2 uv=vec2((tile+x)*0.25,p.y);",
            " vec3 base=texture2D(uLandscape,uv).rgb;",
            " float key=min(base.r,base.b)-base.g;",
            " float opacity=1.0-smoothstep(0.15,0.38,key);",
            " base.rb=mix(base.rb,min(base.rb,vec2(base.g+0.08)),smoothstep(0.05,0.23,key));",
            // Keep the original coordinates for the skyline and solid objects. Only
            // transfer the moving sample when both ends belong to the same material.
            " float breeze=clamp(uWind,0.0,1.0);",
            " float windSide=sin(uWindDir)+0.30*cos(uWindDir);",
            " float leafMask=leafCoverage(base)*smoothstep(0.52,0.77,p.y)*opacity;",
            " if(leafMask>0.02&&breeze>0.02){",
            "  float t=uTime*(0.65+breeze*0.96);",
            "  float bend=sin(t*1.7+p.x*19.0+p.y*11.0)*0.72+sin(t*2.6-p.x*32.0+p.y*19.0)*0.28;",
            "  vec2 offset=vec2(bend*windSide*0.0019,bend*0.0032)*breeze;",
            "  vec3 displaced=texture2D(uLandscape,uv+offset).rgb;",
            "  float mask=leafMask*leafCoverage(displaced)*mix(0.65,0.95,uDetail);",
            "  base=mix(base,displaced,mask);",
            "  base*=1.0+bend*breeze*mask*0.055;",
            " }",
            " float lakeHighlight=0.0;",
            " float solarGlint=0.0;",
            " float twilightReflection=0.0;",
            " if(tile==3.0){",
            "  float water=lakeCoverage(p,base)*opacity;",
            "  if(water>0.02){",
            "   float t=uTime*(0.42+breeze*0.74);",
            "   float wave=sin(p.y*260.0+p.x*11.0+t*2.6+sin(p.x*17.0-t)*1.45);",
            "   float cross=sin(p.y*415.0-p.x*29.0-t*3.4);",
            "   vec2 offset=vec2(wave*0.0014,(wave+cross*0.38)*0.0011)*(0.25+breeze*0.75);",
            "   vec3 motion=vec3(0.0);",
            "   float waterDepth=clamp((p.y-0.535)/0.40,0.0,1.0);",
            "   if(uWallpaper>0.5){",
            "    motion=wallpaperWave(p,waterDepth);",
            "    offset=motion.xy*uLakeMotion.z*(0.16+0.84*waterDepth)*vec2(0.00046,0.00124);",
            "   }",
            "   vec3 reflected=texture2D(uLandscape,uv+offset).rgb;",
            "   float mask=water*lakeCoverage(p,reflected);",
            "   base=mix(base,reflected,mask);",
            "   if(uWallpaper>0.5){",
            "    float rain=max(uRain,uDrizzle*0.65);",
            "    float impact=rain>0.01?lakeImpact(p,rain,waterDepth):0.0;",
            "    base+=water*motion.z*uLakeMotion.z*waterDepth*0.004;",
            "    lakeHighlight=water*impact*0.045;",
            "    float column=exp(-abs(p.x-uSunPos.x+motion.x*0.008)*(29.0-12.0*waterDepth));",
            "    float rippleLight=pow(clamp(0.50+motion.z*0.34,0.0,1.0),2.0);",
            "    float sunHeight=smoothstep(0.0,68.0,uSunAltitude);",
            "    float reach=1.0-smoothstep(0.32,1.0-0.50*sunHeight,waterDepth);",
            "    solarGlint=mask*column*rippleLight*reach*uSunVis*(0.32-0.13*sunHeight);",
            "    float twilight=smoothstep(-10.0,-2.0,uSunAltitude)*(1.0-smoothstep(1.0,13.0,uSunAltitude));",
            "    float reflectedSky=exp(-abs(p.x-uSunPos.x)*2.5)*(1.0-waterDepth*0.70);",
            "    twilightReflection=mask*twilight*reflectedSky*(1.0-smoothstep(0.20,0.92,uFog));",
            "   }else{",
            "    base*=1.0+water*(wave*0.073+cross*0.036)*(0.38+breeze*0.62);",
            "   }",
            "  }",
            " }",
            " float day=smoothstep(-10.0,12.0,uSunAltitude);",
            " float light=clamp(uSceneLight,0.03,1.0);",
            " vec3 color=base*mix(vec3(0.13,0.18,0.28),vec3(1.0),day)*mix(0.59,1.13,light);",
            " float lowSun=(1.0-smoothstep(0.0,16.0,abs(uSunAltitude)))*smoothstep(-8.0,3.0,uSunAltitude);",
            " color*=mix(vec3(1.0),vec3(1.24,1.02,0.79),lowSun*0.58);",
            " float road=(tile==2.0?1.0-smoothstep(0.23,0.47,abs(p.x-0.53)):",
            "             tile==1.0?smoothstep(0.43,0.77,p.x):0.0)*smoothstep(0.64,0.91,p.y);",
            " float wet=max(uGroundWetness,max(uRain,uDrizzle)*0.62);",
            " color*=1.0-wet*(0.12+0.12*road);",
            " color=mix(color,uHorizonLight,wet*road*(0.14+depth*0.12));",
            " color=mix(color,uHorizonLight*vec3(0.84,0.94,1.05),uIce*(0.05+road*0.22)*depth);",
            " float snowMask=smoothstep(0.33,0.68,dot(base,vec3(0.24,0.62,0.14))+0.17*depth);",
            " float snow=uSnow*snowMask*(tile==3.0?smoothstep(0.81,0.98,p.y):1.0-road*0.24);",
            " vec3 snowTone=mix(vec3(0.18,0.24,0.35),vec3(0.89,0.92,0.96),day);",
            " color=mix(color,snowTone*(0.58+0.42*dot(base,vec3(0.30,0.59,0.11))),snow*0.91);",
            " float clear=mix(uFarTransmission,uNearTransmission,depth);",
            " float mist=clamp((1.0-clear)*0.75+uFog*(1.0-depth)*0.44,0.0,0.92);",
            " if(uWallpaper>0.5){",
            "  float aerosol=max(uHaze,max(uFog,1.0-uFarTransmission));",
            "  float clarityLoss=max(smoothstep(0.12,0.75,uHaze),max(uFog,uRain));",
            "  float clearDay=smoothstep(0.0,14.0,uSunAltitude)*(1.0-smoothstep(0.06,0.42,clarityLoss))",
            "      *(1.0-smoothstep(0.48,0.95,uCloud));",
            "  float luma=dot(color,vec3(0.2126,0.7152,0.0722));",
            "  vec3 clearColor=max(vec3(0.0),mix(vec3(luma),color,1.15));",
            "  clearColor=max(vec3(0.0),clearColor*1.20-0.065);",
            "  color=mix(color,clearColor,clearDay);",
            "  mist*=mix(0.86,0.22,smoothstep(0.48,0.96,p.y));",
            "  mist*=smoothstep(0.04,0.25,clarityLoss);",
            "  vec3 solarColor=mix(vec3(1.0,0.52,0.16),vec3(1.0,0.96,0.85),",
            "      smoothstep(2.0,14.0,uSunAltitude));",
            "  color+=solarColor*solarGlint*(1.0-aerosol*0.72);",
            "  color=mix(color,vec3(0.73,0.28,0.24),twilightReflection*0.26);",
            " }",
            " color=mix(color,uHorizonLight*mix(0.58,0.86,day),mist);",
            " color+=vec3(0.60,0.75,0.92)*lakeHighlight*(1.0-mist);",
            " return vec4(color,opacity);",
            "}",
            "float photoSupported(float id){return (id==2.0||id==3.0||id==5.0||id==7.0)?uLandscapeReady:0.0;}",
            "void main(){",
            " vec2 p=vec2(vUv.x,1.0-vUv.y);vec2 screenP=p;",
            " if(photoSupported(uSceneryFrom)>0.5&&uSceneryFrom==uSceneryTo){",
            "  gl_FragColor=terrainPhoto(p,uSceneryFrom);return;",
            " }",
            " p=vec2(0.5+(p.x-0.5)*0.5,1.0+(p.y-1.0)*0.5);",
            " float aspect=uResolution.x/max(1.0,uResolution.y);",
            " float baseX=(p.x-0.5)*(aspect/0.45)+0.5;",
            " float par=uParallax-0.5;",
            " float detail=clamp(uDetail,0.5,1.0);",
            " float detailMid=smoothstep(0.54,0.82,detail);",
            " float detailHigh=smoothstep(0.78,0.98,detail);",
            " float freqScale=mix(0.72,1.0,detail);",
            " float microContrast=mix(0.52,1.0,detail);",
            " float variant=mix(uVariantFrom,uVariantTo,uSceneryMix);",
            " float vNorm=clamp(variant/3.0,0.0,1.0);",
            " float vPhase=variant*1.6180339;",
            " float vAlt=sin(variant*2.17+0.4);",
            " float xFar=baseX+par*(0.018+vNorm*0.003);",
            " float xMid=baseX+par*(0.046+vNorm*0.005);",
            " float xNear=baseX+par*(0.082+vNorm*0.008);",
            " float mAuto=mode(0.0);float mOpen=mode(1.0);float mNature=max(mode(2.0),mAuto);",
            " float mVillage=mode(3.0);float mFarm=mode(4.0);float mRiver=mode(5.0);",
            " float mFlowers=mode(6.0);float mUrban=mode(7.0);",
            " float terrainW=clamp(mNature+mVillage*0.72+mFarm*0.30+mRiver*0.46+mFlowers*0.40+mUrban*0.18,0.0,1.0);",
            " float vegetationW=clamp(mNature+mVillage*0.72+mFarm*0.58+mRiver*0.72+mFlowers+mUrban*0.12,0.0,1.0);",
            " float openW=mOpen;",
            " float farLine=0.700+vNorm*0.005*vAlt+0.024*sin(TAU*(xFar*(0.76+vNorm*0.05))+0.3+vPhase*0.31)+0.015*sin(TAU*(xFar*(1.58+vNorm*0.11))+1.1-vPhase*0.17)+0.008*sin(TAU*(xFar*3.00)+0.4+vPhase*0.23)+0.004*sin(TAU*(xFar*5.7)+2.0);",
            " float midLine=0.773-vNorm*0.004*vAlt+0.027*sin(TAU*(xMid*(0.94+vNorm*0.06))+1.8-vPhase*0.21)+0.014*sin(TAU*(xMid*(2.08+vNorm*0.10))+0.5+vPhase*0.19)+0.007*sin(TAU*(xMid*4.05)+2.0+vPhase*0.12)+0.003*sin(TAU*(xMid*7.2)+0.8);",
            " float nearLine=0.842+vNorm*0.003*sin(vPhase)+0.020*sin(TAU*(xNear*(1.20+vNorm*0.08))+0.7+vPhase*0.16)+0.011*sin(TAU*(xNear*(2.80+vNorm*0.16))+2.2-vPhase*0.13)+0.005*sin(TAU*(xNear*5.35)+1.2+vPhase*0.09);",
            " float canopyLine=0.873+0.009*sin(TAU*(xNear*(4.7+vNorm*0.32))+0.4+vPhase*0.11)+0.006*sin(TAU*(xNear*8.9)+1.7-vPhase*0.09)+0.0035*sin(TAU*(xNear*15.4)+2.6);",
            " float forestLine=0.892+0.006*sin(TAU*(xMid*(5.4+vNorm*0.24))+0.8-vPhase*0.08)+0.004*sin(TAU*(xMid*10.1)+1.9+vPhase*0.07);",
            " float farM=smoothstep(farLine-0.012,farLine+0.014,p.y)*terrainW;",
            " float midM=smoothstep(midLine-0.011,midLine+0.013,p.y)*terrainW;",
            " float nearM=smoothstep(nearLine-0.010,nearLine+0.012,p.y)*terrainW;",
            " float canopy=smoothstep(canopyLine-0.008,canopyLine+0.010,p.y)*(1.0-smoothstep(0.928,0.954,p.y))*vegetationW;",
            " float forest=smoothstep(forestLine-0.007,forestLine+0.009,p.y)*vegetationW;",
            " float precip=max(uRain,uDrizzle*0.65);",
            " float wetTruth=max(smoothstep(0.06,0.72,precip),clamp(uGroundWetness,0.0,1.0));",
            " float puddleTruth=clamp(uPuddleCoverage,0.0,1.0);",
            " float snowTruth=clamp(uSnow,0.0,1.0);",
            " float fogTruth=clamp(max(uFog,uHaze*0.45),0.0,1.0);",
            " float vegetationVitality=clamp(uVegetationVitality,0.0,1.0);",
            " float vegetationDryStress=clamp(uVegetationDryStress,0.0,1.0);",
            " float vegetationColdStress=clamp(uVegetationColdStress,0.0,1.0);",
            " float windAxis=sin(uWindDir)+cos(uWindDir)*0.35;",
            " float windSign=windAxis<0.0?-1.0:1.0;",
            " float windPulse=sin(uTime*(0.24+uWind*0.40)+xNear*3.4+vPhase)*uWind*windSign;",
            " float night=1.0-smoothstep(-7.0,1.5,uSunAltitude);",
            " float lunar=night*uMoonVis*uMoonIllum*(1.0-uCloud*0.5);",
            " float light=clamp(0.18+uSceneLight*0.74+lunar*0.18,0.16,0.95);",
            " float rainAir=precip*(0.08+uStorm*0.08);",
            " float haze=max(max(uFog*0.55,uHaze*0.25),rainAir);",
            " float farTransmission=clamp(uFarTransmission,0.08,1.0);",
            " float midTransmission=clamp(uMidTransmission,0.25,1.0);",
            " float nearTransmission=clamp(uNearTransmission,0.62,1.0);",
            " float forestTransmission=mix(midTransmission,nearTransmission,0.58);",
            " float structureTransmission=mix(midTransmission,nearTransmission,0.64);",
            " float microVisibility=clamp(uMicroVisibility,0.34,1.0);",
            " float detailVis=clamp((1.0-haze*0.86)*(0.52+light*0.48)*(1.0-uStorm*0.22)*(0.70+0.30*detailMid)*microVisibility,0.0,1.0);",
            " float daylight=smoothstep(-6.0,14.0,uSunAltitude);",
            " float deepNight=1.0-smoothstep(-10.0,-3.0,uSunAltitude);",
            " float horizonBand=1.0-smoothstep(5.0,18.0,abs(uSunAltitude));",
            " float twilightAmbient=horizonBand*(1.0-deepNight*0.70)*(1.0-uStorm*0.42);",
            " float golden=twilightAmbient*(0.34+0.66*uSunVis)*(1.0-uCloud*0.38)*(1.0-uFog*0.48);",
            " float blueHour=horizonBand*(1.0-golden*0.72)*(0.35+deepNight*0.38)*(1.0-uStorm*0.30);",
            " float solarSide=exp(-abs(p.x-uSunPos.x)*2.8)*uSunVis*(1.0-uCloud*0.58)*(1.0-uFog*0.65);",
            " float moonMaterial=deepNight*uMoonVis*uMoonIllum*(1.0-uCloud*0.55)*(1.0-uFog*0.60);",
            " vec3 goldenTone=vec3(0.34,0.19,0.095);",
            " vec3 blueTone=vec3(0.080,0.115,0.165);",
            " vec3 snowTone=mix(vec3(0.62,0.68,0.72),vec3(0.88,0.91,0.92),light);",
            " float warm=max(0.0,uThermal);float cold=max(0.0,-uThermal);",
            " vec3 farC=mix(vec3(0.055,0.085,0.120),vec3(0.25,0.32,0.36),light);",
            " vec3 midC=mix(vec3(0.032,0.058,0.086),vec3(0.15,0.22,0.25),light);",
            " vec3 nearC=mix(vec3(0.018,0.038,0.058),vec3(0.085,0.14,0.17),light);",
            " farC=mix(farC,vec3(0.31,0.28,0.23),warm*0.045);",
            " midC=mix(midC,vec3(0.18,0.22,0.28),cold*0.040);",
            " farC=mix(farC,vec3(0.21,0.30,0.28),vNorm*0.035*mNature);",
            " farC=mix(farC,vec3(0.34,0.29,0.22),twilightAmbient*0.075);",
            " midC=mix(midC,vec3(0.25,0.205,0.15),golden*0.080);",
            " nearC=mix(nearC,blueTone,blueHour*0.060+deepNight*0.035);",
            " farC=mix(farC,farC*vec3(0.80,0.86,0.90),wetTruth*0.07);",
            " midC=mix(midC,midC*vec3(0.76,0.84,0.88),wetTruth*0.10);",
            " vec3 forestC=mix(vec3(0.010,0.024,0.030),vec3(0.043,0.082,0.074),light);",
            " forestC=mix(forestC,vec3(0.075,0.080,0.052),golden*0.070);",
            " forestC=mix(forestC,vec3(0.018,0.034,0.052),moonMaterial*0.080);",
            " forestC=mix(forestC,forestC*vec3(0.72,0.84,0.78),wetTruth*0.15);",
            " forestC=vegetationMaterial(forestC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " vec3 color=vec3(0.0);float alpha=0.0;",
            " float a=farM*(0.42-haze*0.22)*farTransmission;color=mix(color,farC,a);alpha=max(alpha,a);",
            " a=midM*(0.58-haze*0.18)*midTransmission;color=mix(color,midC,a);alpha=max(alpha,a);",
            " a=nearM*(0.76-haze*0.08)*nearTransmission;color=mix(color,nearC,a);alpha=max(alpha,a);",
            " a=max(forest*0.66,canopy*0.52)*forestTransmission;color=mix(color,forestC,a);alpha=max(alpha,a);",
            " float farEdge=(1.0-smoothstep(farLine-0.007,farLine+0.011,p.y))*smoothstep(farLine-0.020,farLine-0.004,p.y)*terrainW;",
            " float midEdge=(1.0-smoothstep(midLine-0.006,midLine+0.010,p.y))*smoothstep(midLine-0.017,midLine-0.003,p.y)*terrainW;",
            " float rimLight=(0.012+light*0.028)*(1.0-haze*0.72)*(1.0-uStorm*0.45);",
            " color+=vec3(0.34,0.39,0.40)*farEdge*rimLight*farTransmission+vec3(0.20,0.27,0.28)*midEdge*rimLight*0.72*midTransmission;",
            " float solarTerrain=(farEdge*0.55*farTransmission+midEdge*midTransmission)*golden*solarSide*(1.0-haze*0.55);",
            " color+=goldenTone*solarTerrain*0.18;",
            " float moonTerrain=(farEdge*0.35*farTransmission+midEdge*0.55*midTransmission)*moonMaterial;",
            " color+=vec3(0.055,0.080,0.12)*moonTerrain*0.12;",
            " float terrainSnow=snowTruth*(farEdge*0.45*farTransmission+midEdge*0.72*midTransmission)*(1.0-uFog*0.55)*(1.0-openW);",
            " color=mix(color,snowTone,clamp(terrainSnow*0.26,0.0,0.22));",
            " float ridgeTexture=0.5+0.5*sin(xMid*((46.0+variant*2.1)*freqScale)+sin(xMid*(13.0*freqScale)+vPhase)*1.35);",
            " float ridgeDetail=mNature*midM*(1.0-nearM)*smoothstep(midLine+0.008,midLine+0.060,p.y)*detailVis*midTransmission;",
            " color=mix(color,mix(vec3(0.075,0.115,0.110),vec3(0.13,0.18,0.16),light),ridgeDetail*ridgeTexture*0.055*microContrast);",
            " float groundStart=mix(0.925-vNorm*0.004*sin(vPhase),0.975-vNorm*0.005,mOpen);",
            " float ground=smoothstep(groundStart,min(0.998,groundStart+0.033),p.y);",
            " vec3 groundC=mix(vec3(0.008,0.018,0.024),vec3(0.025,0.046,0.052),light);",
            " groundC=mix(groundC,vec3(0.032,0.052,0.060),cold*0.045);",
            " groundC=mix(groundC,vec3(0.082,0.065,0.040),golden*0.085);",
            " groundC=mix(groundC,vec3(0.018,0.030,0.052),deepNight*0.080+blueHour*0.035);",
            " groundC=mix(groundC,groundC*vec3(0.68,0.76,0.80),wetTruth*0.24*(1.0-mRiver));",
            " groundC=mix(groundC,snowTone,snowTruth*0.09*(1.0-mRiver)*(1.0-openW));",
            " color=mix(color,groundC,ground*(1.0-openW*0.72));alpha=max(alpha,ground*(1.0-openW*0.72));",
            " float contactShade=smoothstep(0.885,0.998,p.y)*(1.0-openW*0.72)*(0.04+0.05*(1.0-light));",
            " color=mix(color,vec3(0.006,0.012,0.016),contactShade);",
            " float cityScale=15.0+variant*1.35;",
            " float cityCell=floor(fract(xNear)*cityScale);float cityLocal=fract(xNear*cityScale);",
            " float legacyTop=0.775+0.035*(0.5+0.5*sin(cityCell*2.07+0.9));",
            " float urbanHeight=0.028+(0.040+vNorm*0.010)*(0.5+0.5*sin(cityCell*(1.43+vNorm*0.12)+vPhase*0.20));",
            " float villageHeight=0.012+(0.020+vNorm*0.006)*(0.5+0.5*sin(cityCell*(2.07+vNorm*0.08)+0.9+vPhase*0.16));",
            " float designedScene=clamp(mUrban+mVillage,0.0,1.0);",
            " float designedTop=0.807-mUrban*urbanHeight-mVillage*villageHeight;",
            " float cityTop=mix(legacyTop,designedTop,designedScene);",
            " float footprint=0.54+0.16*mUrban+vNorm*0.035*sin(cityCell*0.71+vPhase);",
            " float buildingShape=step(cityTop,p.y)*step(cityLocal,footprint)*(1.0-smoothstep(0.912,0.941,p.y));",
            " float legacySettlement=clamp((0.018+night*0.22+precip*0.055+uStorm*0.045)*(1.0-uFog*0.70)*mNature,0.0,0.40)*structureTransmission;",
            " float sceneStructure=designedScene*(0.46+light*0.24)*(1.0-uFog*0.68)*structureTransmission;",
            " float building=buildingShape*max(legacySettlement,sceneStructure);",
            " vec3 cityC=mix(vec3(0.026,0.039,0.052),vec3(0.045,0.055,0.064),light);",
            " vec3 villageC=mix(vec3(0.055,0.038,0.027),vec3(0.18,0.14,0.105),light);",
            " cityC=mix(cityC,vec3(0.055,0.067,0.073),vNorm*0.18);",
            " villageC=mix(villageC,vec3(0.20,0.16,0.10),vNorm*0.12);",
            " cityC=mix(cityC,vec3(0.13,0.095,0.070),golden*0.10*solarSide);",
            " villageC=mix(villageC,vec3(0.28,0.17,0.085),golden*0.14*(0.55+0.45*solarSide));",
            " cityC=mix(cityC,vec3(0.024,0.034,0.055),deepNight*0.10+moonMaterial*0.05);",
            " villageC=mix(villageC,vec3(0.040,0.044,0.062),deepNight*0.08+moonMaterial*0.05);",
            " cityC=mix(cityC,cityC*vec3(0.70,0.76,0.82),wetTruth*0.18);",
            " villageC=mix(villageC,villageC*vec3(0.66,0.72,0.76),wetTruth*0.20);",
            " vec3 structureC=mix(cityC,villageC,mVillage);",
            " color=mix(color,structureC,building*mix(0.52,0.82,designedScene));alpha=max(alpha,building*mix(0.52,0.82,designedScene));",
            " float facadeSplit=0.40+vNorm*0.13;",
            " float facadeShade=building*step(facadeSplit,cityLocal)*(0.06+0.08*(1.0-light));",
            " color=mix(color,vec3(0.018,0.026,0.032),facadeShade);",
            " float roofCenter=0.27+vNorm*0.055*sin(cityCell+vPhase);",
            " float roofLocal=abs(cityLocal-roofCenter);",
            " float roofLine=cityTop-(0.025+vNorm*0.004)+roofLocal*(0.090+vNorm*0.018);",
            " float roof=mVillage*step(roofLine,p.y)*(1.0-step(cityTop+0.004,p.y))*step(cityLocal,0.54+vNorm*0.04)*sceneStructure;",
            " vec3 roofC=mix(vec3(0.075,0.036,0.020),vec3(0.28,0.14,0.075),light);",
            " roofC=mix(roofC,vec3(0.42,0.20,0.075),golden*0.18*(0.55+0.45*solarSide));",
            " roofC=mix(roofC,vec3(0.045,0.050,0.072),moonMaterial*0.10);",
            " roofC=mix(roofC,roofC*vec3(0.62,0.68,0.74),wetTruth*0.28);",
            " roofC=mix(roofC,snowTone,snowTruth*0.24*(1.0-uFog*0.55));",
            " color=mix(color,roofC,roof*0.88);alpha=max(alpha,roof*0.82);",
            " float road=mVillage*smoothstep(0.912,0.936,p.y)*(1.0-smoothstep(0.970,0.993,p.y));",
            " float roadCurve=0.5+0.5*sin(xNear*(4.0+variant*0.34)+0.8+vPhase*0.31);",
            " road*=smoothstep(0.16,0.48,roadCurve)*(1.0-uFog*0.45);",
            " vec3 roadC=mix(vec3(0.030,0.030,0.026),vec3(0.115,0.100,0.075),light);",
            " roadC=mix(roadC,vec3(0.16,0.115,0.070),golden*0.10);",
            " roadC=mix(roadC,roadC*vec3(0.58,0.64,0.70),wetTruth*0.34);",
            " roadC=mix(roadC,snowTone,snowTruth*0.10);",
            " color=mix(color,roadC,road*0.20);alpha=max(alpha,road*0.10);",
            " float hedgeLine=0.884+0.005*sin(xNear*(17.0+variant*0.8)+vPhase*0.43)+windPulse*0.0016;",
            " float hedge=mVillage*smoothstep(hedgeLine-0.005,hedgeLine+0.003,p.y)*(1.0-smoothstep(hedgeLine+0.014,hedgeLine+0.023,p.y))*detailVis;",
            " vec3 hedgeC=mix(vec3(0.018,0.038,0.024),vec3(0.075,0.115,0.060),light);",
            " hedgeC=mix(hedgeC,vec3(0.12,0.105,0.055),golden*0.08);",
            " hedgeC=mix(hedgeC,hedgeC*vec3(0.68,0.82,0.74),wetTruth*0.18);",
            " hedgeC=vegetationMaterial(hedgeC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " hedgeC=mix(hedgeC,snowTone,snowTruth*0.08);",
            " color=mix(color,hedgeC,hedge*0.24);alpha=max(alpha,hedge*0.10);",
            " float windowEnd=0.41+0.14*mUrban+vNorm*0.035;",
            " float windowShape=step(0.80-vNorm*0.04,fract(cityCell*0.618+vPhase*0.07))*step(0.22,cityLocal)*step(cityLocal,windowEnd);",
            " float windowBand=windowShape*buildingShape*night*(1.0-uFog*0.70)*(0.20*mUrban+0.13*mVillage+0.10*mNature)*structureTransmission;",
            " color+=vec3(0.78,0.58,0.30)*windowBand*0.55;alpha=max(alpha,windowBand*0.14);",
            " float roofEdge=mUrban*buildingShape*(1.0-smoothstep(cityTop+0.005,cityTop+0.014,p.y))*detailVis*structureTransmission;",
            " float roofRhythm=0.45+0.55*(0.5+0.5*sin(cityCell*3.17+cityLocal*mix(5.6,8.0,detail)+vPhase));",
            " vec3 roofEdgeC=mix(vec3(0.055,0.070,0.080),vec3(0.12,0.14,0.15),light);",
            " roofEdgeC=mix(roofEdgeC,vec3(0.18,0.12,0.075),golden*0.12*solarSide);",
            " roofEdgeC=mix(roofEdgeC,vec3(0.050,0.070,0.105),moonMaterial*0.10);",
            " roofEdgeC=mix(roofEdgeC,snowTone,snowTruth*0.22);",
            " color+=roofEdgeC*roofEdge*roofRhythm*0.050*(0.62+0.38*detailMid);",
            " float sway=(sin(uTime*(0.42+uWind*0.72)+xNear*(19.0+variant*1.6)+vPhase)*uWind+windPulse*0.35);",
            " float farmGround=mFarm*smoothstep(0.855-vNorm*0.004,0.950,p.y);",
            " float farmPerspective=max(0.0,p.y-(0.850-vNorm*0.003));",
            " vec3 fieldBase=mix(vec3(0.022,0.040,0.020),vec3(0.095,0.135,0.050),light);",
            " fieldBase=mix(fieldBase,vec3(0.12,0.12,0.045),vNorm*0.10);",
            " fieldBase=mix(fieldBase,vec3(0.18,0.13,0.045),golden*0.10);",
            " fieldBase=mix(fieldBase,vec3(0.025,0.052,0.050),deepNight*0.10+moonMaterial*0.05);",
            " fieldBase=mix(fieldBase,fieldBase*vec3(0.62,0.78,0.66),wetTruth*0.28);",
            " fieldBase=vegetationMaterial(fieldBase,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " fieldBase=mix(fieldBase,snowTone,snowTruth*0.08);",
            " color=mix(color,fieldBase,farmGround*(0.22+light*0.12)*(1.0-uFog*0.52));alpha=max(alpha,farmGround*0.28);",
            " float farmFreq=(8.0+variant*1.25)*mix(0.88,1.0,detail);",
            " float farmRows=0.5+0.5*sin((xNear/(0.16+farmPerspective*1.9))*farmFreq+farmPerspective*((42.0+variant*4.0)*mix(0.90,1.0,detail))+sway*0.10+vPhase);",
            " float rowMask=farmGround*smoothstep(0.48,0.74,farmRows)*(1.0-uFog*0.55);",
            " float fineRows=0.5+0.5*sin((xNear/(0.11+farmPerspective*2.5))*((13.0+variant*1.7)*freqScale)+farmPerspective*((61.0+variant*3.2)*freqScale)-sway*0.07-vPhase*0.5);",
            " vec3 farmC=mix(vec3(0.035,0.060,0.030),vec3(0.18,0.25,0.085),light);",
            " farmC=mix(farmC,vec3(0.30,0.21,0.070),golden*0.12*(0.60+0.40*solarSide));",
            " farmC=mix(farmC,vec3(0.030,0.065,0.070),moonMaterial*0.08);",
            " farmC=mix(farmC,farmC*vec3(0.64,0.80,0.68),wetTruth*0.22);",
            " farmC=vegetationMaterial(farmC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " farmC=mix(farmC,snowTone,snowTruth*0.10);",
            " color=mix(color,farmC,rowMask*(0.34+vNorm*0.04));alpha=max(alpha,rowMask*0.25);",
            " color+=vec3(0.10,0.12,0.045)*fineRows*farmGround*(0.026+vNorm*0.006)*(1.0-uFog*0.60)*microContrast*microVisibility;",
            " float cropHeadNoise=0.5+0.5*sin(xNear*((121.0+variant*6.0)*freqScale)+farmPerspective*(88.0*freqScale)+sway*0.22+vPhase);",
            " float cropHeadBand=farmGround*rowMask*smoothstep(0.858,0.884,p.y)*(1.0-smoothstep(0.925,0.953,p.y))*detailVis*detailHigh;",
            " float cropHeads=cropHeadBand*smoothstep(0.76,0.95,cropHeadNoise);",
            " vec3 cropHeadC=mix(vec3(0.10,0.15,0.050),vec3(0.24,0.22,0.075),light);",
            " cropHeadC=mix(cropHeadC,vec3(0.34,0.24,0.085),golden*0.14);",
            " cropHeadC=vegetationMaterial(cropHeadC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " cropHeadC=mix(cropHeadC,snowTone,snowTruth*0.18);",
            " color+=cropHeadC*cropHeads*0.050;",
            " float riverShift=vNorm*0.006*sin(vPhase*1.3);",
            " float bank=mRiver*smoothstep(0.862+riverShift,0.878+riverShift,p.y)*(1.0-smoothstep(0.892+riverShift,0.906+riverShift,p.y));",
            " vec3 bankC=mix(vec3(0.018,0.038,0.026),vec3(0.080,0.115,0.062),light);",
            " bankC=mix(bankC,vec3(0.105,0.095,0.060),vNorm*0.10);",
            " bankC=mix(bankC,vec3(0.14,0.105,0.050),golden*0.09);",
            " bankC=mix(bankC,bankC*vec3(0.64,0.78,0.70),wetTruth*0.20);",
            " bankC=vegetationMaterial(bankC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " bankC=mix(bankC,snowTone,snowTruth*0.14);",
            " color=mix(color,bankC,bank*(0.45-haze*0.16));alpha=max(alpha,bank*0.40);",
            " float water=mRiver*smoothstep(0.885+riverShift,0.945,p.y);",
            " float wave=0.5+0.5*sin(xMid*((26.0+variant*2.8)*mix(0.90,1.0,detail))+uTime*(0.18+precip*0.70)+vPhase);",
            " float wave2=0.5+0.5*sin(xNear*((51.0+variant*4.0)*freqScale)-uTime*(0.12+precip*0.36)+1.7-vPhase*0.6);",
            " float microWave=0.5+0.5*sin(xNear*((91.0+variant*7.0)*freqScale)+uTime*(0.16+uWind*0.32)+vPhase*0.4);",
            " float rainDimple=0.5+0.5*sin(xNear*((129.0+variant*5.0)*freqScale)+p.y*(81.0*freqScale)+uTime*(1.6+precip*2.0));",
            " vec3 waterC=mix(vec3(0.020,0.044,0.060),vec3(0.095,0.18,0.22),light);",
            " waterC=mix(waterC,vec3(0.070,0.155,0.145),vNorm*0.10);",
            " waterC=mix(waterC,vec3(0.22,0.135,0.075),golden*0.055*solarSide);",
            " waterC=mix(waterC,vec3(0.035,0.075,0.125),moonMaterial*0.10);",
            " waterC=mix(waterC,waterC*vec3(0.78,0.88,0.94),wetTruth*0.08);",
            " waterC+=vec3(0.025,0.038,0.050)*(wave*0.55+wave2*0.32+microWave*0.13*microContrast*microVisibility);",
            " waterC+=vec3(0.030,0.040,0.045)*rainDimple*precip*0.025*detailMid*microVisibility;",
            " if(uWallpaper>0.5 && water>0.0){",
            "  float waterDepth=smoothstep(0.885+riverShift,1.0,p.y);",
            "  vec3 travel=wallpaperWave(p,waterDepth);",
            "  float impact=precip>0.01?lakeImpact(p,precip,waterDepth):0.0;",
            "  waterC-=vec3(0.025,0.038,0.050)*(wave*0.55+wave2*0.32+microWave*0.13*microContrast*microVisibility);",
            "  waterC-=vec3(0.030,0.040,0.045)*rainDimple*precip*0.025*detailMid*microVisibility;",
            "  waterC+=vec3(0.66,0.80,1.0)*(travel.z*uLakeMotion.z*waterDepth*0.004+impact*0.022);",
            "  microWave=0.5+travel.z*0.18;",
            " }",
            " color=mix(color,waterC,water*(0.64-haze*0.18));alpha=max(alpha,water*0.55);",
            " float waterGlint=water*(1.0-uFog*0.72)*(0.5+0.5*microWave)*(0.008+uSunVis*0.020+uMoonVis*night*0.008);",
            " vec3 waterGlintC=mix(vec3(0.17,0.24,0.30),vec3(0.52,0.60,0.63),light);",
            " waterGlintC=mix(waterGlintC,vec3(0.86,0.48,0.20),golden*0.22*solarSide);",
            " waterGlintC=mix(waterGlintC,vec3(0.31,0.47,0.72),moonMaterial*0.18);",
            " color+=waterGlintC*waterGlint;",
            " float reedNoise=0.5+0.5*sin(xNear*((83.0+variant*4.5)*freqScale)+sway*0.18+windPulse*0.35+vPhase*0.6);",
            " float reedBand=mRiver*smoothstep(0.866+riverShift,0.878+riverShift,p.y)*(1.0-smoothstep(0.889+riverShift,0.903+riverShift,p.y))*detailVis;",
            " float reeds=reedBand*smoothstep(0.76,0.94,reedNoise)*(0.62+0.38*detailMid);",
            " vec3 reedC=mix(vec3(0.020,0.052,0.030),vec3(0.105,0.145,0.065),light);",
            " reedC=mix(reedC,vec3(0.16,0.13,0.055),golden*0.10);",
            " reedC=mix(reedC,reedC*vec3(0.68,0.82,0.74),wetTruth*0.18);",
            " reedC=vegetationMaterial(reedC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " reedC=mix(reedC,snowTone,snowTruth*0.10);",
            " color=mix(color,reedC,reeds*0.24);alpha=max(alpha,reeds*0.08);",
            " float meadow=mFlowers*smoothstep(0.850-vNorm*0.005,0.935,p.y);",
            " float leafTexture=0.5+0.5*sin(xNear*((67.0+variant*5.0)*freqScale)+sin(xNear*((19.0+variant*1.2)*freqScale)+sway*0.12+vPhase)*2.2);",
            " vec3 meadowC=mix(vec3(0.018,0.048,0.034),vec3(0.080,0.18,0.090),light);",
            " meadowC=mix(meadowC,vec3(0.065,0.17,0.11),vNorm*0.12);",
            " meadowC=mix(meadowC,vec3(0.14,0.13,0.055),golden*0.09);",
            " meadowC=mix(meadowC,vec3(0.028,0.062,0.078),moonMaterial*0.08);",
            " meadowC=mix(meadowC,meadowC*vec3(0.64,0.82,0.70),wetTruth*0.24);",
            " meadowC=vegetationMaterial(meadowC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " meadowC=mix(meadowC,snowTone,snowTruth*0.09);",
            " color=mix(color,meadowC,meadow*(0.42+leafTexture*0.16*microContrast*microVisibility)*(1.0-uFog*0.42));alpha=max(alpha,meadow*0.46);",
            " float grassFine=0.5+0.5*sin(xNear*((137.0+variant*5.0)*freqScale)+p.y*(73.0*freqScale)+sway*0.25+windPulse*0.22+vPhase*0.5);",
            " float grassDetail=meadow*smoothstep(0.76,0.95,grassFine)*detailVis*detailHigh;",
            " vec3 grassC=mix(vec3(0.020,0.060,0.030),vec3(0.075,0.14,0.060),light);",
            " grassC=mix(grassC,vec3(0.13,0.11,0.050),golden*0.09);",
            " grassC=mix(grassC,grassC*vec3(0.66,0.82,0.70),wetTruth*0.20);",
            " grassC=vegetationMaterial(grassC,vegetationVitality,vegetationDryStress,vegetationColdStress);",
            " grassC=mix(grassC,snowTone,snowTruth*0.08);",
            " color+=grassC*grassDetail*0.038;",
            " float flowerSignalA=0.5+0.5*sin(xNear*((113.0+variant*4.0)*freqScale)+p.y*mix(72.0,112.0,detail)+sway*0.16+vPhase);",
            " float flowerSignalB=0.5+0.5*sin(xNear*((79.0+variant*3.0)*freqScale)-p.y*mix(64.0,96.0,detail)+1.4-sway*0.11-vPhase*0.7);",
            " float flowerA=smoothstep(0.89,0.97,flowerSignalA);",
            " float flowerB=smoothstep(0.91,0.98,flowerSignalB);",
            " float flowerDots=meadow*max(flowerA,flowerB)*(1.0-uFog*0.72)*(0.34+light*0.44)*(0.55+0.45*detailMid)*microVisibility;",
            " flowerDots*=mix(0.34,1.0,vegetationVitality)*(1.0-vegetationDryStress*0.55)*(1.0-vegetationColdStress*0.62)*(1.0-snowTruth*0.70);",
            " vec3 flowerPaletteA=mix(vec3(0.92,0.50,0.64),vec3(0.70,0.58,0.95),vNorm);",
            " vec3 flowerPaletteB=mix(vec3(0.96,0.78,0.34),vec3(0.96,0.66,0.40),vNorm);",
            " vec3 flowerC=mix(flowerPaletteA,flowerPaletteB,flowerB);",
            " flowerC=mix(flowerC,vec3(1.00,0.66,0.30),golden*0.10);",
            " float flowerLuma=dot(flowerC,vec3(0.299,0.587,0.114));",
            " flowerC=mix(flowerC,vec3(flowerLuma)*vec3(0.78,0.90,1.05),deepNight*0.16);",
            " flowerC=mix(flowerC,vec3(flowerLuma)*vec3(0.88,0.94,0.98),snowTruth*0.12);",
            " color=mix(color,flowerC,flowerDots*0.42);alpha=max(alpha,flowerDots*0.18);",
            " float wet=wetTruth*ground*(1.0-mRiver);",
            " float reflectionBand=smoothstep(0.930,0.998,p.y);",
            " float ripple=0.5+0.5*sin(xNear*((31.0+variant*1.8)*mix(0.90,1.0,detail))+uTime*(0.68+uRain*1.20)+vPhase*0.2);",
            " float ripple2=0.5+0.5*sin(xNear*((57.0+variant*2.6)*freqScale)-uTime*(0.44+uWind*0.12)+1.4-vPhase*0.2);",
            " float wetSheen=wet*reflectionBand*(0.016+0.014*ripple+0.008*ripple2*microContrast);",
            " vec3 reflected=mix(vec3(0.16,0.23,0.30),vec3(0.31,0.38,0.43),uSceneLight)*(0.62+uStorm*0.18);",
            " reflected=mix(reflected,vec3(0.48,0.29,0.16),golden*0.10*solarSide);",
            " reflected=mix(reflected,vec3(0.16,0.25,0.42),moonMaterial*0.10);",
            " color=mix(color,reflected,clamp(wetSheen*3.0,0.0,0.15));",
            " float puddleShape=0.5+0.5*sin(xNear*((23.0+variant*1.4)*freqScale)+sin(xNear*(7.0+variant*0.3)+vPhase)*1.9+vPhase);",
            " float puddleMask=puddleTruth*ground*(1.0-mRiver)*reflectionBand*smoothstep(0.58,0.82,puddleShape)*(1.0-uFog*0.55);",
            " float puddleRipple=0.5+0.5*sin(xNear*((68.0+variant*3.0)*freqScale)+uTime*(0.20+uWind*0.34)+vPhase*0.7);",
            " float rainRing=0.5+0.5*sin(xNear*((111.0+variant*4.0)*freqScale)+p.y*(79.0*freqScale)+uTime*(1.2+precip*2.4));",
            " vec3 puddleC=mix(reflected,vec3(0.11,0.17,0.22),0.28);",
            " puddleC+=vec3(0.035,0.050,0.060)*(0.35+0.65*puddleRipple)*detailMid;",
            " color=mix(color,puddleC,clamp(puddleMask*(0.075+0.055*puddleRipple),0.0,0.13));",
            " color+=vec3(0.055,0.070,0.075)*puddleMask*rainRing*precip*0.035*detailMid;",
            " float sceneWetMask=wetTruth*(mVillage*road+mUrban*buildingShape+mFarm*farmGround+mFlowers*meadow)*(1.0-uFog*0.55);",
            " float sceneWetGlint=(0.5+0.5*sin(xNear*(37.0*freqScale)+uTime*0.28+vPhase))*sceneWetMask*detailMid;",
            " color+=mix(vec3(0.025,0.038,0.048),vec3(0.095,0.12,0.13),light)*sceneWetGlint*0.018;",
            " float sunLow=smoothstep(0.60,0.94,uSunPos.y)*uSunVis*(1.0-night);",
            " float reflectiveGround=max(wet,puddleMask);",
            " float sunColumn=exp(-abs(p.x-uSunPos.x)*10.0)*reflectionBand*max(reflectiveGround,water)*sunLow*(0.009+0.022*ripple);",
            " float moonColumn=exp(-abs(p.x-uMoonPos.x)*13.0)*reflectionBand*max(reflectiveGround,water)*night*uMoonVis*uMoonIllum*(0.006+0.013*ripple2);",
            " vec3 sunReflectionC=mix(vec3(0.94,0.55,0.24),vec3(1.00,0.38,0.14),golden*0.34);",
            " color+=sunReflectionC*sunColumn+vec3(0.42,0.58,0.78)*moonColumn;",
            " float lightReflection=windowBand*max(wet,puddleMask)*reflectionBand*(0.020+0.028*ripple);",
            " color+=vec3(0.82,0.56,0.27)*lightReflection;",
            " float snowGround=snowTruth*ground*(1.0-mRiver)*(1.0-openW)*smoothstep(0.930,0.978,p.y)*(1.0-uFog*0.50);",
            " color=mix(color,snowTone,clamp(snowGround*0.075,0.0,0.07));",
            " float horizonFog=fogTruth*clamp(alpha,0.0,1.0)*(1.0-openW*0.70)*(1.0-smoothstep(0.900,0.985,p.y));",
            " vec3 fogMaterial=mix(vec3(0.18,0.225,0.255),vec3(0.43,0.46,0.47),light);",
            " color=mix(color,fogMaterial,clamp(horizonFog*0.18,0.0,0.16));",
            " float materialMask=clamp(alpha,0.0,1.0)*(1.0-openW*0.76);",
            " color=mix(color,color*vec3(1.045,0.965,0.900),twilightAmbient*materialMask*0.050);",
            " color=mix(color,color*vec3(0.900,0.965,1.075),(blueHour*0.035+deepNight*0.040)*materialMask);",
            " float terrainOcclusion=clamp(max(farM,max(midM,nearM)),0.0,1.0)*(1.0-openW);",
            " float celestialTerrainMask=smoothstep(0.08,0.58,terrainOcclusion);",
            " vec2 sunDelta=(screenP-uSunPos)*vec2(aspect,1.0);",
            " float sunDistance=length(sunDelta);",
            " float sunDiscBlock=1.0-smoothstep(0.066,0.104,sunDistance);",
            " float sunHaloBlock=(1.0-smoothstep(0.100,0.250,sunDistance))*0.72;",
            " float sunTerrainBlock=max(sunDiscBlock,sunHaloBlock)*mix(clamp(uSunVis,0.0,1.0),smoothstep(-0.85,-0.18,uSunAltitude),uWallpaper);",
            " alpha=max(alpha,celestialTerrainMask*sunTerrainBlock);",
            " vec2 moonDelta=(screenP-uMoonPos)*vec2(aspect,1.0);",
            " float moonDistance=length(moonDelta);",
            " float moonDiscBlock=1.0-smoothstep(0.062,0.094,moonDistance);",
            " float moonHaloBlock=(1.0-smoothstep(0.090,0.210,moonDistance))*0.62;",
            " float moonTerrainBlock=max(moonDiscBlock,moonHaloBlock)*mix(clamp(uMoonVis,0.0,1.0),smoothstep(-0.55,0.35,uMoonAltitude),uWallpaper);",
            " alpha=max(alpha,celestialTerrainMask*moonTerrainBlock);",
            " float photoFrom=photoSupported(uSceneryFrom);",
            " float photoTo=photoSupported(uSceneryTo);",
            " if(max(photoFrom,photoTo)>0.5){",
            "  vec4 from=photoFrom>0.5?terrainPhoto(screenP,uSceneryFrom):vec4(color,alpha);",
            "  vec4 to=from;",
            "  if(uSceneryFrom!=uSceneryTo){to=photoTo>0.5?terrainPhoto(screenP,uSceneryTo):vec4(color,alpha);}",
            "  vec4 visual=mix(vec4(from.rgb*from.a,from.a),vec4(to.rgb*to.a,to.a),uSceneryMix);",
            "  gl_FragColor=vec4(visual.rgb/max(visual.a,0.001),visual.a);return;",
            " }",
            " gl_FragColor=vec4(clamp(color,0.0,1.0),clamp(alpha,0.0,0.98));",
            "}");

    private final FloatBuffer quad;
    private final GroundWetnessController groundWetnessController = new GroundWetnessController();
    private final VegetationMaterialPolicy.Sample vegetationSample = new VegetationMaterialPolicy.Sample();
    private final AtmosphericPerspectivePolicy.Sample perspectiveSample = new AtmosphericPerspectivePolicy.Sample();

    private int program;
    private int landscapeTexture;
    private int uLandscape;
    private int uLandscapeReady;
    private int uIce;
    private int uHorizonLight;
    private int aPos;
    private int uRes;
    private int uSun;
    private int uSunPos;
    private int uSunVis;
    private int uMoonPos;
    private int uMoonVis;
    private int uMoonIll;
    private int uMoonAltitude;
    private int uCloud;
    private int uRain;
    private int uDrizzle;
    private int uSnow;
    private int uStorm;
    private int uFog;
    private int uHaze;
    private int uFarTransmission;
    private int uMidTransmission;
    private int uNearTransmission;
    private int uMicroVisibility;
    private int uLight;
    private int uThermal;
    private int uParallax;
    private int uWind;
    private int uWindDir;
    private int uTime;
    private int uLakeMotion;
    private final WallpaperLakeMotion lakeMotion = new WallpaperLakeMotion();
    private int uWallpaper;
    private boolean wallpaperMotion;
    private int uDetail;
    private int uGroundWetness;
    private int uPuddleCoverage;
    private int uVegetationVitality;
    private int uVegetationDryStress;
    private int uVegetationColdStress;
    private int uSceneryFrom;
    private int uSceneryTo;
    private int uSceneryMix;
    private int uVariantFrom;
    private int uVariantTo;

    private int width = 1;
    private int height = 1;
    private long startNanos;
    private long lastWetnessFrameNanos;
    private long sceneryTransitionStartedNanos;
    private volatile float detailScale = 1f;

    @NonNull private SceneryMode sceneryFrom = SceneryMode.NATURAL_HILLS;
    @NonNull private SceneryMode sceneryTo = SceneryMode.NATURAL_HILLS;
    private int variantFrom;
    private int variantTo;
    private float sceneryMix = 1f;

    @Nullable
    private volatile GlSceneSnapshot snapshot;

    public HeroGlAnalyticWorldRenderer() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(QUAD.length * 4).order(ByteOrder.nativeOrder());
        quad = buffer.asFloatBuffer();
        quad.put(QUAD).position(0);
    }

    public void setSnapshot(@Nullable GlSceneSnapshot snapshot) {
        this.snapshot = snapshot;
    }

    /** Changes only secondary scenery micro-detail. Base scenery and weather truth are untouched. */
    public void setDetailScale(float value) {
        detailScale = clamp(value, 0.5f, 1f);
    }

    void setWallpaperMotion(boolean enabled) {
        wallpaperMotion = enabled;
    }

    public void onSurfaceCreated() {
        program = createProgram(VS, FS);
        aPos = GLES20.glGetAttribLocation(program, "aPosition");
        uRes = u("uResolution");
        uLandscape = u("uLandscape");
        uLandscapeReady = u("uLandscapeReady");
        uIce = u("uIce");
        uHorizonLight = u("uHorizonLight");
        landscapeTexture = loadLandscapeTexture();
        uSun = u("uSunAltitude");
        uSunPos = u("uSunPos");
        uSunVis = u("uSunVis");
        uMoonPos = u("uMoonPos");
        uMoonVis = u("uMoonVis");
        uMoonIll = u("uMoonIllum");
        uMoonAltitude = u("uMoonAltitude");
        uCloud = u("uCloud");
        uRain = u("uRain");
        uDrizzle = u("uDrizzle");
        uSnow = u("uSnow");
        uStorm = u("uStorm");
        uFog = u("uFog");
        uHaze = u("uHaze");
        uFarTransmission = u("uFarTransmission");
        uMidTransmission = u("uMidTransmission");
        uNearTransmission = u("uNearTransmission");
        uMicroVisibility = u("uMicroVisibility");
        uLight = u("uSceneLight");
        uThermal = u("uThermal");
        uParallax = u("uParallax");
        uWind = u("uWind");
        uWindDir = u("uWindDir");
        uTime = u("uTime");
        uWallpaper = u("uWallpaper");
        uLakeMotion = u("uLakeMotion");
        uDetail = u("uDetail");
        uGroundWetness = u("uGroundWetness");
        uPuddleCoverage = u("uPuddleCoverage");
        uVegetationVitality = u("uVegetationVitality");
        uVegetationDryStress = u("uVegetationDryStress");
        uVegetationColdStress = u("uVegetationColdStress");
        uSceneryFrom = u("uSceneryFrom");
        uSceneryTo = u("uSceneryTo");
        uSceneryMix = u("uSceneryMix");
        uVariantFrom = u("uVariantFrom");
        uVariantTo = u("uVariantTo");
        startNanos = System.nanoTime();
        lastWetnessFrameNanos = startNanos;
        sceneryFrom = SceneryRuntimeState.get();
        sceneryTo = sceneryFrom;
        variantFrom = SceneryVariantRuntimeState.get();
        variantTo = variantFrom;
        sceneryMix = 1f;
        sceneryTransitionStartedNanos = startNanos;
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
        if (program == 0 || scene == null) return;

        long nowNanos = System.nanoTime();
        float wetnessDeltaSeconds = Math.max(
                0f,
                (nowNanos - lastWetnessFrameNanos) / 1_000_000_000f
        );
        lastWetnessFrameNanos = nowNanos;
        groundWetnessController.advance(
                scene.rainIntensity,
                scene.drizzleIntensity,
                scene.stormIntensity,
                scene.thermalBias,
                scene.windStrength,
                wetnessDeltaSeconds
        );
        VegetationMaterialPolicy.resolveInto(
                vegetationSample,
                scene.environmentalMoisture,
                groundWetnessController.getSoilSaturation(),
                groundWetnessController.getWetness(),
                scene.rainIntensity,
                scene.drizzleIntensity,
                scene.snowIntensity,
                scene.thermalBias
        );
        AtmosphericPerspectivePolicy.resolveInto(perspectiveSample, scene.visibilityFactor);
        updateSceneryTransition(nowNanos);

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glUseProgram(program);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, landscapeTexture);
        GLES20.glUniform1i(uLandscape, 0);
        GLES20.glUniform1f(uIce, scene.iceIntensity);
        GLES20.glUniform1f(uLandscapeReady, landscapeTexture == 0 ? 0f : 1f);
        GLES20.glUniform3f(uHorizonLight, scene.horizonR, scene.horizonG, scene.horizonB);
        GLES20.glUniform2f(uRes, width, height);
        GLES20.glUniform1f(uSun, scene.sunAltitude);
        GLES20.glUniform2f(uSunPos, scene.sunX, scene.sunY);
        GLES20.glUniform1f(uSunVis, scene.sunVisibility);
        GLES20.glUniform2f(uMoonPos, scene.moonX, scene.moonY);
        GLES20.glUniform1f(uMoonVis, scene.moonVisibility);
        GLES20.glUniform1f(uMoonIll, scene.moonIllumination);
        GLES20.glUniform1f(uMoonAltitude, scene.moonAltitude);
        GLES20.glUniform1f(uCloud, scene.cloudCover);
        GLES20.glUniform1f(uRain, scene.rainIntensity);
        GLES20.glUniform1f(uDrizzle, scene.drizzleIntensity);
        GLES20.glUniform1f(uSnow, scene.snowIntensity);
        GLES20.glUniform1f(uStorm, scene.stormIntensity);
        GLES20.glUniform1f(uFog, scene.fogIntensity);
        GLES20.glUniform1f(uHaze, scene.airHazeIntensity);
        GLES20.glUniform1f(uFarTransmission, perspectiveSample.farTransmission);
        GLES20.glUniform1f(uMidTransmission, perspectiveSample.midTransmission);
        GLES20.glUniform1f(uNearTransmission, perspectiveSample.nearTransmission);
        GLES20.glUniform1f(uMicroVisibility, perspectiveSample.microVisibility);
        GLES20.glUniform1f(uLight, scene.sceneLight);
        GLES20.glUniform1f(uThermal, scene.thermalBias);
        GLES20.glUniform1f(uParallax, scene.parallax);
        GLES20.glUniform1f(uWind, scene.windStrength);
        GLES20.glUniform1f(uWindDir, scene.windDirectionRadians);
        GLES20.glUniform1f(uWallpaper, wallpaperMotion ? 1f : 0f);
        if (wallpaperMotion) {
            lakeMotion.advance(scene.windStrength, scene.rainIntensity, scene.drizzleIntensity,
                    scene.stormIntensity, wetnessDeltaSeconds);
            GLES20.glUniform3f(uLakeMotion, lakeMotion.phase(), lakeMotion.crossPhase(),
                    lakeMotion.amplitude());
        }
        GLES20.glUniform1f(uTime, (nowNanos - startNanos) / 1_000_000_000f);
        GLES20.glUniform1f(uDetail, detailScale);
        GLES20.glUniform1f(uGroundWetness, groundWetnessController.getWetness());
        GLES20.glUniform1f(uPuddleCoverage, groundWetnessController.getPuddleCoverage());
        GLES20.glUniform1f(uVegetationVitality, vegetationSample.vitality);
        GLES20.glUniform1f(uVegetationDryStress, vegetationSample.dryStress);
        GLES20.glUniform1f(uVegetationColdStress, vegetationSample.coldStress);
        GLES20.glUniform1f(uSceneryFrom, sceneryFrom.getShaderId());
        GLES20.glUniform1f(uSceneryTo, sceneryTo.getShaderId());
        GLES20.glUniform1f(uSceneryMix, sceneryMix);
        GLES20.glUniform1f(uVariantFrom, variantFrom);
        GLES20.glUniform1f(uVariantTo, variantTo);

        quad.position(0);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPos);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private int loadLandscapeTexture() {
        Bitmap bitmap = BitmapFactory.decodeResource(
                LiveWeatherApplication.appContext().getResources(), R.drawable.landscape_backplates
        );
        if (bitmap == null) return 0;
        int[] ids = new int[1];
        GLES20.glGenTextures(1, ids, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        try {
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0);
        } finally {
            bitmap.recycle();
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        }
        return ids[0];
    }

    public void release() {
        if (landscapeTexture != 0) {
            GLES20.glDeleteTextures(1, new int[]{landscapeTexture}, 0);
            landscapeTexture = 0;
        }
        if (program != 0) {
            GLES20.glDeleteProgram(program);
            program = 0;
        }
    }

    private void updateSceneryTransition(long nowNanos) {
        SceneryMode requestedScene = SceneryRuntimeState.get();
        int requestedVariant = SceneryVariantRuntimeState.get();
        if (requestedScene != sceneryTo || requestedVariant != variantTo) {
            if (sceneryMix >= 0.5f) {
                sceneryFrom = sceneryTo;
                variantFrom = variantTo;
            }
            sceneryTo = requestedScene;
            variantTo = requestedVariant;
            sceneryMix = 0f;
            sceneryTransitionStartedNanos = nowNanos;
        }

        if (sceneryFrom == sceneryTo && variantFrom == variantTo) {
            sceneryMix = 1f;
            return;
        }

        float linear = clamp(
                (nowNanos - sceneryTransitionStartedNanos) / (float) SCENERY_TRANSITION_NANOS,
                0f,
                1f
        );
        sceneryMix = linear * linear * (3f - 2f * linear);
        if (linear >= 1f) {
            sceneryFrom = sceneryTo;
            variantFrom = variantTo;
            sceneryMix = 1f;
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
            throw new IllegalStateException("OpenGL analytic world program link failed: " + log);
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
            throw new IllegalStateException("OpenGL analytic world shader compile failed: " + log);
        }
        return shader;
    }
}
