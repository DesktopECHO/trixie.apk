package com.desktopecho.trixie;

import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class EnvUtils {

    /**
     * Extract file to env directory
     *
     * @param c         context
     * @param target    target directory
     * @param rootAsset root asset name
     * @param path      path to asset file
     * @return true if success
     */
    private static boolean extractFile(Context c, String target, String rootAsset, String path) {
        AssetManager assetManager = c.getAssets();

        try (InputStream in = assetManager.open(rootAsset + path)) {
            File fname = new File(target + path);
            fname.delete();
            try (OutputStream out = new FileOutputStream(fname)) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                out.flush();
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Extract path to env directory
     *
     * @param c         context
     * @param target    target directory
     * @param rootAsset root asset name
     * @param path      path to asset directory
     * @return true if success
     */
    private static boolean extractDir(Context c, String target, String rootAsset, String path) {
        AssetManager assetManager = c.getAssets();
        try {
            String[] assets = assetManager.list(rootAsset + path);
            if (assets.length == 0) {
                if (!extractFile(c, target, rootAsset, path)) return false;
            } else {
                String fullPath = target + path;
                File dir = new File(fullPath);
                if (!dir.exists()) dir.mkdir();
                for (String asset : assets) {
                    if (!extractDir(c, target, rootAsset, path + "/" + asset))
                        return false;
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
            return false;
        }
        return true;
    }

    /**
     * Recursive remove all from directory
     *
     * @param path path to directory
     */
    private static void cleanDirectory(File path) {
        if (path == null) return;
        if (path.exists()) {
            clearDir(path);
            path.delete();
        }
    }

    /**
     * Recursive set permissions to directory
     *
     * @param path path to directory
     */
    private static void setPermissions(File path, Boolean executable) {
        if (path == null) return;
        // a link is left as it is, and not followed
        if (path.exists() && !isSymlink(path)) {
            path.setReadable(true, false);
            if (path.isDirectory()) {
                path.setExecutable(true, false);
                File[] list = path.listFiles();
                if (list == null) return;
                for (File f : list) {
                    setPermissions(f, executable);
                }
            } else {
                path.setExecutable(executable, false);
            }
        }
    }

    /**
     * Update version file
     *
     * @param c context
     * @return true if success
     */
    /**
     * What the version file holds: the app's version and the moment this APK
     * was installed. With the version alone, an APK rebuilt under the same
     * version number kept the files of the one before it.
     *
     * @param c context
     * @return version of the unpacked files
     */
    private static String envVersion(Context c) {
        String version = PrefStore.getVersion();
        try {
            return version + "-" + c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0).lastUpdateTime;
        } catch (Exception e) {
            return version;
        }
    }

    private static boolean setVersion(Context c) {
        String f = PrefStore.getEnvDir(c) + "/version";
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(f))) {
            bw.write(envVersion(c));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Check latest env version
     *
     * @param c context
     * @return true if success
     */
    public static boolean isLatestVersion(Context c) {
        File f = new File(PrefStore.getEnvDir(c) + "/version");
        if (!f.exists()) return false;

        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line = br.readLine();
            return envVersion(c).equals(line);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Execute commands from system shell
     *
     * @param c      context
     * @param params list of commands
     * @return true if success
     */
    public static boolean exec(final Context c, final String shell, final List<String> params) {
        if (params == null || params.size() == 0) {
            Logger.log(c, c.getString(R.string.message_no_scripts) + "\n");
            return false;
        }

        if ("su".equals(shell)) {
            Boolean done = execAsRoot(c, params);
            if (done != null) return done;
        }

        // No separate look for root first: root managers show a message
        // for each su, and su that cannot start says the same.
        try {
            ProcessBuilder pb = new ProcessBuilder(shell);
            pb.directory(new File(PrefStore.getEnvDir(c)));
            // Map<String, String> env = pb.environment();
            // env.put("PATH", PrefStore.getPath(c) + ":" + env.get("PATH"));
            if (PrefStore.isDebugMode(c)) pb.redirectErrorStream(true);
            Process process = pb.start();

            try (DataOutputStream os = new DataOutputStream(process.getOutputStream())) {
                InputStream stdout = process.getInputStream(); // Gets closed by the logger
//                final InputStream stderr = process.getErrorStream();

//                params.add(0, "LD_LIBRARY_PATH=" + PrefStore.getLibsDir(c) + ":$LD_LIBRARY_PATH");
                params.add(0, "PATH=" + PrefStore.getBinDir(c) + ":$PATH");
                if (PrefStore.isTraceMode(c))
                    params.add(0, "set -x");
                params.add("exit $?");

                for (String cmd : params) {
                    os.writeBytes(cmd + "\n");
                }
                os.flush();

                (new Thread() {
                    @Override
                    public void run() {
                        Logger.log(c, stdout);
                    }
                }).start();
            }

            return process.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            if ("su".equals(shell))
                Logger.log(c, c.getString(R.string.message_requires_root) + "\n");
            return false;
        }
    }

    private static final java.util.concurrent.atomic.AtomicInteger jobs =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final String JOB_END = "__trixie_job_end__";

    /**
     * Run commands as root in the app's one root shell (RootShell), which
     * starts them and does not wait: they write to a pipe (a FIFO in the
     * app's files) that is read here, up to the line that gives their exit
     * status. So a start, a stop and an install show no message of the
     * root manager of their own.
     *
     * @return true if they succeeded, false if not or without root, and
     * null when no pipe can be made (the caller then starts su itself)
     */
    private static Boolean execAsRoot(final Context c, final List<String> params) {
        File pipe = new File(c.getFilesDir(), ".job-" + android.os.Process.myPid() + "-"
                + jobs.incrementAndGet());
        try {
            //noinspection ResultOfMethodCallIgnored
            pipe.delete();
            android.system.Os.mkfifo(pipe.getAbsolutePath(), 0600);
        } catch (Exception e) {
            return null;
        }
        StringBuilder script = new StringBuilder();
        script.append("(\nexec >'").append(pipe.getAbsolutePath()).append("' ")
                .append(PrefStore.isDebugMode(c) ? "2>&1" : "2>/dev/null").append(" </dev/null\n")
                .append("(\ncd '").append(PrefStore.getEnvDir(c)).append("' || exit 1\n");
        if (PrefStore.isTraceMode(c)) script.append("set -x\n");
        script.append("PATH=").append(PrefStore.getBinDir(c)).append(":$PATH\n");
        for (String cmd : params) script.append(cmd).append("\n");
        script.append("exit $?\n)\necho; echo \"").append(JOB_END).append(" $?\"\n) &");
        if (RootShell.runHere(script.toString(), 10000) == null) {
            //noinspection ResultOfMethodCallIgnored
            pipe.delete();
            Logger.log(c, c.getString(R.string.message_requires_root) + "\n");
            return false;
        }
        try {
            // waits for the commands to open their end
            InputStream stream = new java.io.FileInputStream(pipe);
            //noinspection ResultOfMethodCallIgnored
            pipe.delete();
            return Logger.logJob(c, stream, JOB_END) == 0;
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            pipe.delete();
            return false;
        }
    }

    /**
     * Delete the files and links in a directory (not what links point to)
     *
     * @param dir directory
     */
    private static void clearDir(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory() && !isSymlink(f)) clearDir(f);
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    // A link itself, not one in its path (/data/data is a link to
    // /data/user/0): java.nio's isSymbolicLink needs Android 8.
    private static boolean isSymlink(File f) {
        try {
            File inRealDir = new File(f.getParentFile().getCanonicalFile(), f.getName());
            return !inRealDir.getCanonicalFile().equals(inRealDir.getAbsoluteFile());
        } catch (IOException e) {
            return true;
        }
    }

    /**
     * Update operating environment
     *
     * @param c context
     * @return true if success
     */
    static boolean updateEnv(final Context c) {
        // stop services
        execServices(c, new String[]{"telnetd", "httpd"}, "stop");

        // extract env assets
        if (!extractDir(c, PrefStore.getEnvDir(c), "env", "")) return false;

        // extract bin assets, into an empty bin: it holds only what this
        // version ships and the links "busybox --install" makes below, so a
        // program or applet a version drops does not stay behind
        clearDir(new File(PrefStore.getBinDir(c)));
        if (!extractDir(c, PrefStore.getBinDir(c), "bin/all", "")) return false;
        String arch = PrefStore.getArch();
        switch (arch) {
            case "arm":
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/arm", "")) return false;
                break;
            case "arm_64":
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/arm", "")) return false;
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/arm_64", "")) return false;
                break;
            case "x86":
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/x86", "")) return false;
                break;
            case "x86_64":
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/x86", "")) return false;
                if (!extractDir(c, PrefStore.getBinDir(c), "bin/x86_64", "")) return false;
                break;
        }

        // extract web assets
        if (!extractDir(c, PrefStore.getWebDir(c), "web", "")) return false;

        // make trixie script
        if (!makeMainScript(c)) return false;

        // set executable app directory
        File appDir = new File(PrefStore.getEnvDir(c) + "/..");
        appDir.setExecutable(true, false);

        // make config directory
        File configDir = new File(PrefStore.getConfigDir(c));
        configDir.mkdirs();

        // make tmp directory
        File tmpDir = new File(PrefStore.getTmpDir(c));
        tmpDir.mkdirs();

        // set executable what was extracted, and the folders the scripts use;
        // not the whole env directory, which holds the container's files (and
        // their links to Android's own folders) when it is installed there
        File envDir = new File(PrefStore.getEnvDir(c));
        envDir.setReadable(true, false);
        envDir.setExecutable(true, false);
        try {
            for (String name : c.getAssets().list("env")) {
                setPermissions(new File(envDir, name), true);
            }
        } catch (IOException e) {
            return false;
        }
        setPermissions(new File(PrefStore.getBinDir(c)), true);
        setPermissions(new File(PrefStore.getWebDir(c)), true);
        setPermissions(configDir, true);
        setPermissions(tmpDir, true);

        // create .nomedia
        File noMedia = new File(PrefStore.getEnvDir(c) + "/.nomedia");
        try {
            noMedia.createNewFile();
        } catch (IOException ignored) {
        }

        List<String> params = new ArrayList<>();
        // install busybox applets
        params.add("busybox --install -s " + PrefStore.getBinDir(c));
        // replace shell interpreter in some scripts
        String[] scripts = {
                PrefStore.getBinDir(c) + "/websocket.sh",
                PrefStore.getWebDir(c) + "/cgi-bin/resize",
                PrefStore.getWebDir(c) + "/cgi-bin/sync",
                PrefStore.getWebDir(c) + "/cgi-bin/terminal"
        };
        for (String f : scripts) {
            params.add("sed -i 's|^#!/.*|#!" + PrefStore.getShell(c) + "|' " + f);
        }
        exec(c, "sh", params);

        // update cli.conf
        if (!PrefStore.getSettingsConfFile(c).exists()) PrefStore.dumpSettings(c);
        // update profile.conf
        if (!PrefStore.getPropertiesConfFile(c).exists()) PrefStore.dumpProperties(c);

        // update version
        if (!setVersion(c)) return false;

        // start services
        execServices(c, new String[]{"telnetd", "httpd"}, "start");

        return true;
    }

    /**
     * Make trixie script
     *
     * @param c context
     * @return true if success
     */
    private static boolean makeMainScript(Context c) {
        String scriptFile = PrefStore.getBinDir(c) + "/trixie";

        try (BufferedWriter bw = new BufferedWriter(new FileWriter(scriptFile))) {
            bw.write("#!" + PrefStore.getShell(c) + "\n");
            bw.write("PATH=" + PrefStore.getPath(c) + ":$PATH\n");
            // The container needs root. A shell that is not root (the one
            // telnetd gives, for one) runs under Android's filter for apps,
            // which ends a program that calls chroot with "Bad system call".
            // So run again as root, with the same arguments.
            bw.write("if [ \"$(id -u)\" != \"0\" ] && command -v su >/dev/null 2>&1; then\n");
            bw.write("    cmd=\"'$0'\"\n");
            bw.write("    for arg in \"$@\"; do\n");
            bw.write("        cmd=\"$cmd '$(printf '%s' \"$arg\" | sed \"s/'/'\\\\\\\\''/g\")'\"\n");
            bw.write("    done\n");
            bw.write("    exec su -c \"$cmd\"\n");
            bw.write("fi\n");
            bw.write("ENV_DIR=\"" + PrefStore.getEnvDir(c) + "\"\n");
            bw.write(". \"${ENV_DIR}/cli.sh\"\n");
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Remove operating environment
     *
     * @param c context
     * @return true if success
     */
    static boolean removeEnv(Context c) {
        // stop services
        execServices(c, new String[]{"telnetd", "httpd"}, "stop");

        // clean env directory
        File envDir = new File(PrefStore.getEnvDir(c));
        cleanDirectory(envDir);

        return true;
    }

    /**
     * Execute trixie script
     *
     * @param c    context
     * @param cmd  command
     * @param args arguments
     * @return true if success
     */
    public static boolean cli(Context c, String cmd, String args) {
        List<String> params = new ArrayList<>();
        cliParams(c, params, cmd, args, false);
        return exec(c, "su", params);
    }

    /**
     * Execute a trixie command and, when it succeeds, a second one, with one
     * su (one root message)
     */
    public static boolean cli(Context c, String cmd, String args, String thenCmd, String thenArgs) {
        List<String> params = new ArrayList<>();
        cliParams(c, params, cmd, args, true);
        cliParams(c, params, thenCmd, thenArgs, false);
        return exec(c, "su", params);
    }

    private static void cliParams(Context c, List<String> params, String cmd, String args, boolean stopOnError) {
        String opts = "";
        if (PrefStore.isDebugMode(c)) opts += "-d ";
        if (PrefStore.isTraceMode(c)) opts += "-t ";
        if (args == null) args = "";
        else args = " " + args;
        params.add("printf '>>> " + cmd + "\n'");
        // After ">>> start" or ">>> stop", blank lines push the last output
        // up.
        if ("start".equals(cmd) || "stop".equals(cmd)) {
            String busybox = PrefStore.getBinDir(c) + "/busybox";
            params.add(busybox + " yes ' ' | " + busybox + " sed 80q");
        }
        params.add(PrefStore.getBinDir(c) + "/trixie " + opts + cmd + args + "; rc=$?");
        params.add("printf '<<< " + cmd + "\n'");
        // The command's result, not printf's, is the shell's
        if (stopOnError) params.add("[ $rc -eq 0 ] || exit $rc");
        else params.add("(exit $rc)");
    }

    /**
     * Execute command via service
     *
     * @param c    context
     * @param cmd  command
     * @param args arguments
     */
    public static void execService(Context c, String cmd, String args) {
        execService(c, cmd, args, 0);
    }

    /**
     * Execute command via service
     *
     * @param c     context
     * @param cmd   command
     * @param args  arguments
     * @param delay autostart delay
     */
    public static void execService(Context c, String cmd, String args, int delay) {
        Intent service = new Intent(c, ExecService.class);
        service.putExtra("cmd", cmd);
        service.putExtra("args", args);
        service.putExtra("delay", delay);
        ExecService.enqueueWork(c, service);
    }

    /**
     * Execute commands via service
     *
     * @param c        context
     * @param commands commands
     * @param args     command and arguments
     */
    public static void execServices(Context c, String[] commands, String args) {
        execServices(c, commands, args, 0);
    }

    /**
     * Execute commands via service
     *
     * @param c        context
     * @param commands commands
     * @param args     command and arguments
     * @param delay    autostart delay
     */
    public static void execServices(Context c, String[] commands, String args, int delay) {
        for (String cmd : commands) {
            execService(c, cmd, args, delay);
        }
    }

    /**
     * Start/stop telnetd daemon
     *
     * @param c   context
     * @param cmd command: start, stop or restart
     * @return true if success
     */
    static boolean telnetd(Context c, String cmd) {
        List<String> params = new ArrayList<>();
        if (cmd == null) cmd = PrefStore.isTelnet(c) ? "start" : "stop";
        switch (cmd) {
            case "restart":
            case "stop":
                // Only when one runs, and without output: the line is run
                // at every start of the app, and what it prints is shown.
                params.add("pgrep -x telnetd >/dev/null 2>&1 && pkill -9 -x telnetd >/dev/null 2>&1");
                if (cmd.equals("stop")) break;
            case "start":
                if (!PrefStore.isTelnet(c)) break;
                makeIssueFile(PrefStore.getEnvDir(c) + "/issue");
                String args = "";
                args += " -l " + PrefStore.getShell(c);
                args += " -p " + PrefStore.getTelnetPort(c);
                args += " -f " + PrefStore.getEnvDir(c) + "/issue";
                if (PrefStore.isTelnetLocalhost(c)) args += " -b 127.0.0.1";
                params.add("pgrep telnetd >/dev/null && exit");
                params.add("export TERM=\"xterm\"");
                params.add("export PS1=\"\\$ \"");
                params.add("export HOME=\"" + PrefStore.getEnvDir(c) + "\"");
                params.add("export TMPDIR=\"" + PrefStore.getTmpDir(c) + "\"");
                params.add("cd \"$HOME\"");
                params.add("telnetd" + args);
        }
        return params.size() > 0 && exec(c, "sh", params);
    }

    /**
     * Start/stop httpd daemon
     *
     * @param c   context
     * @param cmd command: start, stop or restart
     * @return true if success
     */
    static boolean httpd(Context c, String cmd) {
        List<String> params = new ArrayList<>();
        if (cmd == null) cmd = PrefStore.isHttp(c) ? "start" : "stop";
        switch (cmd) {
            case "restart":
            case "stop":
                // Only when one runs, and without output: the line is run
                // at every start of the app, and what it prints is shown.
                params.add("pgrep -x httpd >/dev/null 2>&1 && pkill -9 -x httpd >/dev/null 2>&1");
                if (cmd.equals("stop")) break;
            case "start":
                if (!PrefStore.isHttp(c)) break;
                makeHttpdConf(c, PrefStore.getEnvDir(c) + "/httpd.conf");
                params.add("pgrep httpd >/dev/null && exit");
                params.add("export WS_SHELL=\"telnet 127.0.0.1 " + PrefStore.getTelnetPort(c) + "\"");
                params.add("export ENV_DIR=\"" + PrefStore.getEnvDir(c) + "\"");
                params.add("export HOME=\"" + PrefStore.getEnvDir(c) + "\"");
                params.add("cd " + PrefStore.getWebDir(c));
                params.add("httpd " + " -p " + PrefStore.getHttpPort(c) + " -c " + PrefStore.getEnvDir(c) + "/httpd.conf");
        }
        return params.size() > 0 && exec(c, "sh", params);
    }

    /**
     * Make httpd.conf file
     *
     * @param c context
     * @return true if success
     */
    private static boolean makeHttpdConf(Context c, String f) {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(f))) {
            for (String part : PrefStore.getHttpConf(c).split(" ")) {
                bw.write(part + "\n");
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Make issue file
     *
     * @return true if success
     */
    private static boolean makeIssueFile(String f) {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(f))) {
            bw.write("Trixie \\m \\l\n");
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
