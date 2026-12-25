package com.winlator.cmod.widget;

import java.util.Arrays;

/** Bounded timestamp history. All statistics use intervals between real events. */
final class FrameIntervals {
    final float[] intervals = new float[120];
    private final float[] sorted = new float[120];
    int count, next;
    private long last, revision, snapshotRevision = -1;
    float mean, p99, jitter;
    synchronized void reset() { count = next = 0; last = 0; revision++; }
    synchronized void add(long ns) {
        if (ns < 0) {
            ns = -ns;
            if (count > 0) {
                intervals[next] = Float.NaN;
                next = (next + 1) % intervals.length;
                count = Math.min(count + 1, intervals.length);
            }
            last = 0;
        }
        if (ns <= last) return;
        long delta = ns - last;
        if (last != 0 && delta < 2_000_000_000L) {
            intervals[next] = delta / 1_000_000f;
            next = (next + 1) % intervals.length;
            count = Math.min(count + 1, intervals.length);
        } else if (last != 0) { count = next = 0; }
        last = ns; revision++;
    }
    synchronized int snapshot(float[] output, long now) {
        if (last == 0 || now - last > 2_000_000_000L) return 0;
        double sum = 0, squares = 0;
        for (int i = 0; i < count; i++) {
            float value = intervals[(next - count + intervals.length + i) % intervals.length];
            output[i] = sorted[i] = value;
            sum += value; squares += value * value;
        }
        if (count == 0) return 0;
        if (revision == snapshotRevision) return count;
        snapshotRevision = revision;
        // NaN gap markers keep the graph discontinuous and invalidate summaries
        // until the incomplete portion leaves this bounded measurement window.
        if (Double.isNaN(sum)) { mean = p99 = jitter = Float.NaN; return count; }
        mean = (float) (sum / count);
        jitter = (float) Math.sqrt(Math.max(0, squares / count - mean * mean));
        Arrays.sort(sorted, 0, count);
        p99 = sorted[(int) Math.ceil(count * .99) - 1];
        return count;
    }
}
