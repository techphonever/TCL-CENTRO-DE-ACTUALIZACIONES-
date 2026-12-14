package net.sideload.tclupdate;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

/** Cliente HTTP minimo con redirecciones manuales y descarga con progreso. */
public final class Net {

    public interface Progress {
        void onProgress(long done, long total, long bytesPerSecond);
    }

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 14; TCL) AppleWebKit/537.36 (KHTML, like Gecko) TCLUpdateCenter/1.0";

    private Net() {}

    static HttpURLConnection open(String url, int timeoutMs) throws IOException {
        return open(url, timeoutMs, null);
    }

    static HttpURLConnection open(String url, int timeoutMs, String range) throws IOException {
        String current = url;
        for (int i = 0; i < 8; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(current).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(Math.max(timeoutMs, 30000));
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Connection", "close");
            if (range != null && !range.isEmpty()) {
                c.setRequestProperty("Range", range);
            }
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("Redireccion sin Location");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            return c;
        }
        throw new IOException("Demasiadas redirecciones");
    }

    public static String getString(String url, int timeoutMs) throws IOException {
        HttpURLConnection c = open(url, timeoutMs);
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = readAll(in);
            if (code >= 400) throw new IOException("HTTP " + code);
            return body;
        } finally {
            c.disconnect();
        }
    }

    /** Devuelve {urlFinal, contentType, contentLength}. */
    public static String[] probe(String url, int timeoutMs) throws IOException {
        HttpURLConnection c = open(url, timeoutMs, "bytes=0-0");
        try {
            return new String[]{
                    c.getURL().toString(),
                    String.valueOf(c.getContentType()),
                    String.valueOf(c.getContentLengthLong())
            };
        } finally {
            c.disconnect();
        }
    }

    public static String download(String url, File out, Progress progress) throws IOException {
        HttpURLConnection c = open(url, 30000);
        try {
            int code = c.getResponseCode();
            if (code >= 400) throw new IOException("HTTP " + code);
            String type = String.valueOf(c.getContentType()).toLowerCase(Locale.ROOT);
            long total = c.getContentLengthLong();
            if (type.contains("text/html") && total < 5_000_000) {
                String body = readAll(c.getInputStream());
                throw new IOException("El servidor devolvio HTML en vez del archivo: "
                        + body.substring(0, Math.min(160, body.length())));
            }

            MessageDigest md5;
            try {
                md5 = MessageDigest.getInstance("MD5");
            } catch (Exception e) {
                throw new IOException("MD5 no disponible");
            }

            long done = 0;
            long lastTime = System.currentTimeMillis();
            long lastBytes = 0;
            byte[] buf = new byte[128 * 1024];

            try (InputStream in = new BufferedInputStream(c.getInputStream(), 128 * 1024);
                 FileOutputStream fos = new FileOutputStream(out)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    fos.write(buf, 0, n);
                    md5.update(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastTime >= 500) {
                        long bps = (done - lastBytes) * 1000L / Math.max(1L, now - lastTime);
                        if (progress != null) progress.onProgress(done, total, bps);
                        lastTime = now;
                        lastBytes = done;
                    }
                }
            }
            if (progress != null) progress.onProgress(done, total, 0);

            StringBuilder hex = new StringBuilder();
            for (byte b : md5.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } finally {
            c.disconnect();
        }
    }

    static void copy(InputStream in, OutputStream out, Progress progress, long total) throws IOException {
        long done = 0;
        long lastTime = System.currentTimeMillis();
        long lastBytes = 0;
        byte[] buf = new byte[256 * 1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            done += n;
            long now = System.currentTimeMillis();
            if (now - lastTime >= 500) {
                long bps = (done - lastBytes) * 1000L / Math.max(1L, now - lastTime);
                if (progress != null) progress.onProgress(done, total, bps);
                lastTime = now;
                lastBytes = done;
            }
        }
        if (progress != null) progress.onProgress(done, total, 0);
    }

    static String readAll(InputStream in) throws IOException {
        if (in == null) return "";
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toString("UTF-8");
    }
}
