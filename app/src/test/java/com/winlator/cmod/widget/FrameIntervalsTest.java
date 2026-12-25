package com.winlator.cmod.widget;
import org.junit.Test;
import static org.junit.Assert.*;

public class FrameIntervalsTest {
    @Test public void keepsActualIntervalsAndOutliersAcrossWrap() {
        FrameIntervals history = new FrameIntervals();
        long ns = 1_000_000_000;
        for (int i = 0; i < 151; i++) { history.add(ns); ns += i == 145 ? 90_000_000 : 10_000_000; }
        float[] result = new float[120];
        assertEquals(120, history.snapshot(result, ns));
        assertEquals(10.6667f, history.mean, .001f);
        assertEquals(10f, history.p99, .001f);
        assertTrue(history.jitter > 7);
        assertEquals(90f, result[115], 0f);
        assertEquals(0, history.snapshot(result, ns + 3_000_000_000L));
    }
    @Test public void pauseAndOutOfOrderFeedbackDoNotCreateInventedIntervals() {
        FrameIntervals history = new FrameIntervals();
        float[] result = new float[120];
        history.add(1_000_000_000); history.add(1_016_000_000); history.add(1_015_000_000);
        assertEquals(1, history.snapshot(result, 1_020_000_000));
        assertEquals(16f, history.mean, 0f);
        history.add(4_000_000_000L);
        assertEquals(0, history.snapshot(result, 4_001_000_000L));
        history.add(4_020_000_000L);
        assertEquals(1, history.snapshot(result, 4_021_000_000L));
        assertEquals(20f, history.mean, 0f);
    }
    @Test public void missingPresentationRecordsBreakTheGraphAndInvalidateSummaries() {
        FrameIntervals history = new FrameIntervals();
        float[] result = new float[120];
        history.add(1_000_000_000); history.add(1_016_000_000);
        history.add(-1_116_000_000); history.add(1_132_000_000);
        assertEquals(3, history.snapshot(result, 1_140_000_000));
        assertEquals(16f, result[0], 0f);
        assertTrue(Float.isNaN(result[1]));
        assertEquals(16f, result[2], 0f);
        assertTrue(Float.isNaN(history.mean));
        assertTrue(Float.isNaN(history.p99));
        assertTrue(Float.isNaN(history.jitter));
        long ns = 1_132_000_000;
        for (int i = 0; i < 120; i++) { ns += 16_000_000; history.add(ns); }
        assertEquals(120, history.snapshot(result, ns));
        assertEquals(16f, history.mean, 0f);
        assertEquals(0f, history.jitter, 0f);
    }
    @Test public void consecutiveActualStutterIsNeverDiscarded() {
        FrameIntervals history = new FrameIntervals();
        history.add(-1_000_000_000); history.add(1_100_000_000);
        assertEquals(1, history.snapshot(new float[120], 1_110_000_000));
        assertEquals(100f, history.mean, 0f);
        assertEquals(100f, history.p99, 0f);
    }
}
