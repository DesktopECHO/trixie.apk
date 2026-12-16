package com.desktopecho.trixie;

import android.content.Context;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import com.desktopecho.trixie.activity.MainActivity;

public class Logger {

    // under the class's lock: the main thread joins it while the commands'
    // threads add to it
    private static final List<String> protocol = new ArrayList<>();
    private static char lastChar = '\n';
    // the app's, for the console's colours
    private static volatile Context context;
    private static String lastLine = "";

    /**
     * Generate timestamp
     *
     * @return timestamp
     */
    private static String getTimeStamp() {
        return "[" + new SimpleDateFormat("HH:mm:ss", Locale.ENGLISH).format(new Date()) + "] ";
    }

    /**
     * Append the message to protocol and show
     *
     * @param c   context
     * @param msg message
     */
    private static synchronized void appendMessage(Context c, final String msg) {
        if (msg.length() == 0) return;
        if (context == null) context = c.getApplicationContext();
        String out = msg;
        boolean timestamp = PrefStore.isTimestamp(c);
        int maxLines = PrefStore.getMaxLines(c);
        int protocolSize = protocol.size();
        if (protocolSize > 0 && lastChar != '\n') {
            protocol.remove(protocolSize - 1);
            out = lastLine + out;
        }
        lastChar = out.charAt(out.length() - 1);
        String[] lines = out.split("\\n");
        for (int i = 0, l = lines.length; i < l; i++) {
            lastLine = lines[i];
            if (timestamp) protocol.add(getTimeStamp() + lastLine);
            else protocol.add(lastLine);
            if (protocolSize + i >= maxLines) {
                protocol.remove(0);
            }
        }
        // show protocol
        show();
    }

    /**
     * Clear protocol
     *
     * @param c context
     * @return true if success
     */
    public static boolean clear(Context c) {
        synchronized (Logger.class) {
            protocol.clear();
        }
        com.freerdp.freerdpcore.presentation.Tricerasplash.setConsole("");
        File logFile = new File(PrefStore.getLogFile(c));
        return logFile.delete();
    }

    /**
     * Size of protocol
     *
     * @return size
     */
    public static synchronized int size() {
        return protocol.size();
    }

    /**
     * Show log on main activity
     */
    public static void show() {
        String log = get();
        // the tricerasplash shows it too, while the container starts, with
        // the console's marks in colour
        Context c = context;
        com.freerdp.freerdpcore.presentation.Tricerasplash.setConsole(
                c == null ? log : MainActivity.marked(c, log));
        MainActivity.showLog(log);
    }

    /**
     * Get protocol
     *
     * @return protocol as text
     */
    private static synchronized String get() {
        return android.text.TextUtils.join("\n", protocol);
    }

    /**
     * Append message to protocol
     *
     * @param c   context
     * @param msg message
     */
    static void log(Context c, String msg) {
        appendMessage(c, msg);
    }

    /**
     * Closeable helper
     *
     * @param c closable object
     */
    private static void close(Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (IOException e) {
                // e.printStackTrace();
            }
        }
    }

    /**
     * Append what a command started by the root shell says to the protocol,
     * up to its end mark: a line of its own, the mark and the command's exit
     * status. What comes after (the container's services keep the pipe) is
     * appended too, by a thread of its own.
     *
     * @param c      context
     * @param stream the command's pipe
     * @param mark   the end mark
     * @return the exit status, or -1 when the pipe ended without the mark
     */
    static int logJob(final Context c, final InputStream stream, String mark) {
        final String start = "\n" + mark + " ";
        FileWriter writer = null;
        boolean handedOver = false;
        try {
            final BufferedReader reader = new BufferedReader(new InputStreamReader(stream));
            if (PrefStore.isLogger(c)) {
                writer = new FileWriter(PrefStore.getLogFile(c));
            }
            // a line break before the first line, for a mark that is the first
            StringBuilder pending = new StringBuilder("\n");
            boolean first = true;
            int n;
            char[] buffer = new char[1024];
            while ((n = reader.read(buffer)) != -1) {
                pending.append(buffer, 0, n);
                int at = pending.indexOf(start);
                int end = at < 0 ? -1 : pending.indexOf("\n", at + start.length());
                int keep;
                if (at >= 0) {
                    keep = pending.length() - at;
                } else {
                    // the end of what has come may be the mark's beginning
                    keep = 0;
                    for (int k = Math.min(pending.length(), start.length() - 1); k > 0; k--) {
                        if (start.startsWith(pending.substring(pending.length() - k))) {
                            keep = k;
                            break;
                        }
                    }
                }
                String msg = pending.substring(first ? 1 : 0, pending.length() - keep);
                if (first && pending.length() - keep >= 1) first = false;
                else if (first) msg = "";
                if (!msg.isEmpty()) {
                    appendMessage(c, msg);
                    if (writer != null) writer.write(msg);
                }
                if (first) {
                    // only the line break put in front is held back so far
                    if (end < 0) continue;
                } else {
                    pending.delete(0, pending.length() - keep);
                }
                if (end < 0) continue;
                int status;
                try {
                    status = Integer.parseInt(pending.substring(
                            pending.indexOf(start) + start.length(), pending.indexOf("\n",
                                    pending.indexOf(start) + start.length())).trim());
                } catch (NumberFormatException e) {
                    status = 1;
                }
                if (writer != null) writer.flush();
                final FileWriter rest = writer;
                Thread after = new Thread() {
                    @Override
                    public void run() {
                        try {
                            int m;
                            char[] more = new char[1024];
                            while ((m = reader.read(more)) != -1) {
                                String text = String.valueOf(more, 0, m);
                                appendMessage(c, text);
                                if (rest != null) rest.write(text);
                            }
                        } catch (IOException e) {
                            // the pipe is gone
                        } finally {
                            close(rest);
                            close(stream);
                        }
                    }
                };
                after.setDaemon(true);
                after.start();
                handedOver = true;
                return status;
            }
            return -1;
        } catch (IOException e) {
            return -1;
        } finally {
            if (!handedOver) {
                close(writer);
                close(stream);
            }
        }
    }

    /**
     * Append stream messages to protocol
     *
     * @param c      context
     * @param stream stream
     */
    static void log(Context c, InputStream stream) {
        FileWriter writer = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream))){
            if (PrefStore.isLogger(c)) {
                writer = new FileWriter(PrefStore.getLogFile(c));
            }
            int n;
            char[] buffer = new char[1024];
            while ((n = reader.read(buffer)) != -1) {
                String msg = String.valueOf(buffer, 0, n);
                appendMessage(c, msg);
                if (writer != null) writer.write(msg);
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            close(writer);
            close(stream);
        }
    }
}
