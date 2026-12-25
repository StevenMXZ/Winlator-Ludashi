package com.winlator.cmod.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class MsstylesResourcesTest {
    private byte[] fixture(boolean pe64) {
        ByteBuffer b = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x3c, 64); b.putInt(64, 0x4550); b.putShort(70, (short) 1);
        int optionalSize = pe64 ? 240 : 224;
        b.putShort(84, (short) optionalSize); b.putShort(88, (short) (pe64 ? 0x20b : 0x10b));
        b.putInt(88 + (pe64 ? 112 : 96) + 16, 0x1000);
        int section = 88 + optionalSize;
        b.putInt(section + 12, 0x1000); b.putInt(section + 16, 512); b.putInt(section + 20, 512);
        b.putShort(512 + 12, (short) 1);
        b.putInt(528, 0x80000080); b.putInt(532, 0x80000020);
        b.putShort(544 + 14, (short) 1);
        b.putInt(560, 1); b.putInt(564, 0x80000040);
        b.putShort(576 + 14, (short) 1);
        b.putInt(592, 1033); b.putInt(596, 0x60);
        b.putInt(608, 0x10a0); b.putInt(612, 10);
        b.putShort(640, (short) 10); b.position(642);
        b.put("COLORNAMES".getBytes(StandardCharsets.UTF_16LE));
        b.position(672); b.put("Blue\0".getBytes(StandardCharsets.UTF_16LE));
        return b.array();
    }

    @Test public void readsDefaultVariantFromNamedResourceInPe32AndPe64() {
        for (boolean pe64 : new boolean[]{false, true}) {
            byte[] file = fixture(pe64);
            assertEquals("Blue", MsstylesResources.firstName(file, "COLORNAMES"));
            assertNull(MsstylesResources.firstName(file, "SIZENAMES"));
        }
    }

    @Test public void truncatedAndCorruptResourcesFallBackWithoutCrashing() {
        byte[] file = fixture(false);
        for (int length = 0; length < file.length; length++)
            MsstylesResources.firstName(Arrays.copyOf(file, length), "COLORNAMES");
        ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).putInt(532, -1);
        assertNull(MsstylesResources.firstName(file, "COLORNAMES"));
    }
}
