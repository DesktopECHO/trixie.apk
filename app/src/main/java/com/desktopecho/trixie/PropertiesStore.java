package com.desktopecho.trixie;

import android.content.Context;
import android.text.TextUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class PropertiesStore extends ParamUtils {

    public static final String name = "properties_conf";
    private static final String[] params = {"distrib", "arch", "suite", "source_path",
            "target_type", "target_path", "disk_size", "fs_type", "host_name", "user_name", "user_password",
            "privileged_users", "locale", "dns", "net_trigger", "power_trigger", "pulse_host", "pulse_port", "mounts", "include"};

    // An image of one of our releases (older versions saved these)
    private static final Pattern RELEASE_IMAGE = Pattern.compile(
            "^https://github\\.com/DesktopECHO/trixie\\.apk/releases/(latest/download|download/[^/]+)/(trixie|trixie32)\\.tar\\.xz$");

    // How the settings file holds the user's password (fixOutputParam)
    private static final String PASSWORD_MARK = "b64:";

    PropertiesStore() {
        super(name, params);
    }

    /**
     * Swaps an older release's image for this release's; other paths are kept.
     */
    static String currentSourcePath(Context c, String value) {
        if (value == null) return null;
        Matcher m = RELEASE_IMAGE.matcher(value.trim());
        if (!m.matches()) return value;
        return releaseImage(c, m.group(2).equals("trixie32"));
    }

    /**
     * This release's image: trixie.tar.xz, or trixie32.tar.xz for 32-bit ARM.
     */
    static String releaseImage(Context c, boolean arm32) {
        return c.getString(R.string.release_download) + BuildConfig.VERSION_NAME
                + (arm32 ? "/trixie32.tar.xz" : "/trixie.tar.xz");
    }

    /**
     * Whether Install downloads the image of one of our releases, not an
     * image the user chose.
     */
    boolean isReleaseImage(Context c) {
        return RELEASE_IMAGE.matcher(get(c, "source_path").trim()).matches();
    }

    @Override
    public String fixOutputParam(Context c, String key, String value) {
        switch (key) {
            case "user_password":
                if (value.isEmpty()) value = PrefStore.generatePassword();
                // the settings file is read by the shell: a password may hold
                // any character, as b64:BASE64 it holds none it would read
                // (core/profile decodes it)
                value = PASSWORD_MARK + android.util.Base64.encodeToString(
                        value.getBytes(java.nio.charset.StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
                break;
            case "host_name":
                value = PrefStore.hostName(value);
                break;
            case "source_path":
                value = currentSourcePath(c, value);
                break;
            case "mounts":
                if (!get(c, "is_mounts").equals("true")) value = "";
                break;
            case "include":
                Set<String> includes = new TreeSet<>();
                includes.add("bootstrap");
                includes.add("init");
                if (get(c, "is_pulse").equals("true")) {
                    includes.add("extra/pulse");
                } else {
                    includes.remove("extra/pulse");
                }
                value = TextUtils.join(" ", includes);
                break;
        }
        return value;
    }

    @Override
    public String fixInputParam(Context c, String key, String value) {
        if (value != null) {
            switch (key) {
                case "user_password":
                    if (value.startsWith(PASSWORD_MARK)) {
                        try {
                            value = new String(android.util.Base64.decode(value.substring(PASSWORD_MARK.length()),
                                    android.util.Base64.DEFAULT), java.nio.charset.StandardCharsets.UTF_8);
                        } catch (IllegalArgumentException e) {
                            // not one of ours: as it is
                        }
                    }
                    break;
                case "source_path":
                    value = currentSourcePath(c, value);
                    break;
                case "mounts":
                    if (!value.isEmpty()) set(c, "is_mounts", "true");
                    break;
                case "include":
                    List includes = Arrays.asList(value.split(" "));
                    if (includes.contains("extra/pulse")) set(c, "is_pulse", "true");
                    break;
            }
        }
        return value;
    }
}
