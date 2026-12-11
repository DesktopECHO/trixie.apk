/*
   Trixie: the desktop's picture straight from the container

   trixie-fb, in the desktop session, hands the picture over through shared
   memory, and libtrixie-fb.so (contrib/fb) draws it on a surface under the
   session view: nothing is encoded by xrdp or decoded here. This shows that
   surface while trixie-fb is connected, and tells the session when frames
   reach it, so it has xrdp stop sending the picture, and when they no
   longer do, so xrdp sends it again. Without trixie-fb, as with an older
   container, nothing changes: the surface stays away and xrdp's picture is
   shown.

   The library is told how the screen is turned from the device's panel: it
   turns the picture itself, so that Android's compositor need not
   (contrib/fb/trixie-fb.c says why).

   The library listens only between start() and stop(), which the session
   calls as it comes to the screen and leaves it.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceHolder;
import android.view.View;

import androidx.annotation.NonNull;

final class DirectDisplay implements SurfaceHolder.Callback, DisplayManager.DisplayListener
{
	interface Listener {
		// frames from the container reach the screen, or no longer do
		void onDirectShown(boolean shown);
	}

	private static final String TAG = "DirectDisplay";
	private static final boolean AVAILABLE = load();

	// what the library reports
	private static final int STATE_GONE = 0;
	private static final int STATE_CONNECTED = 1;
	private static final int STATE_SHOWN = 2;

	private final Handler ui = new Handler(Looper.getMainLooper());
	private final DirectView view;
	private final Listener listener;
	private final DisplayManager displays;
	// run when the first frame of a picture of a new size is on the screen
	private Runnable onSized;
	// trixie-fb is connected
	private boolean connected;
	// it announced a picture of a new size, whose first frame has not come
	private boolean sizePending;
	private boolean started;
	private boolean shown;
	// start() to stop(): what the library reported before a stop is dropped
	private int run;

	private static boolean load()
	{
		try
		{
			System.loadLibrary("trixie-fb");
			return true;
		}
		catch (UnsatisfiedLinkError e)
		{
			Log.w(TAG, "libtrixie-fb is missing: " + e.getMessage());
			return false;
		}
	}

	DirectDisplay(DirectView view, Listener listener)
	{
		this.view = view;
		this.listener = listener;
		displays = (DisplayManager)view.getContext().getSystemService(Context.DISPLAY_SERVICE);
		view.getHolder().addCallback(this);
	}

	boolean isShown()
	{
		return shown;
	}

	// trixie-fb is there: the picture is its, or will be once its surface is back
	boolean isConnected()
	{
		return connected;
	}

	// when the container's last frame was drawn (SystemClock.uptimeMillis()), 0 without one
	long lastFrameAt()
	{
		return started ? nativeLastFrame() : 0;
	}

	void setOnSized(Runnable onSized)
	{
		this.onSized = onSized;
	}

	void start()
	{
		if (!AVAILABLE || started)
			return;
		started = nativeStart();
		if (started)
		{
			displays.registerDisplayListener(this, ui);
			tellRotation();
		}
	}

	// The screen turned: half a turn changes no size, so no surface says so.
	private void tellRotation()
	{
		Display display = view.getDisplay();
		if (started && display != null)
			nativeSetRotation(display.getRotation());
	}

	@Override public void onDisplayChanged(int displayId)
	{
		tellRotation();
	}

	@Override public void onDisplayAdded(int displayId)
	{
	}

	@Override public void onDisplayRemoved(int displayId)
	{
	}

	void stop()
	{
		if (!started)
			return;
		displays.unregisterDisplayListener(this);
		nativeStop();
		started = false;
		run++;
		connected = sizePending = false;
		view.setVisibility(View.GONE);
		setShown(false);
	}

	private void setShown(boolean now)
	{
		if (shown == now)
			return;
		shown = now;
		listener.onDirectShown(now);
	}

	// called by the library, on its own thread. With STATE_CONNECTED, the size of the
	// surface's buffers: the picture's, or higher (DirectView.setCanvas)
	@SuppressWarnings("unused") private void onState(final int state, final int width, final int height)
	{
		final int from = run;
		ui.post(() -> {
			if (!started || from != run)
				return;
			switch (state)
			{
				case STATE_CONNECTED:
					Log.i(TAG, "trixie-fb sends a picture, on a surface of " + width + "x" + height);
					view.setCanvas(width, height);
					view.setVisibility(View.VISIBLE);
					connected = sizePending = true;
					break;
				case STATE_SHOWN:
					setShown(true);
					// not the frame that follows a new surface, which a turn of the
					// device brings before the desktop has its new size
					if (sizePending && onSized != null)
						onSized.run();
					sizePending = false;
					break;
				case STATE_GONE:
				default:
					connected = sizePending = false;
					view.setVisibility(View.GONE);
					setShown(false);
					break;
			}
		});
	}

	@Override public void surfaceCreated(@NonNull SurfaceHolder holder)
	{
		tellRotation();
		if (started && nativeSetSurface(holder.getSurface()))
			setShown(true);
	}

	@Override
	public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height)
	{
		tellRotation();
	}

	@Override public void surfaceDestroyed(@NonNull SurfaceHolder holder)
	{
		if (AVAILABLE)
			nativeSetSurface(null);
		setShown(false);
	}

	private native boolean nativeStart();

	private native void nativeStop();

	private native boolean nativeSetSurface(Object surface);

	private native boolean nativeSetRotation(int turns);

	private native long nativeLastFrame();
}
