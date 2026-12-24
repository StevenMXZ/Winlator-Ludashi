package com.winlator.cmod.core;

import java.util.HashMap;
import java.util.Map;

public class EnvironmentManager {
    private static final Map<String, String> envVars = new HashMap<>();

    public static synchronized Map<String, String> setEnvVars(String[] envp) {
        Map<String, String> parsed = new HashMap<>();
        if (envp != null) {
            for (String entry : envp) {
                if (entry == null) continue;
                String[] parts = entry.split("=", 2);
                if (parts.length == 2) {
                    parsed.put(parts[0], parts[1]);
                }
            }
        }
        envVars.clear();
        envVars.putAll(parsed);
        return parsed;
    }

    public static synchronized Map<String, String> getEnvVars() {
        return new HashMap<>(envVars);
    }
}
