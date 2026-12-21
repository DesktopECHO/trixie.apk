package com.desktopecho.trixie;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Environment;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.TaskStackBuilder;

import java.io.File;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

import com.desktopecho.trixie.activity.MainActivity;

import static com.desktopecho.trixie.App.SERVICE_CHANNEL_ID;

public class PrefStore {

    private final static SettingsStore SETTINGS = new SettingsStore();
    private final static PropertiesStore PROPERTIES = new PropertiesStore();
    final static int NOTIFY_ID = 1;

    /**
     * Get application version
     *
     * @return version, format versionName-versionCode
     */
    public static String getVersion() {
        return BuildConfig.VERSION_NAME + "-" + BuildConfig.VERSION_CODE;
    }

    /**
     * Get environment directory
     *
     * @param c context
     * @return path, e.g. /data/data/package/files
     */
    /**
     * Get the installation path of the current profile, as it is set
     */
    public static String getTargetPath(Context c) {
        // Not set here: an install's profile keeps its folder, whatever the default now is.
        if (!PROPERTIES.isSet(c, "target_path")) {
            String saved = PROPERTIES.fromConf(getPropertiesConfFile(c), "TARGET_PATH");
            if (saved != null && !saved.isEmpty()) {
                PROPERTIES.set(c, "target_path", saved);
                return saved;
            }
        }
        return PROPERTIES.get(c, "target_path");
    }

    public static String getEnvDir(Context c) {
        String envDir = SETTINGS.get(c, "env_dir");
        if (envDir.isEmpty()) {
            envDir = c.getFilesDir().getAbsolutePath();
        }
        return envDir;
    }

    /**
     * Get config directory
     *
     * @param c context
     * @return path, e.g. ${ENV_DIR}/config
     */
    static String getConfigDir(Context c) {
        return getEnvDir(c) + "/config";
    }

    /**
     * Get bin directory
     *
     * @param c context
     * @return path, e.g. ${ENV_DIR}/bin
     */
    public static String getBinDir(Context c) {
        return getEnvDir(c) + "/bin";
    }

    /**
     * Get tmp directory
     *
     * @param c context
     * @return path, e.g. ${ENV_DIR}/tmp
     */
    static String getTmpDir(Context c) {
        return getEnvDir(c) + "/tmp";
    }

    /**
     * Dump settings to configuration file
     *
     * @param c context
     * @return true if success
     */
    public static boolean dumpSettings(Context c) {
        return SETTINGS.dump(c, getSettingsConfFile(c));
    }

    /**
     * Restore settings from configuration file
     *
     * @param c context
     * @return true if success
     */
    public static boolean restoreSettings(Context c) {
        return SETTINGS.restore(c, getSettingsConfFile(c));
    }

    /**
     * Dump profile to configuration file
     *
     * @param c context
     * @return true if success
     */
    public static boolean dumpProperties(Context c) {
        return PROPERTIES.dump(c, getPropertiesConfFile(c));
    }

    /**
     * Restore profile from configuration file
     *
     * @param c context
     * @return true if success
     */
    public static boolean restoreProperties(Context c) {
        PROPERTIES.clear(c, true);
        return PROPERTIES.restore(c, getPropertiesConfFile(c));
    }

    /**
     * Get shared name for settings
     *
     * @return name
     */
    public static String getSettingsSharedName() {
        return SettingsStore.name;
    }

    /**
     * Get shared name for properties
     *
     * @return name
     */
    public static String getPropertiesSharedName() {
        return PropertiesStore.name;
    }

    /**
     * Get language code
     *
     * @param c context
     * @return language code, e.g. "en"
     */
    private static String getLanguage(Context c) {
        String language = SETTINGS.get(c, "language");
        if (language.length() == 0) {
            String countryCode = Locale.getDefault().getLanguage();
            switch (countryCode) {
                case "de":
                case "es":
                case "fr":
                case "in":
                case "it":
                case "ko":
                case "pl":
                case "pt":
                case "ru":
                case "sk":
                case "vi":
                case "zh":
                    language = countryCode;
                    break;
                default:
                    language = "en";
            }
            SETTINGS.set(c, "language", language);
        }
        return language;
    }

