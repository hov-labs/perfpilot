package com.sic.proto.domain.ai;

import androidx.annotation.NonNull;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Minimal HTTP POST seam so the layout advisor can be tested with a fake (no real network in unit
 * tests). {@link #DEFAULT} uses {@link HttpURLConnection}. Pure Java.
 */
public interface HttpTransport {

    /** Status code and body of a response. */
    final class Response {
        public final int code;
        @NonNull
        public final String body;

        public Response(int code, @NonNull String body) {
            this.code = code;
            this.body = body;
        }
    }

    /**
     * Posts {@code body} (UTF-8) with the given headers. Throws on network errors and timeouts
     * ({@link java.net.SocketTimeoutException}); HTTP error codes come back as a response.
     */
    @NonNull
    Response post(@NonNull String url, @NonNull Map<String, String> headers, @NonNull String body,
            int timeoutMs) throws IOException;

    /** Largest response body read (protects memory against a runaway server). */
    int MAX_RESPONSE_BYTES = 1 << 20;

    /** A server that cannot be reached is given up sooner than one that is thinking. */
    int MAX_CONNECT_TIMEOUT_MS = 15_000;

    /** {@link HttpURLConnection} implementation. */
    HttpTransport DEFAULT = (url, headers, body, timeoutMs) -> {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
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
        } finally {
            conn.disconnect();
        }
    };
}
