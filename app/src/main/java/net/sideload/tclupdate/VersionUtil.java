package net.sideload.tclupdate;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Utilidades para interpretar cadenas de firmware TCL tipo V8-R75PT01-LF1V636. */
public final class VersionUtil {

    private static final Pattern PLATFORM = Pattern.compile("V8-([A-Za-z0-9]+)-LF1V(\\d+)");
    private static final Pattern NUM = Pattern.compile("LF1V(\\d+)");

    private VersionUtil() {}

    public static String platform(String s) {
        if (s == null) return null;
        Matcher m = PLATFORM.matcher(s);
        if (m.find()) return m.group(1).toUpperCase();
        return null;
    }

    public static int number(String s) {
        if (s == null) return -1;
        Matcher m = NUM.matcher(s);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    public static String shortLabel(String s) {
        int n = number(s);
        if (n >= 0) return "V" + n;
        return (s == null || s.isEmpty()) ? "?" : s;
    }

    public static boolean isNewer(String candidate, String current) {
        int a = number(candidate);
        int b = number(current);
        return a >= 0 && b >= 0 && a > b;
    }
}
