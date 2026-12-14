package net.sideload.tclupdate;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Lee el catalogo publico de firmwares TCL (firmwares.json). */
public final class Catalog {

    public static final String URL =
            "https://faserf.github.io/TCL-Discussion-Telegram/assets/firmwares.json";

    public static final class Entry {
        public String platform = "";
        public String alt = "";
        public String family = "";
        public String models = "";
        public String checkedAt = "";
        public Firmware stable;
    }

    private Catalog() {}

    public static List<Entry> fetch() throws Exception {
        String body = Net.getString(URL, 25000);
        JSONObject root = new JSONObject(body);
        JSONArray arr = root.optJSONArray("firmwares");
        List<Entry> out = new ArrayList<>();
        if (arr == null) return out;

        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;

            Entry e = new Entry();
            e.platform = o.optString("platform", "");
            e.alt = o.optString("alt_platform_id", "");
            e.family = o.optString("family_name", "");
            e.models = o.optString("featured_models", "");
            e.checkedAt = o.optString("checked_at", "");

            Firmware f = new Firmware();
            f.fromCatalog = true;
            f.platform = e.platform;
            f.version = o.optString("latest_firmware", "");
            f.num = VersionUtil.number(f.version);
            f.buildNumber = o.optString("build_number", "");
            f.releaseDate = o.optString("release_date", "");
            f.changelog = o.optString("changelog", "");
            f.size = parseSize(o.optString("package_size", ""));
            f.md5 = o.optString("md5", "").toLowerCase();
            f.sha256 = o.optString("sha256", "").toLowerCase();
            f.source = "Catalogo oficial TCL";

            JSONObject details = o.optJSONObject("extracted_details");
            if (details != null) {
                f.securityPatch = details.optString("security_patch", "");
            }

            String direct = o.optString("download_url", "");
            if (!direct.isEmpty() && !direct.startsWith("http")) direct = "";
            f.directUrl = direct;
            if (!direct.isEmpty()) {
                String name = lastSegment(direct);
                if (name.endsWith(".zip")) f.fileName = name;
            }
            if (f.fileName.isEmpty()) f.fileName = f.version + ".zip";

            e.stable = f;
            out.add(e);
        }
        return out;
    }

    public static Entry find(List<Entry> entries, String primary, String secondary) {
        if (entries == null) return null;
        for (Entry e : entries) {
            if (eq(e.platform, primary) || eq(e.alt, primary)) return e;
        }
        if (secondary != null && !secondary.isEmpty()) {
            for (Entry e : entries) {
                if (eq(e.platform, secondary) || eq(e.alt, secondary)) return e;
            }
        }
        return null;
    }

    private static boolean eq(String a, String b) {
        return a != null && b != null && !a.isEmpty() && a.equalsIgnoreCase(b);
    }

    static long parseSize(String s) {
        if (s == null) return -1;
        String t = s.trim().toUpperCase();
        try {
            if (t.endsWith("GB")) return (long) (Double.parseDouble(t.substring(0, t.length() - 2).trim()) * 1024L * 1024L * 1024L);
            if (t.endsWith("MB")) return (long) (Double.parseDouble(t.substring(0, t.length() - 2).trim()) * 1024L * 1024L);
            if (t.endsWith("KB")) return (long) (Double.parseDouble(t.substring(0, t.length() - 2).trim()) * 1024L);
        } catch (NumberFormatException ignored) {
            return -1;
        }
        return -1;
    }

    static String lastSegment(String url) {
        int q = url.indexOf('?');
        String clean = q >= 0 ? url.substring(0, q) : url;
        int slash = clean.lastIndexOf('/');
        return slash >= 0 ? clean.substring(slash + 1) : clean;
    }
}