    /**
     * Get application theme resource id
     *
     * @param c context
     * @return resource id
     */
    public static int getTheme(Context c) {
        String theme = SETTINGS.get(c, "theme");
        int themeId = R.style.DarkTheme;
        switch (theme) {
            case "dark":
                themeId = R.style.DarkTheme;
                break;
            case "light":
                themeId = R.style.LightTheme;
                break;
        }
        return themeId;
    }

    /**
     * Get font size
     *
     * @param c context
     * @return font size
     */
    /**
     * The desktop's size as a percentage of the display's own resolution:
     * 100 is every pixel, 50 half as many each way, drawn by the container
     * and enlarged by the display. 25 to 100; anything else is 100.
     *
     * @param c context
     * @return the percentage
     */
    public static int getDisplayScale(Context c) {
        int scale;
        try {
            scale = Integer.parseInt(SETTINGS.get(c, "displayscale").trim());
        } catch (Exception e) {
            scale = 100;
        }
        if (scale < 25 || scale > 100) {
            scale = 100;
            SETTINGS.set(c, "displayscale", "100");
        }
        return scale;
    }

    public static int getFontSize(Context c) {
        int fontSizeInt;
        String fontSize = SETTINGS.get(c, "fontsize");
        try {
            fontSizeInt = Integer.parseInt(fontSize);
        } catch (Exception e) {
            fontSize = c.getString(R.string.fontsize);
            fontSizeInt = Integer.parseInt(fontSize);
            SETTINGS.set(c, "fontsize", fontSize);
        }
        return fontSizeInt;
    }

    /**
     * Get maximum limit to scroll
     *
     * @param c context
     * @return number of lines
     */
    static int getMaxLines(Context c) {
        int maxLinesInt;
        String maxLines = SETTINGS.get(c, "maxlines");
        try {
            maxLinesInt = Integer.parseInt(maxLines);
        } catch (Exception e) {
            maxLines = c.getString(R.string.maxlines);
            maxLinesInt = Integer.parseInt(maxLines);
            SETTINGS.set(c, "maxlines", maxLines);
        }
        return maxLinesInt;
    }

    /**
     * Timestamp is enabled
     *
     * @param c context
     * @return true if enabled
     */
    static Boolean isTimestamp(Context c) {
        return SETTINGS.get(c, "timestamp").equals("true");
    }

    /**
     * Debug mode is enabled
     *
     * @param c context
     * @return true if enabled
     */
    static Boolean isDebugMode(Context c) {
        return SETTINGS.get(c, "debug_mode").equals("true");
    }

    /**
     * Trace mode is enabled
     *
     * @param c context
     * @return true if enabled
     */
    static Boolean isTraceMode(Context c) {
        return SETTINGS.get(c, "trace_mode").equals("true");
    }

    /**
     * Logging is enabled
     *
     * @param c context
     * @return true if enabled
     */
    static Boolean isLogger(Context c) {
        return SETTINGS.get(c, "logger").equals("true");
    }

    /**
     * Get path of log file
     *
     * @param c context
     * @return path
     */
    public static String getLogFile(Context c) {
        String logFile = SETTINGS.get(c, "logfile");
        if (!logFile.contains("/")) {
            String storageDir = Environment.getExternalStorageDirectory().getAbsolutePath();
            logFile = storageDir + "/" + logFile;
        }
        return logFile;
    }

    /**
     * Screen lock is enabled
     *
     * @param c context
     * @return true if enabled
     */
    public static Boolean isScreenLock(Context c) {
        return SETTINGS.get(c, "screenlock").equals("true");
    }

    /**
     * Wifi lock is enabled
     *
     * @param c context
     * @return true if enabled
     */
    public static Boolean isWifiLock(Context c) {
        return SETTINGS.get(c, "wifilock").equals("true");
    }

