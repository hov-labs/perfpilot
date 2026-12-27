package com.sic.proto.ui.ai;

import androidx.annotation.NonNull;

import com.sic.proto.domain.ai.HttpTransport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * {@link HttpURLConnection} transport for the layout advisor that can be aborted from another
 * thread: {@link #cancel()} disconnects the request in flight, so "Cancel" does not wait for the
 * network timeout. One transport per run.
 */
public final class CancellableHttpTransport implements HttpTransport {

    private final AtomicReference<HttpURLConnection> active = new AtomicReference<>();
    private volatile boolean cancelled;

    /** Aborts the request in flight (closing the socket off the calling thread). */
    public void cancel() {
        cancelled = true;
        HttpURLConnection conn = active.getAndSet(null);
        if (conn != null) {
            Thread t = new Thread(conn::disconnect, "gemini-cancel");
            t.setDaemon(true);
            t.start();
        }
    }

    @NonNull
    @Override
    public Response post(@NonNull String url, @NonNull Map<String, String> headers,
            @NonNull String body, int timeoutMs) throws IOException {
        if (cancelled) {
            throw new InterruptedIOException("cancelled");
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        active.set(conn);
        try {
            if (cancelled) {
                throw new InterruptedIOException("cancelled");
            }
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(Math.min(timeoutMs, MAX_CONNECT_TIMEOUT_MS));
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            for (Map.Entry<String, String> h : headers.entrySet()) {
                conn.setRequestProperty(h.getKey(), h.getValue());
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in == null) {
                return new Response(code, "");
            }
            try (InputStream stream = in) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int n;
                while ((n = stream.read(chunk)) != -1) {
                    if (buf.size() + n > MAX_RESPONSE_BYTES) {
                        throw new IOException("Response too large");
                    }
                    buf.write(chunk, 0, n);
                }
                return new Response(code, new String(buf.toByteArray(), StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            if (cancelled) {
                throw new InterruptedIOException("cancelled");
            }
            throw e;
        } finally {
            active.compareAndSet(conn, null);
            conn.disconnect();
        }
    }
}
