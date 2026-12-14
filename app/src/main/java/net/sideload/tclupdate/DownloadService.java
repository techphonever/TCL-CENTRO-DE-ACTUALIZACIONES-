package net.sideload.tclupdate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipFile;

/** Descarga en primer plano con reanudacion, hashes y validacion del ZIP. */
public class DownloadService extends Service {

    public static final String ACTION_START = "net.sideload.tclupdate.START";
    public static final String ACTION_CANCEL = "net.sideload.tclupdate.CANCEL";
    public static final String ACTION_PAUSE = "net.sideload.tclupdate.PAUSE";
    public static final String ACTION_RESUME = "net.sideload.tclupdate.RESUME";

    public static final String EXTRA_URL = "url";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_MD5 = "md5";
    public static final String EXTRA_SHA256 = "sha256";
    public static final String EXTRA_SIZE = "size";
    public static final String EXTRA_URI = "uri";
    public static final String EXTRA_PATH = "path";

    /** Estado compartido con la actividad (mismo proceso). */
    public static volatile boolean running;
    public static volatile boolean finished;
    public static volatile boolean finishedOk;
    public static volatile long done;
    public static volatile long total;
    public static volatile String phase = "";
    public static volatile String error = "";
    public static volatile String resultPath = "";
    public static volatile String resultMd5 = "";
    public static volatile String resultSha256 = "";
    public static volatile String zipInfo = "";
    public static volatile boolean toUri;
    public static volatile boolean paused;

    private static final int NOTIF_ID = 42;
    private static final String CHANNEL = "firmware_download";

    private volatile boolean cancelRequested;
    private Thread worker;
    private NotificationManager nm;
    private String lastNotifiedText = "";

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(
                CHANNEL, "Descarga de firmware", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Progreso de la descarga del firmware TCL");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_CANCEL.equals(intent.getAction())) {
            cancelRequested = true;
            paused = false;
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(intent.getAction())) {
            paused = true;
            phase = "En pausa";
            lastNotifiedText = "";
            notifyProgress();
            return START_NOT_STICKY;
        }
        if (ACTION_RESUME.equals(intent.getAction())) {
            paused = false;
            phase = "Descargando";
            lastNotifiedText = "";
            notifyProgress();
            return START_NOT_STICKY;
        }

        String url = intent.getStringExtra(EXTRA_URL);
        String name = intent.getStringExtra(EXTRA_NAME);
        String md5 = intent.getStringExtra(EXTRA_MD5);
        String sha = intent.getStringExtra(EXTRA_SHA256);
        long size = intent.getLongExtra(EXTRA_SIZE, -1);
        String uri = intent.getStringExtra(EXTRA_URI);
        String path = intent.getStringExtra(EXTRA_PATH);

        // Evita que dos pulsaciones (o una notificacion repetida) lancen dos descargas
        // simultaneas sobre el mismo archivo.
        if (running && worker != null && worker.isAlive()) {
            return START_NOT_STICKY;
        }

        startForeground(NOTIF_ID, buildNotification("Preparando descarga...", 0, 0),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);

        resetState();
        running = true;
        phase = "Conectando...";

