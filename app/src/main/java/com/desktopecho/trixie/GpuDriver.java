package com.desktopecho.trixie;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The GPU setting (gpu_driver, GPU_DRIVER in cli.conf): the way the
 * container's programs draw. The container's start tries the paths and keeps
 * those that work as files in the app's gpu folder (include/core/gpu); the
 * setting offers them, and takes effect at the next start.
 */
public class GpuDriver {

    public static final String AUTO = "auto";
    public static final String TURNIP = "turnip";
    public static final String HYBRIS = "hybris";
    public static final String VIRGL = "virgl";
    public static final String SOFTWARE = "software";

    // in the order automatic takes them
    private static final String[] PATHS = {TURNIP, HYBRIS, VIRGL};

    /** A path's name, the same in every language; Device Info has it too. */
    public static String name(String path) {
        switch (path) {
            case TURNIP:
                return "Turnip";
            case HYBRIS:
                return "Hybris";
            case VIRGL:
                return "VirGL";
            default:
                return "Software";
        }
    }

    private static File folder(Context c) {
        return new File(PrefStore.getEnvDir(c), "gpu");
    }

    /**
     * What automatic takes on this device, or null before the container's
     * first start, which finds out.
     */
    public static String automatic(Context c) {
        if (!new File(folder(c), "for").exists()) return null;
        for (String path : PATHS)
            if (new File(folder(c), path).exists()) return path;
        return SOFTWARE;
    }

    /**
     * What can be chosen: automatic, each path that works here, and
     * software; also the one that is set, where it no longer works.
     */
    public static List<String> choices(Context c, String set) {
        List<String> choices = new ArrayList<>();
        choices.add(AUTO);
        for (String path : PATHS)
            if (path.equals(set) || new File(folder(c), path).exists()) choices.add(path);
        choices.add(SOFTWARE);
        return choices;
    }
}
