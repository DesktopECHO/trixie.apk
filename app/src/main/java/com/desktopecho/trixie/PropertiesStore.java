package com.desktopecho.trixie;

import android.content.Context;
import android.text.TextUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

class PropertiesStore extends ParamUtils {

    public static final String name = "properties_conf";
    private static final String[] params = {"distrib", "arch", "suite", "source_path",
            "target_type", "target_path", "disk_size", "fs_type", "user_name", "user_password",
            "privileged_users", "locale", "dns", "net_trigger", "power_trigger", "pulse_host", "pulse_port", "mounts", "include"};

    PropertiesStore() {
        super(name, params);
    }

    @Override
    public String fixOutputParam(Context c, String key, String value) {
        switch (key) {
            case "user_password":
                if (value.isEmpty()) value = PrefStore.generatePassword();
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
