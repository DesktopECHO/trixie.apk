package com.genymobile.scrcpy.video;

import com.genymobile.scrcpy.AsyncProcessor;
import com.genymobile.scrcpy.Options;
import com.genymobile.scrcpy.control.PositionMapper;
import com.genymobile.scrcpy.display.DisplayInfo;
import com.genymobile.scrcpy.model.NewDisplay;
import com.genymobile.scrcpy.model.Size;
import com.genymobile.scrcpy.util.Ln;
import com.genymobile.scrcpy.wrappers.ServiceManager;

import android.graphics.PixelFormat;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SharedMemory;
import android.os.SystemClock;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Trixie.apk: a new display whose frames go to the client as they are, through shared memory, for a client on the device itself. There
 * is no encoder: the display draws into an ImageReader, each frame is copied into a slot of a shared memory region, and the client is
 * told which, on a local socket, in the protocol of Ika's frame socket (the client's ika/cf_source.c). A resize makes a new ImageReader,
 * with no codec to restart.
 */
public final class RawDisplayStreamer implements AsyncProcessor {

    public interface ReadyListener {
        /**
         * The display has this size, as the client asked.
         */
        void onDisplayReady(int displayId, Size size);
    }

    // Little-endian magics spelling "IKA" + a letter (see ika/cf_source.c)
    private static final int MAGIC_SHM_INIT = 0x53414b49; // IKAS: the slots, with their file descriptor
    private static final int MAGIC_SHM_FRAME = 0x4e414b49; // IKAN: a slot holds a new frame
    private static final int MAGIC_SHM_RELEASE = 0x52414b49; // IKAR, from the client: a slot is free
    private static final int MAGIC_PAUSE = 0x50414b49; // IKAP, from the client: its window is hidden
    private static final int VERSION = 1;
    private static final int VERSION_SHM_RELEASE = 2; // the client releases the slots
    private static final int CLIENT_MSG_SIZE = 16;
    // DRM_FORMAT_XBGR8888: the bytes R, G, B, X of an ImageReader's RGBA_8888
    private static final int FOURCC_XBGR8888 = 'X' | ('B' << 8) | ('2' << 16) | ('4' << 24);

    // One shown by the client, one waiting in its frame buffer, one to write the next frame into
    private static final int SLOT_COUNT = 3;
    private static final int PAGE_SIZE = 4096;
    private static final int MIN_SIZE = 16;

    private final VirtualDisplayListener vdListener;
    private final ReadyListener readyListener;
    private final String socketName;
    private final NewDisplay newDisplay;
    private final int displayImePolicy;
    private final boolean vdDestroyContent;
    private final boolean vdSystemDecorations;
    private final long minFrameIntervalMs;

    private HandlerThread thread;
    private Handler handler;
    private Thread acceptThread;
    private TerminationListener terminationListener;
    private volatile boolean stopped;

    // All the fields below are used on the handler thread only

    private LocalServerSocket serverSocket;
    private LocalSocket client;
    private OutputStream clientOut;
    private boolean paused;

    private VirtualDisplay virtualDisplay;
    private int displayId;
    private int dpi;
    private Size size;
    private ImageReader reader;

    // The latest frame of the display, kept so that a client that connects or resumes is sent it at once
    private Image latest;
    private boolean latestSent;
    private long lastSendMs;
    private boolean sendScheduled;

    private SharedMemory shm;
    private ByteBuffer shmBuffer;
    private int slotSize;
    private int generation;
    private boolean shmAnnounced;
    private final boolean[] slotBusy = new boolean[SLOT_COUNT];

