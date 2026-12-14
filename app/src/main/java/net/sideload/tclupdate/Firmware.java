package net.sideload.tclupdate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Una version de firmware con sus espejos y datos de verificacion. */
public final class Firmware {

    public String platform = "";
    public String version = "";
    public int num = -1;
    public String buildNumber = "";
    public String releaseDate = "";
    public String changelog = "";
    public String securityPatch = "";
    public long size = -1;
    /** true solo si el tamano es exacto en bytes (Yandex), no una cifra formateada. */
    public boolean sizeExact = false;
    public String md5 = "";
    public String sha256 = "";
    public String source = "";
    public String fileName = "";
    public String directUrl = "";
    public boolean fromCatalog = false;

    /** Enlaces publicos tal cual aparecen en el post (Yandex, Drive, MediaFire...). */
    public final List<String> links = new ArrayList<>();

    public String label() {
        return version.isEmpty() ? "desconocida" : version;
    }

    public String shortLabel() {
        return VersionUtil.shortLabel(version);
    }

    public String sizeText() {
        if (size <= 0) return "tamano desconocido";
        double gb = size / (1024.0 * 1024.0 * 1024.0);
        if (gb >= 1.0) return String.format(Locale.US, "%.2f GB", gb);
        return String.format(Locale.US, "%.0f MB", size / (1024.0 * 1024.0));
    }

    public String checksumText() {
        StringBuilder sb = new StringBuilder();
        if (!md5.isEmpty()) sb.append("MD5: ").append(md5);
        if (!sha256.isEmpty()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append("SHA-256: ").append(sha256);
        }
        return sb.length() == 0 ? "sin checksum publicado" : sb.toString();
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append(label()).append("  ·  ").append(sizeText());
        if (!releaseDate.isEmpty()) sb.append("\nFecha: ").append(releaseDate);
        if (!securityPatch.isEmpty()) sb.append("  ·  parche de seguridad ").append(securityPatch);
        if (!buildNumber.isEmpty()) sb.append("\nBuild: ").append(buildNumber);
        if (!changelog.isEmpty()) sb.append("\n\n").append(changelog);
        sb.append("\n\n").append(checksumText());
        sb.append("\nOrigen: ").append(source);
        return sb.toString();
    }
}
