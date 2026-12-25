package com.winlator.cmod.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class OpenGLDriverSelectionTest {
    @Test public void gladioSurvivesDriverNormalization() {
        assertEquals("gladio", OpenGLDriverSelection.normalize("Gladio"));
        assertEquals("gladio", OpenGLDriverSelection.normalize("gladio"));
        assertEquals("freedreno", OpenGLDriverSelection.normalize("Freedreno"));
        assertEquals("zink", OpenGLDriverSelection.normalize("Wrapper"));
        assertEquals("zink", OpenGLDriverSelection.normalize("Zink"));
    }

    @Test public void gladioUsesSystemGlesWithoutMesaLoaderSettings() {
        EnvVars env = new EnvVars("LD_LIBRARY_PATH=/chosen/gladio GALLIUM_DRIVER=zink "
                + "MESA_LOADER_DRIVER_OVERRIDE=kgsl ZINK_DEBUG=compact "
                + "ZINK_DESCRIPTORS=lazy ZINK_INLINE_UNIFORMS=1 GLADIO_SHADER_DEBUG=1 "
                + "DXVK_HUD=fps");
        OpenGLDriverSelection.applyEnvironment("Gladio", env);
        assertFalse(env.has("GALLIUM_DRIVER"));
        assertFalse(env.has("MESA_LOADER_DRIVER_OVERRIDE"));
        assertFalse(env.has("ZINK_DEBUG"));
        assertFalse(env.has("ZINK_DESCRIPTORS"));
        assertFalse(env.has("ZINK_INLINE_UNIFORMS"));
        assertEquals("/chosen/gladio", env.get("LD_LIBRARY_PATH"));
        assertEquals("1", env.get("GLADIO_SHADER_DEBUG"));
        assertEquals("fps", env.get("DXVK_HUD"));
    }

    @Test public void mesaDriversRetainTheirDefaultsAndUserSettings() {
        EnvVars zink = new EnvVars("ZINK_DEBUG=validation");
        OpenGLDriverSelection.applyEnvironment("wrapper", zink);
        assertEquals("zink", zink.get("MESA_LOADER_DRIVER_OVERRIDE"));
        assertEquals("validation", zink.get("ZINK_DEBUG"));
        EnvVars freedreno = new EnvVars("FD_MESA_DEBUG=nobin");
        OpenGLDriverSelection.applyEnvironment("freedreno", freedreno);
        assertEquals("kgsl", freedreno.get("MESA_LOADER_DRIVER_OVERRIDE"));
        assertEquals("nobin", freedreno.get("FD_MESA_DEBUG"));
        assertEquals("0", freedreno.get("vblank_mode"));
    }
}