    /**
     * Wake lock is enabled
     *
     * @param c context
     * @return true if enabled
     */
    public static Boolean isWakeLock(Context c) {
        return SETTINGS.get(c, "wakelock").equals("true");
    }

    /**
     * Whether Trixie Launcher is on: automatic start is, and it is what it
     * starts. The app is Android's home screen then and opens the desktop at
     * boot and at Home (TrixieLauncher). Off by default.
     *
     * @param c context
     * @return true if on
     */
    public static boolean isTrixieLauncher(Context c) {
        return isAutostart(c) && AUTOSTART_LAUNCHER.equals(getAutostartMode(c));
    }

    /**
     * Battery protection is on (its checkbox)
     *
     * @param c context
     * @return true if on
     */
    public static boolean isBatteryOn(Context c) {
        return SETTINGS.get(c, "battery_on").equals("true");
    }

    /** The user, or the settings screen for them, has set battery protection. */
    static boolean isBatterySet(Context c) {
        return SETTINGS.isSet(c, "battery_on");
    }

    /**
     * Battery protection is off because the device limits charging itself,
     * not by the user's choice (Battery.settle)
     *
     * @param c context
     * @return true if so
     */
    static boolean isBatteryLeftOff(Context c) {
        return c.getSharedPreferences(getSettingsSharedName(), Context.MODE_PRIVATE)
                .getBoolean("battery_left_off", false);
    }

    /** Turns battery protection off for that reason, or on again; also in cli.conf. */
    static void leaveBatteryOff(Context c, boolean off) {
        android.content.SharedPreferences.Editor edit =
                c.getSharedPreferences(getSettingsSharedName(), Context.MODE_PRIVATE).edit();
        if (off) edit.putBoolean("battery_on", false).putBoolean("battery_left_off", true);
        // its default, on, as nobody has set it
        else edit.remove("battery_on").remove("battery_left_off");
        edit.apply();
        dumpSettings(c);
    }

    /** The user turned battery protection on or off: it stays so. */
    public static void batteryChosen(Context c) {
        c.getSharedPreferences(getSettingsSharedName(), Context.MODE_PRIVATE).edit()
                .remove("battery_left_off").apply();
    }

    /**
     * Battery protection's maximum charge, as set
     *
     * @param c context
     * @return percent; 100 is off
     */
    public static String getBatteryMax(Context c) {
        return SETTINGS.get(c, "battery_max");
    }

    /**
     * Battery protection's minimum charge, where charging resumes, as set
     *
     * @param c context
     * @return percent
     */
    public static String getBatteryMin(Context c) {
        return SETTINGS.get(c, "battery_min");
    }

    /** What automatic start starts with Android (autostart_mode). */
    // the container, without the desktop
    public static final String AUTOSTART_SERVER = "server";
    // the container, and the desktop once it runs
    public static final String AUTOSTART_DESKTOP = "desktop";
    // the desktop, as Android's home screen (TrixieLauncher)
    public static final String AUTOSTART_LAUNCHER = "launcher";

    /**
     * Automatic start (its checkbox): the container starts with Android. Off
     * until the user ticks it.
     *
     * @param c context
     * @return true if enabled
     */
    public static boolean isAutostart(Context c) {
        return SETTINGS.get(c, "autostart_on").equals("true");
    }

    /**
     * What automatic start starts, also while it is off
     *
     * @param c context
     * @return AUTOSTART_SERVER, AUTOSTART_DESKTOP or AUTOSTART_LAUNCHER
     */
    public static String getAutostartMode(Context c) {
        String mode = SETTINGS.get(c, "autostart_mode");
        return AUTOSTART_DESKTOP.equals(mode) || AUTOSTART_LAUNCHER.equals(mode) ? mode : AUTOSTART_SERVER;
    }

