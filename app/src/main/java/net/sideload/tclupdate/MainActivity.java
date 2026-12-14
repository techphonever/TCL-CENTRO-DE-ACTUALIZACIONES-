package net.sideload.tclupdate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pantalla principal, pensada para mando a distancia (D-pad). */
public class MainActivity extends Activity {

    private static final int REQ_SAVE = 1001;
    private static final int REQ_NOTIFICATIONS = 1002;
    private static final int REQ_USB_DEST = 1003;

    private TextView deviceText;
    private TextView usbText;
    private TextView versionText;
    private TextView statusText;
    private TextView detailText;
    private TextView progressText;
    private ProgressBar bar;
    private Button checkBtn;
    private Button downloadBtn;
    private Button downloadTvBtn;
    private Button pauseBtn;
    private Button usbBtn;
    private Button usbFormatBtn;
    private Button helpBtn;
    private Button telegramBtn;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();

    private DeviceInfo device;
    private volatile boolean busy;
    private Firmware latest;
    private Firmware catalogFw;
    private String entryInfo = "";
    private String notes = "";
    private File downloaded;
    private Runnable progressTick;
    private boolean pendingUsbDownload;
    private boolean installPromptShown;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());

        device = DeviceInfo.load();
        deviceText.setText(device.describe());
        usbText.setText(StorageUtil.summary(this));

        if (Build.VERSION.SDK_INT >= 33) {
            try {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIFICATIONS);
            } catch (Exception ignored) {
            }
        }

        checkBtn.requestFocus();
        startCheck();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (usbText != null) usbText.setText(StorageUtil.summary(this));
        if (DownloadService.running && pauseBtn != null) {
            pauseBtn.setVisibility(View.VISIBLE);
            pauseBtn.setText(DownloadService.paused ? "Reanudar descarga" : "Pausar descarga");
            startProgressPolling();
        }
        if (pendingUsbDownload && Build.VERSION.SDK_INT >= 30
                && Environment.isExternalStorageManager()) {
            pendingUsbDownload = false;
            chooseUsbMode();
        }
    }

    // ---------------------------------------------------------------- UI

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.bg));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(44);
        root.setPadding(pad, dp(30), pad, dp(40));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText("Centro de Actualizaciones TCL");
        title.setTextColor(getColor(R.color.text));
        title.setTextSize(30);
        title.setTypeface(title.getTypeface(), android.graphics.Typeface.BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Firmware oficial descargado desde espejos verificados");
        subtitle.setTextColor(getColor(R.color.muted));
        subtitle.setTextSize(15);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        root.addView(subtitle);

        root.addView(buildChannelCard(), matchWrap());

        deviceText = new TextView(this);
        deviceText.setTextColor(getColor(R.color.muted));
        deviceText.setTextSize(15);
        deviceText.setLineSpacing(dp(3), 1f);
        deviceText.setBackgroundResource(R.drawable.card_bg);
        deviceText.setPadding(dp(18), dp(14), dp(18), dp(14));
        root.addView(deviceText, matchWrap());

        usbText = new TextView(this);
        usbText.setTextColor(getColor(R.color.muted));
        usbText.setTextSize(14);
        usbText.setLineSpacing(dp(3), 1f);
        usbText.setPadding(dp(4), dp(10), dp(4), 0);
        root.addView(usbText, matchWrap());

        versionText = new TextView(this);
        versionText.setTextColor(getColor(R.color.text));
        versionText.setTextSize(19);
        versionText.setLineSpacing(dp(4), 1f);
        versionText.setPadding(0, dp(20), 0, dp(2));
        root.addView(versionText);

        statusText = new TextView(this);
        statusText.setTextColor(getColor(R.color.accent));
        statusText.setTextSize(17);
        statusText.setPadding(0, dp(6), 0, dp(12));
        root.addView(statusText);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        root.addView(bar, matchWrap());

        progressText = new TextView(this);
        progressText.setTextColor(getColor(R.color.muted));
        progressText.setTextSize(14);
        progressText.setPadding(0, dp(6), 0, dp(4));
        root.addView(progressText);

        pauseBtn = button("Pausar descarga");
        pauseBtn.setVisibility(View.GONE);
        pauseBtn.setOnClickListener(v -> togglePause());
        root.addView(pauseBtn);

        checkBtn = button("Buscar actualizacion");
        checkBtn.setOnClickListener(v -> startCheck());
        root.addView(checkBtn);

        downloadBtn = button("Descargar directo al USB");
        downloadBtn.setEnabled(false);
        downloadBtn.setOnClickListener(v -> startDownloadUsb());
        root.addView(downloadBtn);

        downloadTvBtn = button("Descargar al TV (si hay espacio)");
        downloadTvBtn.setEnabled(false);
        downloadTvBtn.setOnClickListener(v -> startDownloadTv());
        root.addView(downloadTvBtn);

        usbBtn = button("Guardar en USB la descarga del TV");
        usbBtn.setEnabled(false);
        usbBtn.setOnClickListener(v -> saveToUsb());
        root.addView(usbBtn);

        usbFormatBtn = button("USB: estado, FAT32 y ajustes");
        usbFormatBtn.setOnClickListener(v -> showUsbHelp());
        root.addView(usbFormatBtn);

        helpBtn = button("Como instalar en la TV");
        helpBtn.setOnClickListener(v -> showInstallHelp());
        root.addView(helpBtn);

        telegramBtn = button("Abrir canales de Telegram");
        telegramBtn.setOnClickListener(v -> openUrl("https://t.me/s/" + TelegramSource.CHANNEL));
        root.addView(telegramBtn);

        detailText = new TextView(this);
        detailText.setTextColor(getColor(R.color.text));
        detailText.setTextSize(15);
        detailText.setLineSpacing(dp(4), 1f);
        detailText.setBackgroundResource(R.drawable.card_bg);
        detailText.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams dlp = matchWrap();
        dlp.topMargin = dp(22);
        root.addView(detailText, dlp);

        TextView warning = new TextView(this);
        warning.setText("Aviso: instalar firmware no oficial puede fallar y anular la garantia. "
                + "Usa siempre paquetes con checksum verificado y no apagues la TV durante la actualizacion.");
        warning.setTextColor(getColor(R.color.warn));
        warning.setTextSize(13);
        warning.setLineSpacing(dp(3), 1f);
        warning.setPadding(0, dp(20), 0, 0);
        root.addView(warning);

        return scroll;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(18);
        b.setAllCaps(false);
        b.setTextColor(getColor(R.color.text));
        b.setBackgroundResource(R.drawable.btn_bg);
        b.setGravity(Gravity.CENTER);
        b.setFocusable(true);
        b.setPadding(dp(18), 0, dp(18), 0);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(62));
        lp.topMargin = dp(11);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private View buildChannelCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundResource(R.drawable.card_focus);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        card.setOnClickListener(v -> openChannel());
        card.setOnFocusChangeListener((v, hasFocus) -> v.animate()
                .scaleX(hasFocus ? 1.02f : 1f)
                .scaleY(hasFocus ? 1.02f : 1f)
                .setDuration(120).start());

        ImageView avatar = new ImageView(this);
        avatar.setImageResource(R.drawable.channel_avatar);
        avatar.setScaleType(ImageView.ScaleType.FIT_CENTER);
        card.addView(avatar, new LinearLayout.LayoutParams(dp(88), dp(88)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(16);
        card.addView(info, ilp);

        TextView name = new TextView(this);
        name.setText("techphone ever");
        name.setTextColor(getColor(R.color.text));
        name.setTextSize(20);
        name.setTypeface(name.getTypeface(), android.graphics.Typeface.BOLD);
        info.addView(name);

        TextView desc = new TextView(this);
        desc.setText("YouTube  ·  opiniones y tutoriales de tecnologia");
        desc.setTextColor(getColor(R.color.muted));
        desc.setTextSize(13);
        desc.setPadding(0, dp(2), 0, dp(4));
        info.addView(desc);

        TextView cta = new TextView(this);
        cta.setText("Suscribete y apoya el canal");
        cta.setTextColor(getColor(R.color.accent));
        cta.setTextSize(14);
        cta.setTypeface(cta.getTypeface(), android.graphics.Typeface.BOLD);
        info.addView(cta);

        return card;
    }

    private void openChannel() {
        openUrl("https://www.youtube.com/@techphoneever?sub_confirmation=1");
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    // ------------------------------------------------------------- check

    private void startCheck() {
        if (busy) return;
        busy = true;
        checkBtn.setEnabled(false);
        downloadBtn.setEnabled(false);
        downloadTvBtn.setEnabled(false);
        statusText.setText("Buscando actualizaciones...");
        versionText.setText("Consultando catalogo oficial y canales...");
        detailText.setText("");
        notes = "";

        io.execute(() -> {
            StringBuilder note = new StringBuilder();
            List<Catalog.Entry> entries = null;
            try {
                entries = Catalog.fetch();
            } catch (Exception e) {
                note.append("Catalogo no disponible: ").append(msg(e)).append('\n');
            }

            String primary = device.platform == null ? "" : device.platform;
            Catalog.Entry entry = Catalog.find(entries, primary, "");
            String alt = "";
            if (entry != null) {
                alt = entry.platform.equalsIgnoreCase(primary) ? entry.alt : entry.platform;
            }

            Set<String> aliases = new LinkedHashSet<>();
            if (!primary.isEmpty()) aliases.add(primary);
            if (!alt.isEmpty()) aliases.add(alt);
            // La misma plataforma se publica con los dos nombres.
            if (primary.equalsIgnoreCase("R75PT01")) aliases.add("0008T01");
            if (primary.equalsIgnoreCase("0008T01")) aliases.add("R75PT01");
            if (entry != null) {
                if (!entry.platform.isEmpty()) aliases.add(entry.platform);
                if (!entry.alt.isEmpty()) aliases.add(entry.alt);
            }

            List<Firmware> posts = new ArrayList<>();
            try {
                posts = TelegramSource.scan(aliases, 2);
            } catch (Exception e) {
                note.append("Telegram no disponible: ").append(msg(e)).append('\n');
            }

            Map<Integer, Firmware> byVersion = new TreeMap<>(Collections.reverseOrder());
            for (Firmware f : posts) {
                if (f.num > 0) byVersion.put(f.num, f);
            }

            Firmware bestTg = null;
            for (Firmware f : byVersion.values()) {
                if (MirrorResolver.resolve(f)) {
                    bestTg = f;
                    break;
                }
            }

            Firmware cat = entry == null ? null : entry.stable;
            Firmware chosen = bestTg;
            if (cat != null && (chosen == null || cat.num > chosen.num)) chosen = cat;

            String info = "";
            if (entry != null) {
                info = entry.family;
                if (entry.models != null && !entry.models.isEmpty()) {
                    info += "\nModelos: " + trim(entry.models, 220);
                }
            }

            latest = chosen;
            catalogFw = cat;
            entryInfo = info;
            notes = note.toString().trim();

            ui.post(this::renderResult);
        });
    }

    private void renderResult() {
        busy = false;
        checkBtn.setEnabled(true);

        int current = device.versionNum;
        StringBuilder v = new StringBuilder();
        v.append("Instalada:  ").append(device.firmware.isEmpty() ? "desconocida" : device.firmware);
        if (latest != null) {
            v.append("\nDisponible: ").append(latest.version);
        }
        versionText.setText(v.toString());

        if (latest == null) {
            statusText.setTextColor(getColor(R.color.error));
            statusText.setText("No se encontro firmware para la plataforma "
                    + (device.platform == null ? "?" : device.platform) + ".");
            detailText.setText(notes);
            downloadBtn.setEnabled(false);
            downloadTvBtn.setEnabled(false);
            return;
        }

        boolean newer = current >= 0 && latest.num > current;
        if (current < 0) {
            statusText.setTextColor(getColor(R.color.warn));
            statusText.setText("Version instalada desconocida. Mas reciente publicada: "
                    + latest.shortLabel());
        } else if (newer) {
            statusText.setTextColor(getColor(R.color.ok));
            statusText.setText("Actualizacion disponible: " + latest.shortLabel()
                    + "  (tienes " + VersionUtil.shortLabel(device.firmware)
                    + ", +" + (latest.num - current) + " builds).");
        } else {
            statusText.setTextColor(getColor(R.color.ok));
            statusText.setText("Estas al dia: " + latest.shortLabel()
                    + " es la version mas reciente publicada.");
        }

        StringBuilder body = new StringBuilder();
        if (!entryInfo.isEmpty()) body.append(entryInfo).append("\n\n");
        body.append(latest.describe());
        if (latest.fromCatalog) {
            body.append("\n\nAviso: este es el CDN oficial de TCL y normalmente no es accesible "
                    + "desde fuera de China. Si falla, usa el enlace de Telegram.");
        }
        if (!notes.isEmpty()) body.append("\n\n").append(notes);
        detailText.setText(body.toString());

        boolean canDownload = newer && latest.directUrl != null && !latest.directUrl.isEmpty();
        downloadBtn.setEnabled(canDownload);
        downloadTvBtn.setEnabled(canDownload);
        if (newer && !canDownload) {
            statusText.setTextColor(getColor(R.color.warn));
            statusText.setText("Hay " + latest.shortLabel()
                    + ", pero no se encontro un espejo descargable. Abre Telegram.");
        }
    }

    // ---------------------------------------------------------- download

    private void startDownloadUsb() {
        final Firmware fw = latest;
        if (fw == null) return;
        ensureResolved(fw, this::chooseUsbMode);
    }

    private void chooseUsbMode() {
        final Firmware fw = latest;
        if (fw == null) return;
        usbText.setText(StorageUtil.summary(this));

        StorageUtil.Volume vol = pickUsb();
        if (vol == null) {
            statusText.setTextColor(getColor(R.color.error));
            statusText.setText("No detecto ninguna memoria USB. Conectala y vuelve a intentarlo.");
            pickUsbDestination();
            return;
        }

        long need = fw.sizeExact && fw.size > 0 ? fw.size : 0;
        if (need > 0 && vol.free > 0 && vol.free < need + (100L * 1024 * 1024)) {
            statusText.setTextColor(getColor(R.color.error));
            statusText.setText(String.format(Locale.US,
                    "El USB %s tiene %.2f GB libres y el firmware ocupa %.2f GB.",
                    vol.id, vol.free / 1073741824.0, need / 1073741824.0));
            return;
        }

        if (!vol.fat) {
            String fsName = vol.fs.isEmpty() ? "desconocido" : vol.fs.toUpperCase(Locale.ROOT);
            new AlertDialog.Builder(this)
                    .setTitle("El USB no es FAT32")
                    .setMessage("Detecte " + vol.id + " en " + vol.root + " con formato "
                            + fsName + ".\n\nEl recovery de TCL normalmente solo lee FAT32. "
                            + "Puedes formatearla en Ajustes > Almacenamiento o en un PC.\n\n"
                            + "Si quieres continuar igualmente, la app escribira el ZIP en el USB.")
                    .setPositiveButton("Como formatear", (d, w) -> showUsbHelp())
                    .setNeutralButton("Continuar igual", (d, w) -> startOnUsb(vol, fw))
                    .setNegativeButton("Cancelar", null)
                    .show();
            return;
        }

        startOnUsb(vol, fw);
    }

    private void startOnUsb(StorageUtil.Volume vol, Firmware fw) {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) {
            startPathDownload(new File(vol.root, fileName(fw)));
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Guardar en " + vol.id)
                .setMessage("Detecte el USB en " + vol.root + " ("
                        + (vol.fs.isEmpty() ? "?" : vol.fs.toUpperCase(Locale.ROOT)) + ").\n\n"
                        + "Puedo escribir el firmware directamente ahi si me das acceso a todos "
                        + "los archivos. Es mas fiable que el selector del sistema, que en "
                        + "algunas TV no muestra el USB.\n\n"
                        + "El selector sigue disponible como segunda opcion.")
                .setPositiveButton("Dar acceso y escribir", (d, w) -> requestAllFiles())
                .setNeutralButton("Usar selector", (d, w) -> pickUsbDestination())
                .setNegativeButton("Cancelar", null)
                .show();
    }

    /** Prefiere un USB FAT32; si no hay, devuelve cualquier extraible detectada. */
    private StorageUtil.Volume pickUsb() {
        StorageUtil.Volume any = null;
        for (StorageUtil.Volume v : StorageUtil.removables(this)) {
            if (v.fat && v.free > 0) return v;
            if (any == null) any = v;
        }
        return any;
    }

    private void pickUsbDestination() {
        final Firmware fw = latest;
        if (fw == null) return;
        usbText.setText(StorageUtil.summary(this));
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, fileName(fw));
        try {
            startActivityForResult(i, REQ_USB_DEST);
            statusText.setTextColor(getColor(R.color.accent));
            statusText.setText("Elige la raiz del USB para guardar " + fileName(fw));
        } catch (ActivityNotFoundException e) {
            statusText.setTextColor(getColor(R.color.error));
            statusText.setText("No hay selector de archivos. Conecta un USB FAT32 y reintenta.");
        }
    }

    private void ensureResolved(final Firmware fw, final Runnable then) {
        if (fw.directUrl != null && !fw.directUrl.isEmpty()) {
            then.run();
            return;
        }
        statusText.setText("Resolviendo enlace de descarga...");
        io.execute(() -> {
            final boolean ok = MirrorResolver.resolve(fw);
            ui.post(() -> {
                if (ok) then.run();
                else statusText.setText("No se pudo resolver el enlace. Abre Telegram.");
            });
        });
    }

    private void startDownloadTv() {
        final Firmware fw = latest;
        if (fw == null) return;
        ensureResolved(fw, () -> downloadToTv(fw));
    }

    private void startUriDownload(Uri uri) {
        if (latest == null || uri == null) return;
        Intent i = baseDownloadIntent();
        i.putExtra(DownloadService.EXTRA_URI, uri.toString());
        startForegroundService(i);
        beginDownloadUi(latest.shortLabel() + " al USB (selector)");
    }

    private void startPathDownload(File target) {
        if (latest == null || target == null) return;
        Intent i = baseDownloadIntent();
        i.putExtra(DownloadService.EXTRA_PATH, target.getAbsolutePath());
        startForegroundService(i);
        beginDownloadUi(latest.shortLabel() + " a " + target.getAbsolutePath());
    }

    private Intent baseDownloadIntent() {
        Firmware fw = latest;
        Intent i = new Intent(this, DownloadService.class);
        i.setAction(DownloadService.ACTION_START);
        i.putExtra(DownloadService.EXTRA_URL, fw.directUrl);
        i.putExtra(DownloadService.EXTRA_NAME, fileName(fw));
        i.putExtra(DownloadService.EXTRA_MD5, fw.md5);
        i.putExtra(DownloadService.EXTRA_SHA256, fw.sha256);
        i.putExtra(DownloadService.EXTRA_SIZE, fw.sizeExact ? fw.size : -1L);
        return i;
    }

    private void beginDownloadUi(String detail) {
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        progressText.setVisibility(View.VISIBLE);
        progressText.setText("Iniciando descarga...");
        pauseBtn.setVisibility(View.VISIBLE);
        pauseBtn.setText("Pausar descarga");
        pauseBtn.setEnabled(true);
        downloadBtn.setEnabled(false);
        downloadTvBtn.setEnabled(false);
        usbBtn.setEnabled(false);
        statusText.setTextColor(getColor(R.color.accent));
        statusText.setText("Descargando " + detail + "...");
        startProgressPolling();
    }

    private void togglePause() {
        boolean nowPaused = DownloadService.paused;
        Intent i = new Intent(this, DownloadService.class);
        i.setAction(nowPaused ? DownloadService.ACTION_RESUME : DownloadService.ACTION_PAUSE);
        try {
            startService(i);
        } catch (Exception e) {
            return;
        }
        boolean willPause = !nowPaused;
        pauseBtn.setText(willPause ? "Reanudar descarga" : "Pausar descarga");
        statusText.setTextColor(getColor(willPause ? R.color.warn : R.color.accent));
        statusText.setText(willPause
                ? "Descarga en pausa. Pulsa Reanudar para continuar."
                : "Descarga reanudada.");
    }

    private static String fileName(Firmware fw) {
        return fw.fileName == null || fw.fileName.isEmpty() ? fw.version + ".zip" : fw.fileName;
    }

    private void requestAllFiles() {
        pendingUsbDownload = true;
        try {
            startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
            statusText.setTextColor(getColor(R.color.warn));
            statusText.setText("Activa el acceso y vuelve aqui: la descarga continuara sola.");
        } catch (Exception e) {
            openStorageSettings();
        }
    }

    private void downloadToTv(final Firmware fw) {
        File base = getExternalFilesDir(null);
        if (base == null) base = getFilesDir();
        File dir = new File(base, "firmware");
        if (!dir.exists()) dir.mkdirs();
        long expected = fw.size > 0 ? fw.size : 0;
        long usable = 0;
        try {
            usable = dir.getUsableSpace();
        } catch (Exception ignored) {
            usable = 50L * 1024L * 1024L * 1024L; // si falla la API de espacio, asumimos suficiente
        }
        if (expected > 0 && usable > 0 && usable < expected + (200L * 1024 * 1024)) {
            statusText.setTextColor(getColor(R.color.error));
            statusText.setText(String.format(Locale.US,
                    "Espacio insuficiente en el TV: necesitas %.2f GB y hay %.2f GB. "
                            + "Usa \"Descargar directo al USB\".",
                    expected / 1073741824.0, usable / 1073741824.0));
            return;
        }

        String name = fw.fileName == null || fw.fileName.isEmpty()
                ? fw.version + ".zip" : fw.fileName;

        Intent i = new Intent(this, DownloadService.class);
        i.setAction(DownloadService.ACTION_START);
        i.putExtra(DownloadService.EXTRA_URL, fw.directUrl);
        i.putExtra(DownloadService.EXTRA_NAME, name);
        i.putExtra(DownloadService.EXTRA_MD5, fw.md5);
        i.putExtra(DownloadService.EXTRA_SHA256, fw.sha256);
        i.putExtra(DownloadService.EXTRA_SIZE, fw.sizeExact ? fw.size : -1L);
        startForegroundService(i);

        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(true);
        progressText.setVisibility(View.VISIBLE);
        progressText.setText("Iniciando descarga...");
        downloadBtn.setEnabled(false);
        downloadTvBtn.setEnabled(false);
        usbBtn.setEnabled(false);
        statusText.setTextColor(getColor(R.color.accent));
        statusText.setText("Descargando " + fw.shortLabel() + " (" + fw.sizeText() + ")...");
        startProgressPolling();
    }

    private void startProgressPolling() {
        if (progressTick != null) ui.removeCallbacks(progressTick);
        progressTick = new Runnable() {
            @Override
            public void run() {
                if (DownloadService.running) {
                    long d = DownloadService.done;
                    long t = DownloadService.total;
                    int pct = t > 0 ? (int) Math.min(100, d * 100 / t) : 0;
                    bar.setIndeterminate(t <= 0);
                    bar.setProgress(pct);
                    progressText.setText((DownloadService.paused ? "En pausa" : DownloadService.phase)
                            + "  ·  " + pct + "%  ·  "
                            + human(d) + (t > 0 ? " / " + human(t) : ""));
                    pauseBtn.setVisibility(View.VISIBLE);
                    pauseBtn.setText(DownloadService.paused
                            ? "Reanudar descarga" : "Pausar descarga");
                    ui.postDelayed(this, 700);
                    return;
                }

                if (DownloadService.finished) {
                    bar.setIndeterminate(false);
                    pauseBtn.setVisibility(View.GONE);
                    if (DownloadService.finishedOk && !DownloadService.resultPath.isEmpty()) {
                        bar.setProgress(100);
                        progressText.setText(DownloadService.zipInfo);
                        statusText.setTextColor(getColor(R.color.ok));
                        if (DownloadService.toUri) {
                            downloaded = null;
                            usbBtn.setEnabled(false);
                            statusText.setText("Firmware guardado y verificado en el USB. "
                                    + "La TV no se actualiza sola: usa \"Como instalar en la TV\".");
                            offerInstall();
                        } else if (DownloadService.resultPath.startsWith("/storage/")
                                && !DownloadService.resultPath.startsWith("/storage/emulated/")) {
                            downloaded = null;
                            usbBtn.setEnabled(false);
                            statusText.setText("Firmware verificado y guardado en el USB. "
                                    + "La TV no se actualiza sola ni por OTA: sigue los pasos de "
                                    + "\"Como instalar en la TV\".");
                            offerInstall();
                        } else {
                            downloaded = new File(DownloadService.resultPath);
                            usbBtn.setEnabled(true);
                            statusText.setText("Descarga verificada. Guardala en un USB FAT32.");
                        }
                        downloadBtn.setEnabled(true);
                        downloadTvBtn.setEnabled(true);
                        usbText.setText(StorageUtil.summary(MainActivity.this));
                    } else {
                        bar.setProgress(0);
                        String err = DownloadService.error.isEmpty()
                                ? "La descarga fallo." : DownloadService.error;
                        progressText.setText(err);
                        statusText.setTextColor(getColor(R.color.error));
                        statusText.setText("Descarga no completada.");
                        downloadBtn.setEnabled(true);
                        downloadTvBtn.setEnabled(true);
                        if (latest != null) latest.directUrl = "";
                    }
                    return;
                }
                ui.postDelayed(this, 700);
            }
        };
        ui.post(progressTick);
    }

    // --------------------------------------------------------------- USB

    private void saveToUsb() {
        if (downloaded == null || !downloaded.exists()) {
            Toast.makeText(this, "Primero descarga el firmware.", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, downloaded.getName());
        try {
            startActivityForResult(i, REQ_SAVE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "El selector de archivos no esta disponible.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_USB_DEST) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                startUriDownload(data.getData());
            }
            return;
        }
        if (requestCode != REQ_SAVE || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null || downloaded == null) return;

        statusText.setTextColor(getColor(R.color.accent));
        statusText.setText("Copiando al USB...");
        bar.setVisibility(View.VISIBLE);
        bar.setIndeterminate(false);
        bar.setProgress(0);

        final File src = downloaded;
        io.execute(() -> {
            boolean ok = false;
            String err = "";
            try (InputStream in = new BufferedInputStream(new FileInputStream(src), 256 * 1024);
                 OutputStream out = getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new java.io.IOException("No se pudo abrir el destino");
                Net.copy(in, out, (doneBytes, totalBytes, bps) -> {
                    int pct = totalBytes > 0 ? (int) (doneBytes * 100 / totalBytes) : 0;
                    ui.post(() -> {
                        bar.setProgress(pct);
                        progressText.setText("Copiando al USB: " + pct + "%  ·  "
                                + human(doneBytes) + " / " + human(totalBytes));
                    });
                }, src.length());
                out.flush();
                ok = true;
            } catch (Exception e) {
                err = msg(e);
            }
            final boolean success = ok;
            final String failure = err;
            ui.post(() -> {
                bar.setProgress(100);
                if (success) {
                    statusText.setTextColor(getColor(R.color.ok));
                    statusText.setText("Copiado al USB. Ya puedes actualizar la TV.");
                    progressText.setText(src.getName() + " guardado.");
                } else {
                    statusText.setTextColor(getColor(R.color.error));
                    statusText.setText("No se pudo copiar: " + failure);
                }
            });
        });
    }

    // ------------------------------------------------------------- help

    private void showUsbHelp() {
        String msg = StorageUtil.summary(this)
                + "\n\nEl recovery de TCL normalmente solo lee FAT32.\n"
                + "Android no permite que una app formatee una memoria USB: el formateo lo "
                + "hace el sistema o un PC.\n\n"
                + "En la TV: Ajustes > Sistema > Almacenamiento > elige el USB > Formatear "
                + "(o \"Configurar como almacenamiento extraible\").\n"
                + "En PC: formatea en FAT32 (Rufus sirve tambien para USB de mas de 32 GB).\n\n"
                + "\"Descargar directo al USB\" escribe el firmware en el USB sin usar el "
                + "almacenamiento interno del televisor, asi que no necesita 2 GB libres en la TV.";

        new AlertDialog.Builder(this)
                .setTitle("USB y formato FAT32")
                .setMessage(msg)
                .setPositiveButton("Ajustes de almacenamiento", (d, w) -> openStorageSettings())
                .setNeutralButton("Reanalizar", (d, w) -> {
                    usbText.setText(StorageUtil.summary(this));
                    showUsbHelp();
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void openStorageSettings() {
        String[] actions = {
                "android.settings.INTERNAL_STORAGE_SETTINGS",
                "android.settings.MEMORY_CARD_SETTINGS"
        };
        for (String action : actions) {
            try {
                startActivity(new Intent(action));
                return;
            } catch (Exception ignored) {
            }
        }
        Toast.makeText(this, "Ajustes de almacenamiento no disponibles en esta TV.",
                Toast.LENGTH_LONG).show();
    }

    private void showInstallHelp() {
        String msg = "La TV no se actualiza sola ni por OTA: las versiones nuevas (como V664) no "
                + "estan publicadas para todos los numeros de serie, asi que el menu de "
                + "actualizacion dice \"tu sistema esta actualizado\". Se instala a mano desde "
                + "el USB con el recovery.\n\n"
                + "1. Usa un USB formateado en FAT32.\n"
                + "2. Pulsa \"Descargar directo al USB\" (o \"Guardar en USB\").\n"
                + "3. El archivo debe quedar en la raiz, sin carpetas.\n"
                + "4. Apaga la TV y desenchufala de la corriente.\n"
                + "5. Con la TV apagada, inserta el USB.\n"
                + "6. Manten pulsado el boton fisico de encendido de la TV (no el del mando) "
                + "y enchufa la corriente sin soltarlo.\n"
                + "7. Cuando aparezca la barra de actualizacion, suelta el boton.\n"
                + "8. No apagues la TV hasta que termine y se reinicie sola (10-15 min).\n\n"
                + "Si con ese metodo no arranca la actualizacion, prueba a encender la TV con "
                + "el USB puesto y mantener el boton de encendido del televisor unos segundos.";

        new AlertDialog.Builder(this)
                .setTitle("Instalar el firmware")
                .setMessage(msg)
                .setPositiveButton("Abrir ajustes", (d, w) -> {
                    try {
                        startActivity(new Intent("android.settings.SYSTEM_UPDATE_SETTINGS"));
                    } catch (Exception e) {
                        Toast.makeText(this, "Ajustes no disponibles", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cerrar", null)
                .show();
    }

    /** Aviso tras descargar: la TV no aplica el ZIP sola. */
    private void offerInstall() {
        if (installPromptShown) return;
        installPromptShown = true;
        new AlertDialog.Builder(this)
                .setTitle("Firmware listo en el USB")
                .setMessage("La TV no se actualiza sola ni por aire: el menu de actualizacion "
                        + "seguira diciendo que estas al dia.\n\n"
                        + "Para instalar V664:\n"
                        + "1. Desenchufa la TV de la corriente.\n"
                        + "2. Inserta el USB (el ZIP debe estar en la raiz).\n"
                        + "3. Manten pulsado el boton de encendido de la TV y enchufa la corriente "
                        + "sin soltarlo.\n"
                        + "4. Suelta el boton cuando aparezca la barra de actualizacion.\n"
                        + "5. Espera a que termine y se reinicie sola.\n\n"
                        + "Tiempo aproximado: 10-15 minutos. No cortes la corriente.")
                .setPositiveButton("Ver todos los pasos", (d, w) -> showInstallHelp())
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, "No hay navegador disponible.", Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ utils

    private static String human(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static String msg(Throwable t) {
        String m = t.getMessage();
        return (m == null || m.isEmpty()) ? t.getClass().getSimpleName() : m;
    }

    private static String trim(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, max).trim() + "...";
    }

    @Override
    protected void onDestroy() {
        if (progressTick != null) ui.removeCallbacks(progressTick);
        io.shutdownNow();
        super.onDestroy();
    }
}
