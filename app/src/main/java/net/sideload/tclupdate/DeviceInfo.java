package net.sideload.tclupdate;

import android.os.Build;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** Datos reales del televisor leidos de propiedades del sistema. */
public final class DeviceInfo {

    public String model = "";
    public String device = "";
    public String firmware = "";
    public String platform = "";
    public String androidVersion = "";
    public String dnum = "";
    public String oemKey = "";
    public String fingerprint = "";
    public int versionNum = -1;

    public static DeviceInfo load() {
        DeviceInfo d = new DeviceInfo();
        d.model = prop("ro.product.model", Build.MODEL);
        d.device = prop("ro.product.device", Build.DEVICE);
        d.firmware = prop("ro.software.version_id",
                prop("persist.software.version_id", Build.DISPLAY));
        d.androidVersion = Build.VERSION.RELEASE;
        d.dnum = prop("persist.sys.device.dnum", "");
        d.oemKey = prop("ro.odm.tcl.oemkey1", "");
        d.fingerprint = Build.FINGERPRINT;
        d.platform = VersionUtil.platform(d.firmware);
        if (d.platform == null) {
            String cfg = prop("ro.odm.tcl.version.cfg_component", "");
            d.platform = VersionUtil.platform(cfg);
        }
        if (d.platform == null) d.platform = "";
        d.versionNum = VersionUtil.number(d.firmware);
        return d;
    }

    public String describe() {
        StringBuilder sb = new StringBuilder();
        sb.append("Modelo: ").append(model);
        if (!oemKey.isEmpty()) sb.append("  (").append(oemKey).append(")");
        sb.append("\nPlataforma: ").append(platform.isEmpty() ? "desconocida" : platform);
        sb.append("  ·  Android ").append(androidVersion);
        sb.append("\nFirmware: ").append(firmware.isEmpty() ? "desconocido" : firmware);
        if (!dnum.isEmpty()) sb.append("\nSerie (dnum): ").append(dnum);
        return sb.toString();
    }

    static String prop(String key, String fallback) {
        String value = getprop(key);
        return (value == null || value.isEmpty()) ? fallback : value;
    }

    static String getprop(String key) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"getprop", key});
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
            if (!p.waitFor(2, TimeUnit.SECONDS)) {
                p.destroy();
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return null;
        } finally {
            if (p != null) p.destroy();
        }
    }
}
