package com.traffickiller;

import org.junit.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class TrafficBudgetTest {
    @Test public void limits() {
        assertEquals(0, TrafficBudget.parseLimit(" "));
        assertEquals(0, TrafficBudget.parseLimit("0.0"));
        assertEquals(536870912L, TrafficBudget.parseLimit(".5"));
        assertEquals(10737418L, TrafficBudget.parseLimit("0.01"));
        for (String value : new String[]{"-1", ".", "NaN", "0.0000000001", "1e100"}) {
            assertThrows(IllegalArgumentException.class, () -> TrafficBudget.parseLimit(value));
        }
        assertThrows(ArithmeticException.class, () -> TrafficBudget.parseLimit("999999999999"));
    }

    @Test public void urls() {
        assertTrue(TrafficBudget.validUrl("https://example.org/test?size=1"));
        assertTrue(TrafficBudget.validUrl("http://127.0.0.1:8080/"));
        for (String value : new String[]{null, "httpx://host", "http://", "http://host:65536", "file:///tmp"}) {
            assertFalse(TrafficBudget.validUrl(value));
        }
    }

    @Test public void shortReadAndFailureReturnUnusedBytes() throws IOException {
        TrafficBudget b = new TrafficBudget(7);
        byte[] buf = new byte[10];
        assertEquals(2, b.read(new ByteArrayInputStream(new byte[2]), buf));
        assertThrows(IOException.class, () -> b.read(new InputStream() {
            public int read() throws IOException { throw new IOException(); }
        }, buf));
        assertEquals(-1, b.read(new ByteArrayInputStream(new byte[0]), buf));
        assertEquals(5, b.read(new ByteArrayInputStream(buf), buf));
        assertTrue(b.stopped());
    }

    @Test public void stoppedSessionIgnoresLateReads() throws IOException {
        TrafficBudget b = new TrafficBudget(0);
        byte[] buf = new byte[10];
        b.read(new ByteArrayInputStream(buf) {
            @Override public int read(byte[] dst, int off, int len) {
                b.stop();
                return len;
            }
        }, buf);
        assertEquals(0, b.total());
        assertEquals(-1, b.read(new ByteArrayInputStream(buf), buf));
    }

    @Test(timeout=10000) public void concurrentReadsRespectActualLimit() throws Exception {
        int limit = 1000003;
        TrafficBudget b = new TrafficBudget(limit);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> tasks = new ArrayList<>();
            byte[] source = new byte[limit + 1];
            for (int i = 0; i < 8; i++) {
                tasks.add(pool.submit(() -> {
                    InputStream input = new ByteArrayInputStream(source);
                    byte[] buf = new byte[1024];
                    while (b.read(input, buf) > 0) { }
                    return source.length - input.available();
                }));
            }
            int actual = 0;
            for (Future<Integer> task : tasks) actual += task.get();
            assertEquals(limit, actual);
            assertEquals(limit, b.total());
            assertTrue(b.stopped());
        } finally {
            pool.shutdownNow();
        }
    }
}
