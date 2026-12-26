package com.traffickiller;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;

final class TrafficBudget {
    private final long limit;
    private long reserved;
    private long total;
    private volatile boolean stopped;

    TrafficBudget(long limit) {
        if (limit < 0) throw new IllegalArgumentException();
        this.limit = limit;
    }

    static long parseLimit(String text) {
        String value = text.trim();
        if (value.isEmpty()) return 0;
        if (!value.matches("[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+")) throw new IllegalArgumentException();
        BigDecimal gb = new BigDecimal(value);
        long bytes = gb.multiply(BigDecimal.valueOf(1L << 30))
                .setScale(0, RoundingMode.DOWN).longValueExact();
        if (bytes == 0 && gb.signum() != 0) throw new IllegalArgumentException();
        return bytes;
    }

    static boolean validUrl(String text) {
        if (text == null) return false;
        try {
            URI uri = URI.create(text);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getPort() <= 65535 && uri.getPort() != 0;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    synchronized long total() { return total; }
    synchronized void stop() { stopped = true; }
    boolean stopped() { return stopped; }

    // 在读取前预留额度，网络 I/O 不占锁。短读、EOF 和异常都会归还剩余额度。
    int read(InputStream input, byte[] buffer) throws IOException {
        int size;
        synchronized (this) {
            if (stopped) return -1;
            size = limit == 0 ? buffer.length : (int) Math.min(buffer.length, limit - total - reserved);
            if (size == 0) return 0;
            reserved += size;
        }
        int count = 0;
        try {
            count = input.read(buffer, 0, size);
            return count;
        } finally {
            synchronized (this) {
                reserved -= size;
                if (!stopped && count > 0) {
                    total += count;
                    if (total == limit) stopped = true;
                }
            }
        }
    }
}
