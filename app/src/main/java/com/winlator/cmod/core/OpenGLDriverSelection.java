package com.winlator.cmod.core;

/** Stable persisted OpenGL identifiers and their launch environment. */
public final class OpenGLDriverSelection {
    private OpenGLDriverSelection() {}

    public static String normalize(String value) {
        if ("gladio".equalsIgnoreCase(value)) return "gladio";
        if ("freedreno".equalsIgnoreCase(value)) return "freedreno";
        return "zink";
    }

    public static void applyEnvironment(String value, EnvVars env) {
        String driver = normalize(value);
        env.remove("GALLIUM_DRIVER");
        if ("gladio".equals(driver)) {
            env.remove("MESA_LOADER_DRIVER_OVERRIDE");
            env.remove("ZINK_DESCRIPTORS");
            env.remove("ZINK_DEBUG");
            env.remove("ZINK_INLINE_UNIFORMS");
            return;
        }
        boolean freedreno = "freedreno".equals(driver);
        env.put("MESA_LOADER_DRIVER_OVERRIDE", freedreno ? "kgsl" : "zink");
        if (freedreno) {
            env.remove("ZINK_DESCRIPTORS");
            env.remove("ZINK_DEBUG");
            env.remove("ZINK_INLINE_UNIFORMS");
            if (!env.has("FD_MESA_DEBUG")) env.put("FD_MESA_DEBUG", "hiprio,sysmem");
            if (!env.has("vblank_mode")) env.put("vblank_mode", "0");
        } else {
            if (!env.has("ZINK_DESCRIPTORS")) env.put("ZINK_DESCRIPTORS", "lazy");
            if (!env.has("ZINK_DEBUG")) env.put("ZINK_DEBUG", "compact");
        }
    }
}
