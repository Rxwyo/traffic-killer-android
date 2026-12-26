package com.traffickiller;

import java.io.IOException;
import java.security.cert.CertificateException;
import javax.net.ssl.SSLPeerUnverifiedException;

final class RetryPolicy {
    private int delaySeconds = 1;

    int nextDelayMillis() {
        int delay = delaySeconds;
        delaySeconds = Math.min(30, delay * 2);
        return delay * 1000;
    }

    void reset() { delaySeconds = 1; }

    static boolean transientStatus(int code) {
        return code == 408 || code == 500 || code == 502 || code == 503 || code == 504;
    }

    static boolean transientFailure(IOException e) {
        if (e instanceof SSLPeerUnverifiedException) return false;
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException) return false;
        }
        return true;
    }
}
