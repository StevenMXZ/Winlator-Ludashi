package com.winlator.cmod.core;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class WineServiceRegistryTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static Map<String, Integer> desired() {
        Map<String, Integer> services = new HashMap<>();
        services.put("Ndis", 2);
        services.put("nsiproxy", 3);
        services.put("winebus", 2);
        services.put("RpcSs", 4);
        return services;
    }

    @Test public void rewritesExistingServicesAcrossSetsWithoutTouchingOtherData() {
        String original = "WINE REGISTRY Version 2\r\n\r\n"
                + "[System\\\\CurrentControlSet\\\\Services\\\\NDIS] 123\r\n#time=123\r\n\"Start\"=dword:00000004\r\n\r\n"
                + "[System\\\\ControlSet001\\\\Services\\\\nsiproxy]\r\n\"Start\"=dword:00000004\r\n\r\n"
                + "[System\\\\ControlSet002\\\\Services\\\\winebus]\r\n\"ImagePath\"=\"winebus.sys\"\r\n\r\n"
                + "[System\\\\ControlSet002\\\\Services\\\\winebus\\\\Parameters]\r\n\"Start\"=dword:00000009\r\n\r\n"
                + "[Unrelated]\r\n\"Start\"=dword:00000001\r\n";
        String updated = WineServiceRegistry.rewrite(original, desired());
        assertEquals(original.replaceFirst("00000004", "00000002")
                .replaceFirst("00000004", "00000003")
                .replace("\"ImagePath\"=\"winebus.sys\"\r\n", "\"ImagePath\"=\"winebus.sys\"\r\n\"Start\"=dword:00000002\r\n"), updated);
        assertFalse(updated.contains("RpcSs"));
        assertSame(updated, WineServiceRegistry.rewrite(updated, desired()));
    }

    @Test public void emptyAndLastSectionsReceiveStartWithoutMergingHeaders() {
        String original = "[System\\\\CurrentControlSet\\\\Services\\\\Ndis]\n"
                + "[System\\\\ControlSet001\\\\Services\\\\RpcSs]";
        String expected = "[System\\\\CurrentControlSet\\\\Services\\\\Ndis]\n\"Start\"=dword:00000002\n"
                + "[System\\\\ControlSet001\\\\Services\\\\RpcSs]\n\"Start\"=dword:00000004\n";
        assertEquals(expected, WineServiceRegistry.rewrite(original, desired()));
    }

    @Test public void unchangedRegistryRetainsBytesAndTimestamp() throws Exception {
        File file = temporary.newFile("system.reg");
        byte[] original = ("[System\\\\CurrentControlSet\\\\Services\\\\Ndis]\n\"Start\"=dword:00000002\n"
                + "[Unrelated]\n\"Name\"=\"\u00e9\"\n").getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), original);
        assertTrue(file.setLastModified(1000000000000L));
        long before = file.lastModified();
        WineServiceRegistry.apply(file, desired());
        assertEquals(before, file.lastModified());
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        Map<String, Integer> changed = desired();
        changed.put("Ndis", 4);
        WineServiceRegistry.apply(file, changed);
        assertArrayEquals(new String(original, StandardCharsets.UTF_8).replace("00000002", "00000004")
                .getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file.toPath()));
    }
}