    private final ByteBuffer header = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);

    public RawDisplayStreamer(VirtualDisplayListener vdListener, ReadyListener readyListener, Options options) {
        this.vdListener = vdListener;
        this.readyListener = readyListener;
        this.socketName = options.getRawFrames();
        this.newDisplay = options.getNewDisplay();
        this.displayImePolicy = options.getDisplayImePolicy();
        this.vdDestroyContent = options.getVDDestroyContent();
        this.vdSystemDecorations = options.getVDSystemDecorations();
        float maxFps = options.getMaxFps();
        this.minFrameIntervalMs = maxFps > 0 ? (long) (1000 / maxFps) : 0;
    }

    @Override
    public void start(TerminationListener listener) {
        terminationListener = listener;
        thread = new HandlerThread("raw-display");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(() -> {
            try {
                init();
            } catch (Exception e) {
                Ln.e("Could not create the display", e);
                terminate(true);
            }
        });
    }

    @Override
    public void stop() {
        stopped = true;
        if (handler != null) {
            handler.post(this::release);
        }
    }

    @Override
    public void join() throws InterruptedException {
        if (thread != null) {
            thread.join();
        }
        // Not the accept thread: closing a LocalServerSocket does not end its accept(), and the thread is a daemon
    }

    private void terminate(boolean fatalError) {
        if (terminationListener != null) {
            TerminationListener listener = terminationListener;
            terminationListener = null;
            listener.onTerminated(fatalError);
        }
    }

    /**
     * Resize the display, as the client's window was. The client waits between its requests, so there is no delay here.
     */
    public void requestResize(int width, int height) {
        handler.post(() -> {
            try {
                resize(new Size(Math.max(width, MIN_SIZE), Math.max(height, MIN_SIZE)));
            } catch (Exception e) {
                Ln.e("Could not resize the display", e);
            }
        });
    }

    private void init() throws Exception {
        size = newDisplay.getSize();
        if (size == null) {
            size = new Size(1280, 960);
        }
        dpi = newDisplay.getDpi();
        if (dpi == 0) {
            dpi = 160;
        }

        serverSocket = new LocalServerSocket(socketName);

        reader = newReader(size);
        // The display keeps its orientation, as a window does: an app that asks for the other one is shown within it
        int flags = NewDisplayCapture.getVirtualDisplayFlags(vdDestroyContent, vdSystemDecorations, false);
        virtualDisplay = ServiceManager.getDisplayManager()
                .createNewVirtualDisplay("scrcpy", size.getWidth(), size.getHeight(), dpi, reader.getSurface(), flags);
        displayId = virtualDisplay.getDisplay().getDisplayId();
        Ln.i("New display: " + size.getWidth() + "x" + size.getHeight() + "/" + dpi + " (id=" + displayId + "), uncompressed");

        if (displayImePolicy != -1) {
            ServiceManager.getWindowManager().setDisplayImePolicy(displayId, displayImePolicy);
        }
        vdListener.onNewVirtualDisplay(displayId, new PositionMapper(size, null));

        acceptThread = new Thread(this::acceptClients, "raw-display-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private ImageReader newReader(Size readerSize) {
        // 3 images: the latest one, kept, and the 2 that acquireLatestImage() needs
        ImageReader imageReader = ImageReader.newInstance(readerSize.getWidth(), readerSize.getHeight(), PixelFormat.RGBA_8888, 3);
        imageReader.setOnImageAvailableListener(this::onImageAvailable, handler);
        return imageReader;
    }

    private void resize(Size newSize) {
        if (virtualDisplay == null) {
            return;
        }
        if (!newSize.equals(size)) {
            ImageReader oldReader = reader;
            oldReader.setOnImageAvailableListener(null, null);
            closeLatest();
            DisplayInfo displayInfo = ServiceManager.getDisplayManager().getDisplayInfo(displayId);
            if (displayInfo != null) {
                dpi = displayInfo.getDpi();
            }
            size = newSize;
            reader = newReader(size);
            virtualDisplay.resize(size.getWidth(), size.getHeight(), dpi);
            if (!paused) {
                virtualDisplay.setSurface(reader.getSurface());
            }
            oldReader.close();
            // The client's positions are relative to the display's size
            vdListener.onNewVirtualDisplay(displayId, new PositionMapper(size, null));
            if (Ln.isEnabled(Ln.Level.DEBUG)) {
                Ln.d("Display resized: " + size.getWidth() + "x" + size.getHeight());
            }
        }
        readyListener.onDisplayReady(displayId, size);
    }

    private void onImageAvailable(ImageReader imageReader) {
        if (imageReader != reader) {
            return; // a reader replaced since
        }
        Image image;
        try {
            image = imageReader.acquireLatestImage();
        } catch (RuntimeException e) {
            Ln.w("Could not acquire the display's frame: " + e.getMessage());
            return;
        }
        if (image == null) {
            return;
        }
        // acquireLatestImage() needs room for 2 images: the previous one is closed after it, not before, so that a frame is always held
        Image previous = latest;
        latest = image;
        latestSent = false;
        if (previous != null) {
            previous.close();
        }
        sendLatest();
    }

    private void closeLatest() {
        if (latest != null) {
            latest.close();
            latest = null;
        }
        latestSent = false;
    }

    private void sendLatest() {
        if (latest == null || latestSent || client == null || paused) {
            return;
        }
        if (minFrameIntervalMs > 0) {
            long wait = lastSendMs + minFrameIntervalMs - SystemClock.uptimeMillis();
            if (wait > 0) {
                if (!sendScheduled) {
                    sendScheduled = true;
                    handler.postDelayed(() -> {
                        sendScheduled = false;
                        sendLatest();
                    }, wait);
                }
                return;
            }
        }

        try {
            Image.Plane plane = latest.getPlanes()[0];
            ByteBuffer pixels = plane.getBuffer();
            int stride = plane.getRowStride();
            int width = latest.getWidth();
            int height = latest.getHeight();
            int payload = stride * height;

            if (!prepareSlots(payload)) {
                return;
            }
            int slot = -1;
            for (int i = 0; i < SLOT_COUNT; ++i) {
                if (!slotBusy[i]) {
                    slot = i;
                    break;
                }
            }
            if (slot == -1) {
                // The client holds them all: sent when it releases one
                return;
            }

            // The last row of the image's buffer may end with its last pixel
            pixels.rewind();
            shmBuffer.position(slot * slotSize);
            shmBuffer.put(pixels);

            header.clear();
            header.putInt(MAGIC_SHM_FRAME).putInt(VERSION);
            header.putInt(0); // the display number, which the client leaves at 0
            header.putInt(width).putInt(height).putInt(FOURCC_XBGR8888).putInt(stride).putInt(payload).putInt(slot);
            clientOut.write(header.array(), 0, header.position());

            slotBusy[slot] = true;
            latestSent = true;
            lastSendMs = SystemClock.uptimeMillis();
        } catch (IOException e) {
            disconnectClient();
        } catch (RuntimeException e) {
            Ln.w("Could not send the display's frame: " + e.getMessage());
        }
    }

    // Make sure that the slots hold frames of this many bytes, and that the client has them
    private boolean prepareSlots(int payload) throws IOException {
        if (shm == null || payload > slotSize || payload < slotSize / 2) {
            releaseSlots();
            int newSlotSize = (payload + PAGE_SIZE - 1) / PAGE_SIZE * PAGE_SIZE;
            try {
                shm = SharedMemory.create("scrcpy-frames", newSlotSize * SLOT_COUNT);
                shmBuffer = shm.mapReadWrite();
            } catch (Exception e) {
                Ln.e("Could not allocate the frames' shared memory", e);
                releaseSlots();
                return false;
            }
            slotSize = newSlotSize;
            // Never 0: the client takes a generation of 0 as slots to copy from, without releasing them
            generation = generation == Integer.MAX_VALUE ? 1 : generation + 1;
            shmAnnounced = false;
        }
        if (!shmAnnounced) {
            FileDescriptor fd;
            try {
                fd = (FileDescriptor) SharedMemory.class.getMethod("getFileDescriptor").invoke(shm);
            } catch (ReflectiveOperationException e) {
                Ln.e("Could not get the shared memory's file descriptor", e);
                return false;
            }
            for (int i = 0; i < SLOT_COUNT; ++i) {
                slotBusy[i] = false;
            }
            // The client reads the file descriptor with the message's first 8 bytes
            header.clear();
            header.putInt(MAGIC_SHM_INIT).putInt(VERSION_SHM_RELEASE);
            client.setFileDescriptorsForSend(new FileDescriptor[] {fd});
            clientOut.write(header.array(), 0, 8);
            client.setFileDescriptorsForSend(null);
            header.clear();
            header.putInt(SLOT_COUNT).putInt(slotSize).putInt(generation);
            clientOut.write(header.array(), 0, header.position());
            shmAnnounced = true;
        }
        return true;
    }

    private void releaseSlots() {
        if (shmBuffer != null) {
            SharedMemory.unmap(shmBuffer);
            shmBuffer = null;
        }
        if (shm != null) {
            shm.close();
            shm = null;
        }
        slotSize = 0;
    }

    private void acceptClients() {
        try {
            while (!stopped) {
                LocalSocket socket = serverSocket.accept();
                handler.post(() -> connectClient(socket));
                readClient(socket);
                handler.post(() -> {
                    if (client == socket) {
                        disconnectClient();
                    }
                });
            }
        } catch (IOException e) {
            if (!stopped) {
                Ln.e("Frame socket error", e);
            }
        }
    }

    // On the accept thread: one client at a time
    private void readClient(LocalSocket socket) {
        byte[] bytes = new byte[CLIENT_MSG_SIZE];
        ByteBuffer msg = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        try {
            InputStream in = socket.getInputStream();
            while (true) {
                int read = 0;
                while (read < CLIENT_MSG_SIZE) {
                    int r = in.read(bytes, read, CLIENT_MSG_SIZE - read);
                    if (r <= 0) {
                        return;
                    }
                    read += r;
                }
                int magic = msg.getInt(0);
                int arg0 = msg.getInt(8);
                int arg1 = msg.getInt(12);
                if (magic == MAGIC_SHM_RELEASE) {
                    handler.post(() -> onSlotReleased(socket, arg0, arg1));
                } else if (magic == MAGIC_PAUSE) {
                    handler.post(() -> setPaused(socket, arg0 != 0));
                }
            }
        } catch (IOException e) {
            // disconnected
        }
    }

    private void connectClient(LocalSocket socket) {
        disconnectClient();
        try {
            clientOut = socket.getOutputStream();
        } catch (IOException e) {
            return;
        }
        client = socket;
        shmAnnounced = false;
        setPaused(socket, false);
        latestSent = false;
        sendLatest();
    }

    private void disconnectClient() {
        if (client != null) {
            try {
                client.close();
            } catch (IOException e) {
                // ignore
            }
            client = null;
            clientOut = null;
        }
    }

    private void onSlotReleased(LocalSocket socket, int slotGeneration, int slot) {
        if (socket != client || slotGeneration != generation || slot < 0 || slot >= SLOT_COUNT) {
            return;
        }
        slotBusy[slot] = false;
        sendLatest();
    }

    // The client's window is hidden: the display is off meanwhile (it has no surface), so its app draws nothing
    private void setPaused(LocalSocket socket, boolean pause) {
        if (socket != client || pause == paused || virtualDisplay == null) {
            return;
        }
        paused = pause;
        if (pause) {
            virtualDisplay.setSurface(null);
        } else {
            // The display draws again, into the same buffers
            virtualDisplay.setSurface(reader.getSurface());
            latestSent = false;
            sendLatest();
        }
    }

    private void release() {
        disconnectClient();
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                // ignore
            }
        }
        if (acceptThread != null) {
            acceptThread.interrupt();
        }
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        closeLatest();
        if (reader != null) {
            reader.close();
            reader = null;
        }
        releaseSlots();
        thread.quitSafely();
    }
}