        worker = new Thread(() -> {
            if (uri != null && !uri.isEmpty()) {
                downloadUri(android.net.Uri.parse(uri), url, name, md5, sha, size);
            } else if (path != null && !path.isEmpty()) {
                download(url, new File(path), name, md5, sha, size);
            } else {
                download(url, null, name, md5, sha, size);
            }
        }, "firmware-dl");
        worker.start();
        return START_NOT_STICKY;
    }

    private void resetState() {
        finished = false;
        finishedOk = false;
        done = 0;
        total = -1;
        error = "";
        resultPath = "";
        resultMd5 = "";
        resultSha256 = "";
        zipInfo = "";
        toUri = false;
        paused = false;
        cancelRequested = false;
        lastNotifiedText = "";
    }

    private void download(String url, File explicitTarget, String name,
                          String expectMd5, String expectSha, long expectSize) {
        File target = null;
        try {
            if (url == null || url.isEmpty()) throw new IOException("URL vacia");
            if (name == null || name.isEmpty()) name = "firmware.zip";

            if (explicitTarget != null) {
                target = explicitTarget;
                File parent = target.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IOException("No se pudo crear la carpeta del USB");
                }
            } else {
                File base = getExternalFilesDir(null);
                if (base == null) base = getFilesDir();
                File dir = new File(base, "firmware");
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("No se pudo crear la carpeta");
                target = new File(dir, name);
            }
            File part = new File(target.getAbsolutePath() + ".part");

            if (target.exists() && expectSize > 0 && target.length() == expectSize) {
                finish(target, expectMd5, expectSha);
                return;
            }

            long have = part.exists() ? part.length() : 0;
            if (expectSize > 0 && have > expectSize) {
                // resto corrupto
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                have = 0;
            }

            HttpURLConnection c = Net.open(url, 30000,
                    have > 0 ? "bytes=" + have + "-" : null);
            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                c.disconnect();
                throw e;
            }

            boolean append = false;
            if (code == 206) {
                append = true;
            } else if (code >= 200 && code < 300) {
                have = 0;
            } else if (code == 416) {
                // el .part ya esta completo
                c.disconnect();
                if (!part.renameTo(target)) throw new IOException("No se pudo renombrar el archivo");
                finish(target, expectMd5, expectSha);
                return;
            } else {
                c.disconnect();
                throw new IOException("HTTP " + code);
            }

            long len = c.getContentLengthLong();
            total = have + (len > 0 ? len : (expectSize > 0 ? expectSize : -1));
            done = have;

            byte[] buf = new byte[256 * 1024];
            long lastNotif = 0;
            try (InputStream in = new BufferedInputStream(c.getInputStream(), 256 * 1024);
                 FileOutputStream fos = new FileOutputStream(part, append)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelRequested) throw new IOException("Descarga cancelada");
                    awaitResume();
                    if (expectSize > 0 && done >= expectSize) break;
                    int w = n;
                    if (expectSize > 0 && done + n > expectSize) {
                        w = (int) (expectSize - done);
                    }
                    fos.write(buf, 0, w);
                    done += w;
                    long now = System.currentTimeMillis();
                    if (now - lastNotif > 800) {
                        lastNotif = now;
                        notifyProgress();
                    }
                }
            } finally {
                c.disconnect();
            }

            if (expectSize > 0 && part.length() != expectSize) {
                throw new IOException("Tamano incompleto: " + part.length() + " de " + expectSize);
            }
            if (!part.renameTo(target)) throw new IOException("No se pudo renombrar el archivo");

            phase = "Verificando...";
            notifyProgress();
            finish(target, expectMd5, expectSha);
        } catch (Exception e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            finished = true;
            finishedOk = false;
            running = false;
            phase = "Error";
            notifyProgress();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    /** Descarga directamente al USB elegido por SAF (sin pasar por el almacenamiento interno). */
    private void downloadUri(android.net.Uri uri, String url, String name,
                             String expectMd5, String expectSha, long expectSize) {
        HttpURLConnection c = null;
        java.io.OutputStream out = null;
        try {
            if (url == null || url.isEmpty()) throw new IOException("URL vacia");
            toUri = true;

            c = Net.open(url, 30000, null);
            int code = c.getResponseCode();
            if (code >= 400) throw new IOException("HTTP " + code);
            long len = c.getContentLengthLong();
            total = len > 0 ? len : expectSize;

            MessageDigest md5 = MessageDigest.getInstance("MD5");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");

            out = getContentResolver().openOutputStream(uri, "w");
            if (out == null) throw new IOException("No se pudo abrir el archivo en el USB");

            byte[] buf = new byte[256 * 1024];
            long last = 0;
            try (InputStream in = new BufferedInputStream(c.getInputStream(), 256 * 1024)) {
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (cancelRequested) throw new IOException("Descarga cancelada");
                    awaitResume();
                    if (expectSize > 0 && done >= expectSize) break;
                    int w = n;
                    if (expectSize > 0 && done + n > expectSize) {
                        w = (int) (expectSize - done);
                    }
                    out.write(buf, 0, w);
                    md5.update(buf, 0, w);
                    sha.update(buf, 0, w);
                    done += w;
                    long now = System.currentTimeMillis();
                    if (now - last > 800) {
                        last = now;
                        notifyProgress();
                    }
                }
            }
            out.flush();
            out.close();
            out = null;

            String gotMd5 = hex(md5.digest());
            String gotSha = hex(sha.digest());
            resultMd5 = gotMd5;
            resultSha256 = gotSha;

            StringBuilder info = new StringBuilder();
            boolean ok = true;
            boolean hasExpected = false;
            if (expectMd5 != null && !expectMd5.isEmpty()) {
                hasExpected = true;
                if (!expectMd5.equalsIgnoreCase(gotMd5)) {
                    ok = false;
                    info.append("MD5 NO coincide (esperado ").append(expectMd5).append(")\n");
                } else {
                    info.append("MD5 correcto\n");
                }
            }
            if (expectSha != null && !expectSha.isEmpty()) {
                hasExpected = true;
                if (!expectSha.equalsIgnoreCase(gotSha)) {
                    ok = false;
                    info.append("SHA-256 NO coincide\n");
                } else {
                    info.append("SHA-256 correcto\n");
                }
            }
            if (expectSize > 0 && len <= 0 && done != expectSize) {
                ok = false;
                info.append("Tamano inesperado: ").append(done).append(" de ").append(expectSize).append('\n');
            }

            // Con hash publicado no hace falta releer 2 GB para validar el ZIP.
            if (ok && !hasExpected) {
                phase = "Comprobando ZIP...";
                notifyProgress();
                try (InputStream zin = getContentResolver().openInputStream(uri)) {
                    java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                            new BufferedInputStream(zin, 256 * 1024));
                    int count = 0;
                    while (z.getNextEntry() != null) count++;
                    if (count == 0) {
                        ok = false;
                        info.append("ZIP sin entradas");
                    } else {
                        info.append("ZIP valido con ").append(count).append(" entradas");
                    }
                } catch (Exception e) {
                    ok = false;
                    info.append("El archivo no es un ZIP valido");
                }
            }

            zipInfo = info.toString();
            resultPath = uri.toString();
            finishedOk = ok;
            if (!ok) error = "La verificacion ha fallado: " + info;
            finished = true;
            running = false;
            phase = ok ? "Completado" : "Verificacion fallida";
            notifyProgress();
        } catch (Exception e) {
            error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            finished = true;
            finishedOk = false;
            running = false;
            phase = "Error";
            notifyProgress();
            try {
                android.provider.DocumentsContract.deleteDocument(getContentResolver(), uri);
            } catch (Exception ignored) {
            }
        } finally {
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
            if (c != null) c.disconnect();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void finish(File file, String expectMd5, String expectSha) {
        try {
            phase = "Calculando hashes...";
            total = file.length();
            done = total;

            MessageDigest md5 = MessageDigest.getInstance("MD5");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new BufferedInputStream(new FileInputStream(file), 256 * 1024)) {
                byte[] buf = new byte[256 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md5.update(buf, 0, n);
                    sha.update(buf, 0, n);
                }
            }
            String gotMd5 = hex(md5.digest());
            String gotSha = hex(sha.digest());
            resultMd5 = gotMd5;
            resultSha256 = gotSha;

            StringBuilder info = new StringBuilder();
            boolean ok = true;
            if (expectMd5 != null && !expectMd5.isEmpty()) {
                if (!expectMd5.equalsIgnoreCase(gotMd5)) {
                    ok = false;
                    info.append("MD5 NO coincide (esperado ").append(expectMd5).append(")\n");
                } else {
                    info.append("MD5 correcto\n");
                }
            }
            if (expectSha != null && !expectSha.isEmpty()) {
                if (!expectSha.equalsIgnoreCase(gotSha)) {
                    ok = false;
                    info.append("SHA-256 NO coincide\n");
                } else {
                    info.append("SHA-256 correcto\n");
                }
            }

            phase = "Comprobando ZIP...";
            try (ZipFile z = new ZipFile(file)) {
                info.append("ZIP valido con ").append(z.size()).append(" entradas");
            } catch (Exception e) {
                ok = false;
                info.append("El archivo no es un ZIP valido");
            }

            zipInfo = info.toString();
            resultPath = file.getAbsolutePath();
            finishedOk = ok;
            if (!ok) error = "La verificacion ha fallado: " + info;
            finished = true;
            running = false;
            phase = ok ? "Completado" : "Verificacion fallida";
            notifyProgress();
        } catch (Exception e) {
            error = "Error verificando: " + e.getMessage();
            finished = true;
            finishedOk = false;
            running = false;
            phase = "Error";
            notifyProgress();
        } finally {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    private void awaitResume() throws IOException {
        boolean announced = false;
        while (paused) {
            if (cancelRequested) throw new IOException("Descarga cancelada");
            if (!announced) {
                phase = "En pausa";
                notifyProgress();
                announced = true;
            }
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                throw new IOException("Descarga interrumpida");
            }
        }
        if (announced) {
            phase = "Descargando";
            lastNotifiedText = "";
            notifyProgress();
        }
    }

    private void notifyProgress() {
        int pct = 0;
        if (total > 0) pct = (int) Math.min(100, done * 100 / total);
        String text;
        if (phase.startsWith("Error") || !error.isEmpty()) {
            text = "Error: " + error;
        } else if (finished && finishedOk) {
            text = "Descarga completada y verificada";
        } else if (paused && running) {
            text = String.format(Locale.US, "En pausa  %d%%  ·  %s / %s",
                    pct, human(done), total > 0 ? human(total) : "?");
        } else {
            text = String.format(Locale.US, "%s  %d%%  ·  %s / %s",
                    phase, pct, human(done), total > 0 ? human(total) : "?");
        }
        if (text.equals(lastNotifiedText)) return;
        lastNotifiedText = text;
        nm.notify(NOTIF_ID, buildNotification(text, pct, done));
    }

    private Notification buildNotification(String text, int pct, long bytes) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent cancel = new Intent(this, DownloadService.class).setAction(ACTION_CANCEL);
        PendingIntent pc = PendingIntent.getService(this, 1, cancel,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent toggle = new Intent(this, DownloadService.class)
                .setAction(paused ? ACTION_RESUME : ACTION_PAUSE);
        PendingIntent pt = PendingIntent.getService(this, 2, toggle,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Centro de Actualizaciones TCL")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setContentIntent(pi)
                .addAction(new Notification.Action.Builder(
                        paused ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause,
                        paused ? "Reanudar" : "Pausar", pt).build())
                .addAction(new Notification.Action.Builder(
                        (android.graphics.drawable.Icon) null, "Cancelar", pc).build());
        if (pct > 0) b.setProgress(100, pct, false);
        return b.build();
    }

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (worker != null) worker.interrupt();
        running = false;
        super.onDestroy();
    }
}