    /**
     * Keeps automatic start's settings. TrixieLauncher.setAutostart also
     * does what they say.
     */
    static void setAutostart(Context c, boolean on, String mode, int delay) {
        SETTINGS.set(c, "autostart_mode", mode);
        SETTINGS.set(c, "autostart_delay", String.valueOf(delay));
        SETTINGS.set(c, "autostart_on", on ? "true" : "false");
    }

    /**
     * Automatic start was three checkboxes (autostart_server, autostart for
     * the desktop, trixie_launcher): what they said, in the one it is now.
     * Of several, the one that did most.
     *
     * @param c context
     */
    static void migrateAutostart(Context c) {
        android.content.SharedPreferences pref =
                c.getSharedPreferences(getSettingsSharedName(), Context.MODE_PRIVATE);
        java.util.Map<String, ?> all = pref.getAll();
        String[] old = {"trixie_launcher", "autostart", "autostart_server"};
        String[] modes = {AUTOSTART_LAUNCHER, AUTOSTART_DESKTOP, AUTOSTART_SERVER};
        android.content.SharedPreferences.Editor edit = null;
        String mode = null;
        for (int i = 0; i < old.length; i++) {
            Object value = all.get(old[i]);
            if (value == null) continue;
            if (edit == null) edit = pref.edit();
            edit.remove(old[i]);
            if (mode == null && "true".equals(value.toString())) mode = modes[i];
        }
        if (edit == null) return;
        if (mode != null && !all.containsKey("autostart_on"))
            edit.putBoolean("autostart_on", true).putString("autostart_mode", mode);
        edit.apply();
        dumpSettings(c);
    }

    /**
     * The delay of automatic start was 30 seconds by default, and kept as if
     * it had been chosen: a 30 from then is the 0 it is now. Once, so a 30
     * set from here on stays.
     *
     * @param c context
     */
    static void migrateAutostartDelay(Context c) {
        android.content.SharedPreferences done =
                c.getSharedPreferences("migrated", Context.MODE_PRIVATE);
        if (done.getBoolean("autostart_delay", false)) return;
        android.content.SharedPreferences pref =
                c.getSharedPreferences(getSettingsSharedName(), Context.MODE_PRIVATE);
        Object delay = pref.getAll().get("autostart_delay");
        if (delay != null && "30".equals(delay.toString())) {
            pref.edit().putString("autostart_delay", "0").apply();
            dumpSettings(c);
        }
        done.edit().putBoolean("autostart_delay", true).apply();
    }

    /**
     * What a start of the container does with the desktop (cli.sh start
     * -d), at Android's boot, after Install or from a button: with Server as
     * what starts with Android, nothing, as the desktop opens there only when
     * it is asked for; else it opens it.
     *
     * @param c context
     * @return open or none
     */
    public static String getStartDesktop(Context c) {
        return isAutostart(c) && AUTOSTART_SERVER.equals(getAutostartMode(c)) ? "none" : "open";
    }

    /**
     * The boot receiver on or off, as automatic start is
     *
     * @param c context
     */
    public static void applyAutostart(Context c) {
        c.getPackageManager().setComponentEnabledSetting(
                new android.content.ComponentName(c, com.desktopecho.trixie.receiver.BootReceiver.class),
                isAutostart(c) ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP);
    }

