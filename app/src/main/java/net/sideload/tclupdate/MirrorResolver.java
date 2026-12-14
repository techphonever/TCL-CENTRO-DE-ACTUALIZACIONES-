package net.sideload.tclupdate;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Convierte los enlaces publicos del post (Yandex / MediaFire / Drive)
 * en una URL de descarga directa, con tamano y hashes si el servicio los da.
 */
public final class MirrorResolver {

    private static final Pattern DRIVE_ID = Pattern.compile(
            "drive\\.google\\.com/file/d/([A-Za-z0-9_\\-]{10,})");
    private static final Pattern MEDIAFIRE = Pattern.compile(
            "href=\"(https://download[^\"]+)\"");

    private MirrorResolver() {}

    public static boolean resolve(Firmware fw) {
        if (fw == null) return false;
        if (fw.directUrl != null && !fw.directUrl.isEmpty() && fw.size > 0) return true;

        List<String> ordered = new ArrayList<>(fw.links);
        // Yandex primero: es el unico que publica tamano + MD5 + SHA-256.
        ordered.sort((a, b) -> Boolean.compare(isYandex(b), isYandex(a)));

        for (String link : ordered) {
            try {
                if (isYandex(link)) {
                    if (resolveYandex(link, fw)) return true;
                } else if (isMediafire(link)) {
                    if (resolveMediafire(link, fw)) return true;
                } else if (isDrive(link)) {
                    if (resolveDrive(link, fw)) return true;
                } else if (link.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    fw.directUrl = link;
                    fw.fileName = Catalog.lastSegment(link);
                    return true;
                }
            } catch (Exception ignored) {
                // probamos el siguiente espejo
            }
        }
        return fw.directUrl != null && !fw.directUrl.isEmpty();
    }

    private static boolean isYandex(String u) {
        return u != null && u.toLowerCase(Locale.ROOT).contains("yandex.");
    }

    private static boolean isMediafire(String u) {
        return u != null && u.toLowerCase(Locale.ROOT).contains("mediafire.");
    }

    private static boolean isDrive(String u) {
        return u != null && u.toLowerCase(Locale.ROOT).contains("drive.google.");
    }

    private static boolean resolveYandex(String publicUrl, Firmware fw) throws Exception {
        String enc = URLEncoder.encode(publicUrl, "UTF-8");
        String body = Net.getString(
                "https://cloud-api.yandex.net/v1/disk/public/resources?public_key=" + enc, 25000);
        JSONObject root = new JSONObject(body);

        String type = root.optString("type", "");
        if ("file".equals(type)) {
            String name = root.optString("name", "");
            if (!matchesVersion(name, fw)) return false;
            fw.fileName = name;
            fw.size = root.optLong("size", -1);
            fw.sizeExact = fw.size > 0;
            fw.md5 = root.optString("md5", "").toLowerCase(Locale.ROOT);
            fw.sha256 = root.optString("sha256", "").toLowerCase(Locale.ROOT);
            fw.directUrl = root.optString("file", "");
            if (fw.directUrl.isEmpty()) {
                String dl = Net.getString(
                        "https://cloud-api.yandex.net/v1/disk/public/resources/download?public_key=" + enc,
                        25000);
                fw.directUrl = new JSONObject(dl).optString("href", "");
            }
            return !fw.directUrl.isEmpty();
        }

        JSONObject embedded = root.optJSONObject("_embedded");
        JSONArray items = embedded == null ? null : embedded.optJSONArray("items");
        if (items == null) return false;
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null || !"file".equals(it.optString("type"))) continue;
            String name = it.optString("name", "");
            if (!matchesVersion(name, fw)) continue;
            String path = it.optString("path", "");
            String dl = Net.getString(
                    "https://cloud-api.yandex.net/v1/disk/public/resources/download?public_key="
                            + enc + "&path=" + URLEncoder.encode(path, "UTF-8"), 25000);
            fw.directUrl = new JSONObject(dl).optString("href", "");
            if (fw.directUrl.isEmpty()) continue;
            fw.fileName = name;
            fw.size = it.optLong("size", -1);
            fw.sizeExact = fw.size > 0;
            fw.md5 = it.optString("md5", "").toLowerCase(Locale.ROOT);
            fw.sha256 = it.optString("sha256", "").toLowerCase(Locale.ROOT);
            return true;
        }
        return false;
    }

    /** El fichero debe ser de la misma version y de la misma plataforma. */
    private static boolean matchesVersion(String name, Firmware fw) {
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".zip")) return false;
        int num = VersionUtil.number(name);
        if (fw.num > 0 && num > 0 && num != fw.num) return false;
        String platform = VersionUtil.platform(name);
        if (platform != null && fw.platform != null && !platform.equalsIgnoreCase(fw.platform)) {
            // R75PT01 y 0008T01 son la misma plataforma; se acepta cualquiera de las dos
            // solo si la version coincide, que ya se comprobo arriba.
            return num > 0 && fw.num > 0 && num == fw.num;
        }
        return true;
    }

    private static boolean resolveMediafire(String pageUrl, Firmware fw) throws Exception {
        String html = Net.getString(pageUrl, 25000);
        Matcher m = MEDIAFIRE.matcher(html);
        if (!m.find()) return false;
        fw.directUrl = m.group(1).replace("&amp;", "&");
        if (fw.fileName.isEmpty()) fw.fileName = fw.version + ".zip";
        return true;
    }

    private static boolean resolveDrive(String pageUrl, Firmware fw) throws Exception {
        Matcher m = DRIVE_ID.matcher(pageUrl);
        if (!m.find()) return false;
        fw.directUrl = "https://drive.usercontent.google.com/download?id=" + m.group(1)
                + "&export=download&confirm=t";
        if (fw.fileName.isEmpty()) fw.fileName = fw.version + ".zip";
        return true;
    }
}
