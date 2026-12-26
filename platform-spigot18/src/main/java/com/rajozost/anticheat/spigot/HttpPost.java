package com.rajozost.anticheat.spigot;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpRetryException;
import java.net.HttpURLConnection;
import java.net.URL;

/** One blocking HTTP POST to a secret address: neither an exception nor the answer ever names the URL. */
final class HttpPost {

    private static final int CONNECT_TIMEOUT_MS = 10_000;

    /** What the server answered. */
    static final class Answer {
        final int code;
        /** Seconds until the next request is allowed ({@code Retry-After}, or a used-up Discord limit); 0: now. */
        final double waitSeconds;

        Answer(int code, double waitSeconds) {
            this.code = code;
            this.waitSeconds = waitSeconds;
        }

        boolean ok() {
            return code / 100 == 2;
        }
    }

    private HttpPost() {
    }

    /** {@code headers}: names and values in turn. */
    static Answer send(String url, byte[] body, int readTimeoutMs, String... headers) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(readTimeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("User-Agent", "Cryon-AntiCheat");
            for (int i = 0; i < headers.length; i += 2) {
                c.setRequestProperty(headers[i], headers[i + 1]);
            }
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            double wait = waitSeconds(c);
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                byte[] skip = new byte[1024];
                while (in.read(skip) > 0) {
                    // Drained so the connection can be reused; the body is never logged (it may echo the URL).
                }
                in.close();
            }
            return new Answer(code, wait);
        } catch (HttpRetryException e) {
            return new Answer(e.responseCode(), 0.0D); // a 401 that asks for a password
        } catch (IOException e) {
            throw new IOException(e.getClass().getSimpleName());
        } finally {
            if (c != null) {
                c.disconnect();
            }
        }
    }

    private static double waitSeconds(HttpURLConnection c) {
        double wait = seconds(c.getHeaderField("Retry-After"));
        return "0".equals(c.getHeaderField("X-RateLimit-Remaining"))
                ? Math.max(wait, seconds(c.getHeaderField("X-RateLimit-Reset-After"))) : wait;
    }

    private static double seconds(String header) {
        try {
            double s = header == null ? 0.0D : Double.parseDouble(header.trim());
            return s > 0.0D ? Math.min(s, 3600.0D) : 0.0D;
        } catch (NumberFormatException e) {
            return 0.0D; // a date
        }
    }
}
