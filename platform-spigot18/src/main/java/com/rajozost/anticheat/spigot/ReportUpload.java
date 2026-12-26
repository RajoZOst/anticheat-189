package com.rajozost.anticheat.spigot;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Sends one gzipped report: to a Discord webhook as a message with the file attached ({@code multipart/form-data},
 * {@code payload_json} + {@code files[0]}), to any other endpoint as the raw body ({@code application/gzip}, file
 * name in {@code X-Cryon-Report}). Blocking: only on the report thread. The URL is never put in an exception message
 * or log line (it holds the webhook's secret).
 */
final class ReportUpload {

    private static final int READ_TIMEOUT_MS = 60_000;
    private static final String BOUNDARY = "----cryon-report-7d1f3a9c";

    private ReportUpload() {
    }

    /** {@code discord.com}/{@code discordapp.com} (also canary/ptb) {@code /api/webhooks/...}. */
    static boolean discord(String url) {
        try {
            URL u = new URL(url);
            String host = u.getHost().toLowerCase(Locale.ROOT);
            boolean discordHost = host.equals("discord.com") || host.equals("discordapp.com")
                    || host.endsWith(".discord.com") || host.endsWith(".discordapp.com");
            return discordHost && u.getPath().startsWith("/api/webhooks/");
        } catch (IOException e) {
            return false;
        }
    }

    /** The Discord body: {@code message} as content (no mentions resolved), {@code file} attached. */
    static byte[] discordBody(String message, String fileName, byte[] file) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream(file.length + 1024);
            String json = "{\"content\":\"" + json(message) + "\",\"allowed_mentions\":{\"parse\":[]}}";
            part(b, "payload_json", null, "application/json");
            b.write(json.getBytes(StandardCharsets.UTF_8));
            b.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            part(b, "files[0]", fileName, "application/gzip");
            b.write(file);
            b.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII));
            return b.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void part(ByteArrayOutputStream b, String name, String fileName, String type) throws IOException {
        String head = "--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + name + "\""
                + (fileName == null ? "" : "; filename=\"" + fileName.replace("\"", "") + "\"")
                + "\r\nContent-Type: " + type + "\r\n\r\n";
        b.write(head.getBytes(StandardCharsets.UTF_8));
    }

    static String json(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        return b.toString();
    }

    /**
     * Posts the report; returns the HTTP status (2xx: done). Throws with a message that never names the URL.
     */
    static int send(String url, String message, String fileName, byte[] gzip) throws IOException {
        boolean discord = discord(url);
        byte[] body = discord ? discordBody(message, fileName, gzip) : gzip;
        return (discord
                ? HttpPost.send(url, body, READ_TIMEOUT_MS, "Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                : HttpPost.send(url, body, READ_TIMEOUT_MS, "Content-Type", "application/gzip", "X-Cryon-Report",
                        fileName)).code;
    }
}
