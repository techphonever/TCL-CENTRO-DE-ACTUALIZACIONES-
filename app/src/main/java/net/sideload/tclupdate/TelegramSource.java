package net.sideload.tclupdate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lee los posts publicos de Telegram (t.me/s/...) sin cuenta.
 * De cada post saca la version, sus datos y los enlaces espejo.
 */
public final class TelegramSource {

    public static final String CHANNEL = "saibaplustcl";
    private static final String BASE = "https://t.me/s/" + CHANNEL;

    private static final Pattern POST_ID = Pattern.compile("data-post=\"[^\"]*?/(\\d+)\"");
    private static final Pattern TEXT = Pattern.compile(
            "(?s)<div class=\"tgme_widget_message_text[^\"]*\"[^>]*>(.*?)</div>");
    private static final Pattern HREF = Pattern.compile("href=\"([^\"]+)\"");
    private static final Pattern VERSION = Pattern.compile("V8-([A-Za-z0-9]+)-LF1V(\\d+)");
    private static final Pattern BUILD_DATE = Pattern.compile(
            "(?i)build\\s*date\\s*=\\s*([A-Za-z]{3,9}\\s+\\d{1,2},?\\s+\\d{4})");
    private static final Pattern REVISION = Pattern.compile("(?i)revision\\s*=\\s*(\\d+)");
    private static final Pattern SEC_PATCH = Pattern.compile(
            "(?i)security_patch\\s*=\\s*(\\d{4}-\\d{2}-\\d{2})");
    private static final Pattern OTA_SIZE = Pattern.compile(
            "(?i)OTA\\s*size\\s*=\\s*([0-9.]+\\s*(?:GB|MB|KB))");
    private static final Pattern YANDEX = Pattern.compile(
            "https://(?:disk\\.)?yandex\\.[a-z]+/d/[A-Za-z0-9_\\-]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DRIVE = Pattern.compile(
            "https://drive\\.google\\.com/file/d/[A-Za-z0-9_\\-]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MIRROR_HOST = Pattern.compile(
            "(?i)https?://[^\"'<> ]*(yandex|mediafire|drive\\.google|mega\\.nz|dropbox|1drv|mega\\.io)");

    private TelegramSource() {}

    public static List<Firmware> scan(Set<String> aliases, int pages) throws Exception {
        List<Firmware> out = new ArrayList<>();
        String before = null;
        for (int page = 0; page < pages; page++) {
            String url = before == null ? BASE : BASE + "?before=" + before;
            String html;
            try {
                html = Net.getString(url, 25000);
            } catch (Exception e) {
                if (page == 0) throw e;
                break;
            }
            int minId = Integer.MAX_VALUE;
            int found = 0;
            for (Chunk c : split(html)) {
                if (c.id > 0 && c.id < minId) minId = c.id;
                Firmware f = parse(c, aliases);
                if (f != null) {
                    out.add(f);
                    found++;
                }
            }
            if (found == 0 && page > 0) break;
            if (minId == Integer.MAX_VALUE) break;
            before = String.valueOf(minId);
        }
        return out;
    }

    private static final class Chunk {
        int id;
        String html = "";
    }

    private static List<Chunk> split(String html) {
        List<Chunk> list = new ArrayList<>();
        int from = 0;
        while (true) {
            int idx = html.indexOf("data-post=\"", from);
            if (idx < 0) break;
            int next = html.indexOf("data-post=\"", idx + 11);
            String part = next < 0 ? html.substring(idx) : html.substring(idx, next);
            Chunk c = new Chunk();
            Matcher m = POST_ID.matcher(part);
            if (m.find()) {
                try {
                    c.id = Integer.parseInt(m.group(1));
                } catch (NumberFormatException ignored) {
                    c.id = -1;
                }
            }
            c.html = part;
            list.add(c);
            if (next < 0) break;
            from = next;
        }
        return list;
    }

    private static Firmware parse(Chunk c, Set<String> aliases) {
        Matcher tm = TEXT.matcher(c.html);
        if (!tm.find()) return null;

        String inner = tm.group(1);
        String text = plain(inner);

        Matcher vm = VERSION.matcher(text);
        if (!vm.find()) return null;

        String platform = vm.group(1).toUpperCase(Locale.ROOT);
        if (!matches(platform, aliases)) return null;

        Firmware f = new Firmware();
        f.platform = platform;
        f.version = "V8-" + platform + "-LF1V" + vm.group(2);
        f.num = VersionUtil.number(f.version);
        f.source = "Telegram @" + CHANNEL;

        Matcher m = BUILD_DATE.matcher(text);
        if (m.find()) f.releaseDate = m.group(1).replaceAll("\\s+", " ").trim();

        m = REVISION.matcher(text);
        if (m.find()) f.buildNumber = m.group(1);

        m = SEC_PATCH.matcher(text);
        if (m.find()) f.securityPatch = m.group(1);

        m = OTA_SIZE.matcher(text);
        if (m.find()) f.size = Catalog.parseSize(m.group(1));

        f.changelog = summarize(text);
        f.fileName = "V8-" + platform + "-LF1V" + vm.group(2) + ".zip";

        Matcher hm = HREF.matcher(inner);
        while (hm.find()) {
            String href = unescape(hm.group(1));
            if (!href.startsWith("http")) continue;
            String lower = href.toLowerCase(Locale.ROOT);
            if (lower.contains("t.me/") || lower.contains("telegram.")) continue;
            if (MIRROR_HOST.matcher(href).find() || lower.contains(".zip")) {
                if (!f.links.contains(href)) f.links.add(href);
            }
        }
        return f;
    }

    private static boolean matches(String platform, Set<String> aliases) {
        if (aliases == null || aliases.isEmpty()) return true;
        for (String a : aliases) {
            if (a != null && a.equalsIgnoreCase(platform)) return true;
        }
        return false;
    }

    private static String summarize(String text) {
        String t = text.replaceAll("\\s+", " ").trim();
        int cut = t.toLowerCase(Locale.ROOT).indexOf("build date");
        if (cut > 40) t = t.substring(0, cut);
        if (t.length() > 420) t = t.substring(0, 420).trim() + "...";
        return t;
    }

    private static String plain(String html) {
        String t = html.replaceAll("(?i)<br\\s*/?>", "\n");
        t = t.replaceAll("(?s)<[^>]+>", " ");
        t = unescape(t);
        t = t.replace('\u00a0', ' ');
        return t.replaceAll("[ \\t]+", " ").trim();
    }

    private static String unescape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '&') {
                sb.append(ch);
                continue;
            }
            int semi = s.indexOf(';', i);
            if (semi < 0 || semi - i > 10) {
                sb.append(ch);
                continue;
            }
            String ent = s.substring(i + 1, semi);
            switch (ent) {
                case "amp": sb.append('&'); break;
                case "lt": sb.append('<'); break;
                case "gt": sb.append('>'); break;
                case "quot": sb.append('"'); break;
                case "apos": sb.append('\''); break;
                case "nbsp": sb.append(' '); break;
                default:
                    try {
                        if (ent.startsWith("#x") || ent.startsWith("#X")) {
                            sb.append((char) Integer.parseInt(ent.substring(2), 16));
                        } else if (ent.startsWith("#")) {
                            sb.append((char) Integer.parseInt(ent.substring(1)));
                        } else {
                            sb.append('&').append(ent).append(';');
                        }
                    } catch (NumberFormatException e) {
                        sb.append('&').append(ent).append(';');
                    }
            }
            i = semi;
        }
        return sb.toString();
    }
}
