package com.tridev.liveweather.ui.gl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;

import org.junit.Test;

/** Regression contract for the post-roadmap cloud-shape and motion repair. */
public final class HeroGlCloudMotionContractTest {

    @Test
    public void layersAdvectAtDifferentDepths() throws Exception {
        String source = fragmentShader();
        assertTrue(source.contains("flow=-wind*uTime"));
        assertTrue(source.contains("flow*0.36+pan*0.28"));
        assertTrue(source.contains("flow*0.69+pan*0.58"));
        assertTrue(source.contains("flow+pan"));
    }

    @Test
    public void densityAndLightingAreSampledWithoutSpriteTileBoundaries() throws Exception {
        String source = fragmentShader();
        assertTrue(source.contains("float field=densityAt(q)"));
        assertTrue(source.contains("float density=field-edge"));
        assertTrue(source.contains("densityAt(q+lightDir"));
        assertTrue(source.contains("float darkWeather=clamp(uStorm*"));
        assertTrue(source.contains("color=mix(fair,wet,darkWeather"));
        assertFalse(source.contains("atlasSample"));
        assertFalse(source.contains("spriteWrapped"));
    }

    @Test
    public void cloudShaderRemainsStructurallyBalanced() throws Exception {
        String source = fragmentShader();
        assertTrue(source.contains("void main()"));
        assertTrue(source.contains("gl_FragColor"));
        assertEquals(count(source, '{'), count(source, '}'));
    }

    private static String fragmentShader() throws Exception {
        Field field = HeroGlTextureCloudRenderer.class.getDeclaredField("FS");
        field.setAccessible(true);
        return (String) field.get(null);
    }

    private static int count(String value, char target) {
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) == target) count++;
        }
        return count;
    }
}
