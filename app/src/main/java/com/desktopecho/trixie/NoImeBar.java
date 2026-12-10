package com.desktopecho.trixie;

import android.os.Build;

import java.lang.reflect.Field;
import java.util.List;

/**
 * No bar under Android's keyboard in gesture navigation.
 *
 * With gestures, Android 12 and later keep a strip under the keyboard (its
 * "hide" arrow and the keyboard switch), 48dp high, and below it the room
 * of the gesture bar, 24dp: room the desktop needs on a phone. A fabricated
 * overlay of "android" sets both heights (navigation_bar_frame_height,
 * navigation_bar_height) to 0, as LineageOS's "navigation hint" switch does
 * the second. The keyboard then reaches the bottom edge, and the gesture
 * bar's line is not drawn; the gestures work as before, and the back
 * gesture and the toolbar's keyboard button close the keyboard.
 *
 * An app can make overlays only for itself, and Android 14 takes no sizes
 * there ("cmd overlay fabricate", FabricatedOverlay), so the overlay is made
 * by {@link #main}, run as root with app_process from the app's own APK. It
 * is enabled only while the device uses gestures: with buttons, the same
 * heights are the button bar's, which it would hide. Android keeps the
 * overlay and its state across restarts.
 */
public class NoImeBar {

    static final String OWNER = "com.android.shell";
    static final String NAME = "TrixieNoImeBar";
    static final String OVERLAY = OWNER + ":" + NAME;
    private static final String TARGET = "android";
    private static final String[] RESOURCES = {
            "android:dimen/navigation_bar_frame_height",
            "android:dimen/navigation_bar_height",
            "android:dimen/navigation_bar_height_landscape",
            "android:dimen/navigation_bar_width",
    };
    private static final int TYPE_DIMENSION = 5; // TypedValue.TYPE_DIMENSION; 0 is 0px
    private static final int TYPE_INT_DEC = 16;  // TypedValue.TYPE_INT_DEC
    private static final int GESTURES = 2;       // Settings.Secure.NAVIGATION_MODE: gestural

    /**
     * The shell commands, for the root shell, that make the overlay if there
     * is none, and enable it with gestures or disable it with buttons. They
     * change nothing when it is as it should be: a change restarts Android's
     * activities' resources, and the desktop's client with them, so they run
     * before the client opens.
     */
    static String script(String apk, boolean keepBar) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
            return "";
        // Trixie Launcher keeps the navigation bar whole: the overlay is off
        return "o=\"$(cmd overlay list " + TARGET + " 2>/dev/null | grep -F '" + OVERLAY + "')\"; "
                + "if [ " + (keepBar ? "1" : "0") + " = 0 ] && [ \"$(settings get secure navigation_mode)\" = " + GESTURES + " ]; then "
                + "[ -n \"$o\" ] || CLASSPATH=\"" + apk.replace("\"", "\\\"") + "\" app_process /system/bin " + NoImeBar.class.getName() + " >/dev/null 2>&1; "
                + "case \"$o\" in *'[x]'*) ;; *) cmd overlay enable --user 0 " + OVERLAY + " >/dev/null 2>&1 ;; esac; "
                + "else case \"$o\" in *'[x]'*) cmd overlay disable --user 0 " + OVERLAY + " >/dev/null 2>&1 ;; esac; fi; ";
    }

    /**
     * Registers the overlay, through Android's overlay manager. Run as root
     * by app_process (see {@link #script}); with "off", removes it. Its
     * classes are Android's own, not the app's: reached by reflection.
     */
    public static void main(String[] args) throws Throwable {
        boolean off = args.length > 0 && args[0].equals("off");
        Object binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "overlay");
        Object manager = Class.forName("android.content.om.IOverlayManager$Stub")
                .getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
        Class<?> builder = Class.forName("android.content.om.OverlayManagerTransaction$Builder");
        Object transaction = builder.getConstructor().newInstance();
        if (off) {
            Class<?> id = Class.forName("android.content.om.OverlayIdentifier");
            builder.getMethod("unregisterFabricatedOverlay", id)
                    .invoke(transaction, id.getConstructor(String.class, String.class).newInstance(OWNER, NAME));
        } else {
            Class<?> fabricated = Class.forName("android.content.om.FabricatedOverlay");
            Object overlay;
            try {
                // Android 12 and 13
                Class<?> made = Class.forName("android.content.om.FabricatedOverlay$Builder");
                Object b = made.getConstructor(String.class, String.class, String.class)
                        .newInstance(OWNER, NAME, TARGET);
                for (String resource : RESOURCES)
                    made.getMethod("setResourceValue", String.class, int.class, int.class)
                            .invoke(b, resource, TYPE_DIMENSION, 0);
                overlay = made.getMethod("build").invoke(b);
            } catch (ReflectiveOperationException e) {
                // Android 14 and later take only whole numbers (types 16 to
                // 31) there: the value is set as one, then its entry, which
                // goes to the overlay manager as it is, made a size (0 is 0px).
                overlay = fabricated.getConstructor(String.class, String.class).newInstance(NAME, TARGET);
                fabricated.getMethod("setOwningPackage", String.class).invoke(overlay, OWNER);
                for (String resource : RESOURCES)
                    fabricated.getMethod("setResourceValue", String.class, int.class, int.class, String.class)
                            .invoke(overlay, resource, TYPE_INT_DEC, 0, null);
                for (Field f : fabricated.getDeclaredFields()) {
                    if (!f.getType().getName().equals("android.os.FabricatedOverlayInternal"))
                        continue;
                    f.setAccessible(true);
                    Object internal = f.get(overlay);
                    for (Object entry : (List<?>) internal.getClass().getField("entries").get(internal))
                        entry.getClass().getField("dataType").setInt(entry, TYPE_DIMENSION);
                }
            }
            builder.getMethod("registerFabricatedOverlay", fabricated).invoke(transaction, overlay);
        }
        Object done = builder.getMethod("build").invoke(transaction);
        manager.getClass().getMethod("commit", Class.forName("android.content.om.OverlayManagerTransaction"))
                .invoke(manager, done);
        System.out.println(off ? "removed" : "registered");
    }
}
