package com.winlator.cmod.widget;

import java.io.File;
import java.io.RandomAccessFile;
import java.io.IOException;
import java.util.ArrayList;

/** Reuses open descriptors and a byte buffer. Inaccessible sensors stay unavailable. */
final class HudFrequencyReader implements AutoCloseable {
    private final ArrayList<RandomAccessFile> cpu = new ArrayList<>();
    private RandomAccessFile gpu;
    private final byte[] bytes = new byte[64];
    private boolean discovered;
    boolean cpuRequested;
    private RandomAccessFile open(String path) {
        try { return new RandomAccessFile(path, "r"); } catch (IOException ignored) { return null; }
    }
    private void discover() {
        discovered = true;
        File[] policies = new File("/sys/devices/system/cpu/cpufreq").listFiles();
        if (policies != null) for (File policy : policies) {
            if (!policy.getName().startsWith("policy")) continue;
            RandomAccessFile file = open(policy + "/cpuinfo_cur_freq");
            if (file != null) cpu.add(file);
        }
        if (cpu.isEmpty() && policies != null) {
            cpuRequested = true;
            for (File policy : policies) if (policy.getName().startsWith("policy")) {
                RandomAccessFile file = open(policy + "/scaling_cur_freq");
                if (file != null) cpu.add(file);
            }
        }
        gpu = open("/sys/class/kgsl/kgsl-3d0/gpuclk");
        if (gpu == null) gpu = open("/sys/class/kgsl/kgsl-3d0/devfreq/cur_freq");
    }
    private long read(RandomAccessFile file) {
        if (file == null) return -1;
        try {
            file.seek(0); int size = file.read(bytes); long value = 0;
            int i = 0;
            while (i < size && bytes[i] >= '0' && bytes[i] <= '9') value = value * 10 + bytes[i++] - '0';
            return i > 0 && value > 0 ? value : -1;
        } catch (IOException ignored) { return -1; }
    }
    long cpuKhz() {
        if (!discovered) discover();
        long maximum = -1;
        for (int i = 0; i < cpu.size(); i++) maximum = Math.max(maximum, read(cpu.get(i)));
        return maximum;
    }
    long gpuHz() { if (!discovered) discover(); return read(gpu); }
    @Override public void close() {
        for (RandomAccessFile file : cpu) try { file.close(); } catch (IOException ignored) {}
        cpu.clear();
        if (gpu != null) try { gpu.close(); } catch (IOException ignored) {}
        gpu = null; discovered = false; cpuRequested = false;
    }
}
