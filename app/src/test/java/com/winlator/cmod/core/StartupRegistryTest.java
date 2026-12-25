package com.winlator.cmod.core;

import org.junit.Test;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.Assert.*;

public class StartupRegistryTest {
    private static final String KEY = "Software\\Wine\\X11 Driver";
    private static final String HEADER = "[Software\\\\Wine\\\\X11 Driver] 123\n#time=123\n";

    private Map<String, Map<String, String>> changes(String first, String second) {
        Map<String, Map<String, String>> result = new LinkedHashMap<>();
        Map<String, String> values = new LinkedHashMap<>();
        values.put("EmulateModelist", first);
        values.put("EmulateModeset", second);
        result.put(KEY, values);
        return result;
    }

    @Test public void unchangedRegistryIsIdentical() {
        String original = HEADER + "\"EmulateModelist\"=\"Y\"\n\"EmulateModeset\"=\"Y\"\n\n";
        assertEquals(original, StartupRegistry.rewrite(original, changes("Y", "Y")));
    }

    @Test public void replacesAndRemovesWithoutChangingOtherBytes() {
        String unrelated = "[Other] 1\n\"Custom\"=hex:01,02,\\\n  03,04\n\n";
        String original = HEADER + "\"EmulateModelist\"=\"N\"\n\"EmulateModeset\"=\"Y\"\n\n" + unrelated;
        assertEquals(HEADER + "\"EmulateModelist\"=\"Y\"\n\n" + unrelated,
                StartupRegistry.rewrite(original, changes("Y", null)));
    }

    @Test public void missingValuesUseOriginalEditor() {
        assertNull(StartupRegistry.rewrite(HEADER, changes("Y", null)));
        assertEquals(HEADER, StartupRegistry.rewrite(HEADER, changes(null, null)));
    }

    @Test public void unfamiliarTypesAndDuplicateSectionsUseOriginalEditor() {
        assertNull(StartupRegistry.rewrite(HEADER + "\"EmulateModelist\"=dword:00000001\n",
                changes("Y", null)));
        assertNull(StartupRegistry.rewrite(HEADER + HEADER, changes(null, null)));
    }
}
