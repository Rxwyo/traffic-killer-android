package com.traffickiller;

import org.junit.Test;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.security.cert.CertificateException;
import javax.net.ssl.SSLHandshakeException;
import static org.junit.Assert.*;

public class RetryPolicyTest {
    @Test public void delaysAreBoundedAndResetAfterProgress() {
        RetryPolicy policy = new RetryPolicy();
        for (int t : new int[]{1, 2, 4, 8, 16, 30, 30}) {
            assertEquals(t * 1000, policy.nextDelayMillis());
        }
        policy.reset();
        assertEquals(1000, policy.nextDelayMillis());
    }

    @Test public void distinguishTemporaryFailures() {
        assertTrue(RetryPolicy.transientStatus(503));
        assertFalse(RetryPolicy.transientStatus(403));
        assertFalse(RetryPolicy.transientStatus(404));
        assertFalse(RetryPolicy.transientStatus(429));
        assertTrue(RetryPolicy.transientFailure(new SocketTimeoutException()));
        assertTrue(RetryPolicy.transientFailure(new java.net.ProtocolException("unexpected end of stream")));
        IOException cert = new SSLHandshakeException("untrusted");
        cert.initCause(new CertificateException());
        assertFalse(RetryPolicy.transientFailure(cert));
    }
}