    /**
     * Get Auto start delay
     *
     * @param c context
     * @return Auto start delay in seconds
     */
    public static Integer getAutostartDelay(Context c) {
        try {
            return Integer.parseInt(SETTINGS.get(c, "autostart_delay"));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Track changes of the network status is enabled
     *
     * @param c context
     * @return true if enabled
     */
    public static Boolean isNetTrack(Context c) {
        return SETTINGS.get(c, "nettrack").equals("true");
    }

    /**
     * Track changes of the power status is enabled
     *
     * @param c context
     * @return true if enabled
     */
    public static Boolean isPowerTrack(Context c) {
        return SETTINGS.get(c, "powertrack").equals("true");
    }

    /**
     * Get PATH variable
     *
     * @param c context
     * @return path, e.g. ${ENV_DIR}/bin
     */
    static String getPath(Context c) {
        String path = SETTINGS.get(c, "path");
        if (path.isEmpty()) path = getBinDir(c);
        return path;
    }

    /**
     * Which path to SH
     *
     * @param c context
     * @return path, e.g. /system/bin/sh
     */
    static String getShell(Context c) {
        String[] path = getPath(c).split(":");
        String shell = "/system/bin/sh";
        for (String p : path) {
            shell = p + "/sh";
            File f = new File(shell);
            if (f.exists()) break;
        }
        return shell;
    }

    /**
     * Get repository URL
     *
     * @param c context
     * @return url
     */
    public static String getRepositoryUrl(Context c) {
        return SETTINGS.get(c, "repository_url");
    }

    /**
     * Set repository URL
     *
     * @param c context
     */
    public static void setRepositoryUrl(Context c, String url) {
        SETTINGS.set(c, "repository_url", url);
    }

    /**
     * Telnet is enabled
     *
     * @param c context
     * @return true if enabled
     */
    static Boolean isTelnet(Context c) {
        return SETTINGS.get(c, "is_telnet").equals("true");
    }

    /**
     * Get telnetd port
     *
     * @param c context
     * @return port
     */
    static String getTelnetPort(Context c) {
        return SETTINGS.get(c, "telnet_port");
    }

    /**
     * Is telnetd localhost
     *
     * @param c context
     * @return true if localhost
     */
    static boolean isTelnetLocalhost(Context c) {
        return SETTINGS.get(c, "telnet_localhost").equals("true");
    }

    /**
     * Get global configuration file path
     *
     * @param c context
     * @return path of cli.conf
     */
    static File getSettingsConfFile(Context c) {
        return new File(getEnvDir(c) + "/cli.conf");
    }

    /**
     * Get profile configuration path
     *
     * @param c context
     * @return path of profile
     */
    static File getPropertiesConfFile(Context c) {
        return new File(getConfigDir(c) + "/" + getProfileName(c) + ".conf");
    }

    /**
     * Get current profile
     *
     * @param c context
     * @return profile
     */
    public static String getProfileName(Context c) {
        return SETTINGS.get(c, "profile");
    }

    /**
     * Set current profile
     *
     * @param c context
     */
    public static void changeProfile(Context c, String profile) {
        SETTINGS.set(c, "profile", profile);
        dumpSettings(c);
        File confFile = getPropertiesConfFile(c);
        if (!confFile.exists()) {
            PROPERTIES.clear(c, true);
            PROPERTIES.dump(c, confFile);
        }
    }

    /**
     * Set application locale
     *
     * @param c context
     */
    public static void setLocale(Context c) {
        String language = getLanguage(c);
        Locale locale = new Locale(language);
        Locale.setDefault(locale);
        Configuration config = new Configuration();
        config.locale = locale;
        c.getResources().updateConfiguration(config, c.getResources().getDisplayMetrics());
    }

    /**
     * Load list of mount points
     *
     * @param c context
     * @return list of mount points
     */
    public static List<String> getMountsList(Context c) {
        String str = PROPERTIES.get(c, "mounts");
        List<String> list = new ArrayList<>();
        if (!str.isEmpty()) Collections.addAll(list, str.split(" "));
        return list;
    }

    /**
     * Save list of mount points
     *
     * @param c    context
     * @param list list of mount points
     */
    public static void setMountsList(Context c, List<String> list) {
        PROPERTIES.set(c, "mounts", TextUtils.join(" ", list));
    }

    /**
     * A host name as it may be written: letters, digits and hyphens, at most
     * 63, neither first nor last a hyphen. Without one, the device's name.
     *
     * @param value what was typed, or nothing
     * @return the host name
     */
    public static String hostName(String value) {
        return cleanHostName(value);
    }

    /**
     * The container's host name, as Properties has it: without one there,
     * the device's name.
     */
    public static String getHostName(Context c) {
        return cleanHostName(PROPERTIES.get(c, "host_name"));
    }

    /** The container's user, as Properties has it (Install's dialog sets it). */
    public static String getUserName(Context c) {
        return PROPERTIES.get(c, "user_name");
    }

    /**
     * The user and password Install's dialog was given, for the next deploy:
     * the user also gets the privileged groups, as Container setup gives them,
     * and the settings file is written now, as the deploy reads it.
     */
    public static void setAccount(Context c, String name, String password) {
        // as text, whatever they are: set() keeps "true" and "false" as switches
        c.getSharedPreferences(PropertiesStore.name, Context.MODE_PRIVATE).edit()
                .putString("user_name", name)
                .putString("user_password", password)
                .putString("privileged_users",
                        c.getString(R.string.privileged_users).replace("android", name))
                .commit();
        PROPERTIES.dump(c, getPropertiesConfFile(c));
    }

    private static String cleanHostName(String value) {
        if (value == null || value.trim().isEmpty()) value = android.os.Build.DEVICE;
        if (value == null) value = "";
        value = value.trim().replaceAll("[ _]", "-").replaceAll("[^A-Za-z0-9-]", "")
                .replaceAll("-+", "-").replaceAll("^-", "");
        if (value.length() > 63) value = value.substring(0, 63);
        value = value.replaceAll("-$", "");
        return value.isEmpty() ? "Trixie" : value;
    }

    /**
     * Generate password
     *
     * @return plain password
     */
    public static String generatePassword() {
        return Long.toHexString(Double.doubleToLongBits(Math.random())).substring(8);
    }

    /**
     * Get hardware architecture
     *
     * @param arch unformated architecture
     * @return arm, arm_64
     */
    public static String getArch(String arch) {
        String march = "unknown";
        if (arch.length() > 0) {
            char a = arch.toLowerCase().charAt(0);
            switch (a) {
                case 'a':
                    if (arch.contains("64")) march = "arm_64";
                    else march = "arm";
                    break;
            }
        }
        return march;
    }

    /**
     * Get current hardware architecture
     *
     * @return arm, arm_64
     */
    public static String getArch() {
        return getArch(System.getProperty("os.arch"));
    }

    /**
     * The device's address as others on its network reach it: an IPv4
     * address of a connected Wi-Fi or Ethernet network, else of the network
     * Android uses, else of any interface; null when there is none. A
     * mobile network's or a VPN's address comes after the local network's,
     * as that is where the container's services are used from. (All of it
     * exists on Android 5.)
     *
     * @param c context
     * @return ip address, or null
     */
    @SuppressWarnings("deprecation")
    public static String getLocalIpAddress(Context c) {
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo active = cm.getActiveNetworkInfo();
            String ofActive = null;
            for (android.net.Network network : cm.getAllNetworks()) {
                android.net.NetworkInfo info = cm.getNetworkInfo(network);
                android.net.LinkProperties properties = cm.getLinkProperties(network);
                if (info == null || !info.isConnected() || properties == null) continue;
                String found = null;
                for (android.net.LinkAddress link : properties.getLinkAddresses()) {
                    InetAddress a = link.getAddress();
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        found = a.getHostAddress();
                        break;
                    }
                }
                if (found == null) continue;
                int type = info.getType();
                if (type == android.net.ConnectivityManager.TYPE_WIFI
                        || type == android.net.ConnectivityManager.TYPE_ETHERNET) return found;
                if (ofActive == null && active != null && type == active.getType()) ofActive = found;
            }
            if (ofActive != null) return ofActive;
        } catch (RuntimeException e) {
            // the interfaces say
        }
        String ip = getLocalIpAddress();
        return "127.0.0.1".equals(ip) ? null : ip;
    }

