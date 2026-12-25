package com.winlator.cmod.container;

import com.winlator.cmod.core.EnvVars;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class FastYieldEnvironmentMigrationTest {
    @Test public void newContainersDefaultToFastYield() {
        assertEquals("1", new EnvVars(Container.DEFAULT_ENV_VARS).get("WINE_FAST_YIELD"));
    }

    @Test public void legacyContainerGetsVisibleDefaultOnlyOnce() throws Exception {
        JSONObject data = new JSONObject().put("envVars", "WINEESYNC=1");
        assertTrue(Container.migrateFastYieldEnvironment(data));
        assertEquals("WINEESYNC=1 WINE_FAST_YIELD=1", data.getString("envVars"));

        data.put("envVars", "WINEESYNC=1");
        assertFalse(Container.migrateFastYieldEnvironment(data));
        assertEquals("WINEESYNC=1", data.getString("envVars"));
    }

    @Test public void existingExplicitValuesArePreserved() throws Exception {
        for (String value : new String[]{"0", "1", "2"}) {
            String vars = "WINE_FAST_YIELD=" + value + " WINEESYNC=1";
            JSONObject data = new JSONObject().put("envVars", vars);
            assertTrue(Container.migrateFastYieldEnvironment(data));
            assertEquals(vars, data.getString("envVars"));
        }
    }
}
