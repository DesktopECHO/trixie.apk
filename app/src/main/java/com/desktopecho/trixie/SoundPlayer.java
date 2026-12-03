package com.desktopecho.trixie;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;
import android.util.Log;

import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Plays the container's sound on the device.
 * <p>
 * PulseAudio in the container offers what it plays as a plain stream of
 * samples on a port of the device itself (module-simple-protocol-tcp); this
 * reads the stream and plays it with Android's own sound output. So sound
 * from the container, AirPlay for one, needs no Remote Desktop session.
 * <p>
 * It runs in the service that keeps Trixie running, so it plays while the app
 * is not on screen and while the screen is off. For as long as there is sound
 * it holds a wake lock and a Wi-Fi lock of its own, whatever the settings
 * say: without them the device sleeps in the middle of a song. While the
 * stream is silent it holds neither and plays nothing.
 */
class SoundPlayer {

    /** Where PulseAudio offers the stream, and in what form. */
    static final int PORT = 4711;
    private static final int RATE = 44100;
    private static final int CHANNELS = 2;
    private static final int BYTES_PER_SECOND = RATE * CHANNELS * 2;

    /**
     * How long after PulseAudio hands a sample over it is heard. The AirPlay
     * receiver is told to play that much early (shairport-sync.conf,
     * audio_backend_latency_offset_in_seconds); change both together.
     */
    static final long BEHIND_MS = 250;

    /** Silence for this long ends the playing. */
    private static final long SILENCE_MS = 3000;
    /** How long to wait before asking for the stream again. */
    private static final long RETRY_MS = 3000;

    private final Context context;
    private volatile boolean running = false;
    private Thread thread;
    private volatile Socket socket;

    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    SoundPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread("sound") {
            @Override
            public void run() {
                loop();
            }
        };
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        running = false;
        Socket open = socket;
        if (open != null) {
            try {
                open.close();
            } catch (Exception e) {
                // closed already
            }
        }
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private void loop() {
        while (running) {
            try {
                play();
            } catch (Exception e) {
                // No container, or it stopped: ask again in a while.
            } finally {
                locks(false);
            }
            if (!running) break;
            try {
                Thread.sleep(RETRY_MS);
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    /**
     * Reads the stream until it ends, and plays what is not silence.
     */
    private void play() throws Exception {
        AudioTrack track = null;
        Socket s = new Socket();
        socket = s;
        try {
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress("127.0.0.1", PORT), 2000);
            InputStream in = s.getInputStream();

            // A fiftieth of a second at a time. A sample waits for the rest
            // of its piece before it is played, so a longer piece is a
            // longer delay.
            byte[] buffer = new byte[BYTES_PER_SECOND / 50 / 4 * 4];
            long written = 0;
            long lastReport = 0;
            long lastCheck = 0;
            long drop = 0;
            AudioTimestamp stamp = new AudioTimestamp();
            long lastSound = 0;
            boolean playing = false;

            while (running) {
                int have = 0;
                while (have < buffer.length) {
                    int n = in.read(buffer, have, buffer.length - have);
                    if (n < 0) return;
                    have += n;
                }
                long now = System.currentTimeMillis();
                if (!silent(buffer, have)) lastSound = now;

                if (now - lastSound < SILENCE_MS) {
                    if (!playing) {
                        // What has queued up while nothing was played is
                        // old: start from what PulseAudio sends now.
                        int stale = in.available();
                        stale -= stale % 4;
                        if (stale > 0) in.skip(stale);
                        if (track == null) track = newTrack();
                        locks(true);
                        track.play();
                        playing = true;
                        written = 0;
                        drop = 0;
                        lastReport = now;
                        // The first look comes once the output has settled.
                        lastCheck = now - 1000;
                    }
                    if (drop > 0) {
                        // Too far behind: leave this piece out.
                        drop -= have;
                    } else {
                        track.write(buffer, 0, have);
                        written += have / 4;
                    }
                    // Keep the sound a fixed time behind the stream, the
                    // same on every device and at every start, so that one
                    // figure in the AirPlay receiver's settings allows for
                    // it. How far behind it is: the samples handed over
                    // that have not come out yet, and what waits in the
                    // stream. Without this the figure depends on how full
                    // the buffers happened to be when the sound began (220
                    // and 258 ms at two starts on one phone).
                    if (now - lastCheck >= 2000 && drop <= 0 && track.getTimestamp(stamp)) {
                        lastCheck = now;
                        long out = stamp.framePosition
                                + (System.nanoTime() - stamp.nanoTime) * RATE / 1000000000L;
                        long behind = (written - out) * 1000 / RATE
                                + in.available() * 1000L / BYTES_PER_SECOND;
                        long off = behind - BEHIND_MS;
                        if (off > 15) {
                            drop = off * BYTES_PER_SECOND / 1000 / 4 * 4;
                        } else if (off < -15) {
                            byte[] quiet = new byte[(int) (-off * BYTES_PER_SECOND / 1000 / 4 * 4)];
                            track.write(quiet, 0, quiet.length);
                            written += quiet.length / 4;
                        }
                        if (now - lastReport >= 10000 || Math.abs(off) > 15) {
                            lastReport = now;
                            Log.i("TrixieSound", "behind " + behind + " ms, wanted " + BEHIND_MS
                                    + (Math.abs(off) > 15 ? ", corrected by " + (-off) + " ms" : ""));
                        }
                    }
                } else if (playing) {
                    track.pause();
                    track.flush();
                    locks(false);
                    playing = false;
                }
            }
        } finally {
            socket = null;
            try {
                s.close();
            } catch (Exception e) {
                // closed already
            }
            if (track != null) {
                try {
                    track.release();
                } catch (Exception e) {
                    // released already
                }
            }
        }
    }

    private static boolean silent(byte[] buffer, int length) {
        for (int i = 0; i < length; i++) {
            if (buffer[i] != 0) return false;
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    private static AudioTrack newTrack() {
        int smallest = AudioTrack.getMinBufferSize(RATE,
                AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        // Room for a fifth of a second, or what the device asks for.
        int size = Math.max(smallest, BYTES_PER_SECOND / 5);
        // This constructor is in every Android the app runs on.
        return new AudioTrack(AudioManager.STREAM_MUSIC, RATE,
                AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                size, AudioTrack.MODE_STREAM);
    }

    /**
     * Keep the processor and Wi-Fi awake while there is sound.
     */
    private void locks(boolean hold) {
        try {
            if (wakeLock == null) {
                PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
                if (powerManager != null) {
                    wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,
                            context.getPackageName() + ":sound");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null) {
                if (hold && !wakeLock.isHeld()) wakeLock.acquire();
                if (!hold && wakeLock.isHeld()) wakeLock.release();
            }
        } catch (RuntimeException e) {
            // no wake lock on this device
        }
        try {
            if (wifiLock == null) {
                WifiManager wifiManager = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
                if (wifiManager != null) {
                    int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                            ? WifiManager.WIFI_MODE_FULL_HIGH_PERF : WifiManager.WIFI_MODE_FULL;
                    wifiLock = wifiManager.createWifiLock(mode, context.getPackageName() + ":sound");
                    wifiLock.setReferenceCounted(false);
                }
            }
            if (wifiLock != null) {
                if (hold && !wifiLock.isHeld()) wifiLock.acquire();
                if (!hold && wifiLock.isHeld()) wifiLock.release();
            }
        } catch (RuntimeException e) {
            // no Wi-Fi on this device
        }
    }
}