    /**
     * Get local IP address
     *
     * @return ip address
     */
    public static String getLocalIpAddress() {
        String ip = "127.0.0.1";
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface
                    .getNetworkInterfaces(); en.hasMoreElements(); ) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> enumIpAddr = intf
                        .getInetAddresses(); enumIpAddr.hasMoreElements(); ) {
                    InetAddress inetAddress = enumIpAddr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && inetAddress instanceof Inet4Address) {
                        ip = inetAddress.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            e.printStackTrace();
        }
        return ip;
    }

    /**
     * The default of a container property for this device (ParamUtils),
     * such as the Source path of its architecture's image
     *
     * @param c   context
     * @param key property
     * @return its default
     */
    public static String getPropertyDefault(Context c, String key) {
        return ParamUtils.defaultValue(c, key);
    }

    /**
     * See PropertiesStore.isReleaseImage.
     */
    public static boolean isReleaseImage(Context c) {
        return PROPERTIES.isReleaseImage(c);
    }

    /** Where Install takes the image from (Container setup's Source path). */
    public static String getSourcePath(Context c) {
        return PROPERTIES.get(c, "source_path").trim();
    }

    /**
     * See PropertiesStore.currentSourcePath.
     */
    public static String getCurrentSourcePath(Context c, String value) {
        return PropertiesStore.currentSourcePath(c, value);
    }

    /**
     * Get Android resource id
     *
     * @param c            context
     * @param resourceName variable name
     * @param resourceType resource type
     * @return resource id
     */
    public static int getResourceId(Context c, String resourceName, String resourceType) {
        try {
            return c.getResources().getIdentifier(resourceName, resourceType, c.getPackageName());
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * Show the notification and keep the application running: starts the
     * service that holds both, or has a running one read the settings again.
     *
     * @param context context
     * @param intent  not used
     */
    public static void showNotification(Context context, Intent intent) {
        KeepAliveService.start(context);
    }

    /**
     * The notification of the service that keeps the application running.
     *
     * @param context context
     * @param intent  the activity to open from the notification, or null
     * @return notification
     */
    static Notification buildNotification(Context context, Intent intent) {
        setLocale(context);
        NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(context, SERVICE_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.notification_current_profile)
                        + ": " + getProfileName(context));

        Intent resultIntent = intent;
        if (resultIntent == null) resultIntent = new Intent(context, MainActivity.class);
        TaskStackBuilder stackBuilder = TaskStackBuilder.create(context);
        stackBuilder.addParentStack(MainActivity.class);
        stackBuilder.addNextIntent(resultIntent);
        PendingIntent resultPendingIntent = stackBuilder.getPendingIntent(1, PendingIntent.FLAG_UPDATE_CURRENT);
        notificationBuilder.setContentIntent(resultPendingIntent);

        Intent startReceive = new Intent();
        startReceive.setAction("com.desktopecho.trixie.BROADCAST_ACTION");
        startReceive.putExtra("start", true);
        PendingIntent pendingIntentStart = PendingIntent.getBroadcast(context, 3, startReceive, PendingIntent.FLAG_UPDATE_CURRENT);
        notificationBuilder.addAction(R.drawable.ic_play_arrow_24dp, context.getString(R.string.menu_start), pendingIntentStart);

        Intent stopReceive = new Intent();
        stopReceive.setAction("com.desktopecho.trixie.BROADCAST_ACTION");
        stopReceive.putExtra("stop", true);
        PendingIntent pendingIntentStop = PendingIntent.getBroadcast(context, 4, stopReceive, PendingIntent.FLAG_UPDATE_CURRENT);
        notificationBuilder.addAction(R.drawable.ic_stop_24dp, context.getString(R.string.menu_stop), pendingIntentStop);
        notificationBuilder.setOngoing(true);
        notificationBuilder.setWhen(0);
        return notificationBuilder.build();
    }

    /**
     * Stop the service that keeps the application running, and with it take
     * the notification away.
     *
     * @param context context
     */
    public static void hideNotification(Context context) {
        KeepAliveService.stop(context);
        NotificationManager notificationManager = (NotificationManager) context
                .getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager != null) notificationManager.cancel(NOTIFY_ID);
    }
}
