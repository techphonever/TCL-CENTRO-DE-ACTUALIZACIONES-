package net.sideload.tclupdate;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Detecta memorias USB montadas y su sistema de archivos (leyendo /proc/mounts). */
public final class StorageUtil {

    public static final class Volume {
        public String root = "";
        public String id = "";
        public String fs = "";
        public long free = 0;
        public boolean fat = false;

        public String label() {
            String fsName = fs.isEmpty() ? "?" : fs.toUpperCase(Locale.ROOT);
            String space = free > 0 ? String.format(Locale.US, "%.1f GB libres", free / 1073741824.0) : "";
            return id + "  ·  " + fsName + (space.isEmpty() ? "" : "  ·  " + space);
        }
    }

    private StorageUtil() {}

    /** USB montados (excluye el almacenamiento interno emulado). */
    public static List<Volume> removables(Context ctx) {
        Map<String, Volume> found = new LinkedHashMap<>();

        File[] dirs = ctx.getExternalFilesDirs(null);
        if (dirs != null) {
            for (File d : dirs) {
                if (d == null) continue;
                String path = d.getAbsolutePath();
                if (path.startsWith("/storage/emulated") || path.contains("/emulated/")) continue;
                int cut = path.indexOf("/Android/");
                String root = cut > 0 ? path.substring(0, cut) : path;
                Volume v = found.get(root);
                if (v == null) {
                    v = new Volume();
                    v.root = root;
                    v.id = new File(root).getName();
                    found.put(root, v);
                }
                v.free = d.getUsableSpace();
            }
        }

        Map<String, String> types = mountTypes();
        for (Map.Entry<String, String> e : types.entrySet()) {
            String root = e.getKey();
            if (root.startsWith("/storage/emulated") || root.contains("/emulated/")) continue;
            Volume v = found.get(root);
            if (v == null) {
                v = new Volume();
                v.root = root;
                v.id = new File(root).getName();
                found.put(root, v);
            }
            v.fs = e.getValue();
        }

        List<Volume> out = new ArrayList<>();
        for (Volume v : found.values()) {
            if (v.fs.isEmpty()) {
                v.fs = v.root.toLowerCase(Locale.ROOT).contains("usb") ? "vfat" : "";
            }
            v.fat = "vfat".equalsIgnoreCase(v.fs) || "fat".equalsIgnoreCase(v.fs)
                    || "msdos".equalsIgnoreCase(v.fs);
            out.add(v);
        }
        return out;
    }

    public static String summary(Context ctx) {
        List<Volume> vols = removables(ctx);
        if (vols.isEmpty()) {
            return "USB: no detectada. Conecta una memoria formateada en FAT32.";
        }
        StringBuilder sb = new StringBuilder("USB detectada:\n");
        for (Volume v : vols) {
            sb.append("  ").append(v.root).append("  (").append(v.label()).append(")\n");
            if (!v.fat) {
                sb.append("  Aviso: no es FAT32. El recovery de TCL puede no leerla.\n");
            }
        }
        return sb.toString().trim();
    }

    public static boolean hasFatUsb(Context ctx) {
        for (Volume v : removables(ctx)) {
            if (v.fat) return true;
        }
        return false;
    }

    private static Map<String, String> mountTypes() {
        Map<String, String> out = new LinkedHashMap<>();
        File mounts = new File("/proc/mounts");
        if (!mounts.canRead()) return out;
        try (BufferedReader r = new BufferedReader(new FileReader(mounts))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] parts = line.split("\\s+");
                if (parts.length < 3) continue;
                String point = parts[1];
                String fs = parts[2];
                // /storage/XXXX-XXXX suele ser la capa FUSE de Android; el sistema de
                // archivos real esta montado en /mnt/media_rw/XXXX-XXXX.
                if ("fuse".equals(fs) || "sdcardfs".equals(fs)) continue;
                if (point.startsWith("/mnt/media_rw/")) {
                    out.put("/storage/" + new File(point).getName(), fs);
                } else if (point.startsWith("/storage/") && !point.contains("/emulated")) {
                    if (!out.containsKey(point)) out.put(point, fs);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }
}
