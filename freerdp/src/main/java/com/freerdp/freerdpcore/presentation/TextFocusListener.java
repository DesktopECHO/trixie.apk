/*
   Trixie: where text is being typed in the desktop

   trixie-text-focus, in the desktop session, follows the keyboard focus
   through the desktop's accessibility bus and sends lines to 127.0.0.1:4712:
   "field X Y W H", the place of the text field that has the focus, where a
   tap opens the keyboard; "show X Y W H", the text cursor's place (the
   numbers can be missing), to open the keyboard and keep the cursor in
   view; and "hide" when the focus goes to something that takes no text. All
   are in desktop pixels. A terminal gets "field X Y W H fixed" and a bare
   "show": the keyboard opens for it, but the desktop does not move. This
   listens on that port while the session is on the screen and hands the
   lines to the session on the main thread.

   The other way it sends "keyboard H": how much of the desktop, from its
   top, Android's keyboard leaves in view (desktop pixels), or 0 when no
   keyboard is open, so the desktop can fit its menu and the window in front
   above the keyboard; on Android 11 and newer, 0 is sent as the keyboard
   starts to slide away. The last one is sent again whenever the script
   connects.
*/

package com.freerdp.freerdpcore.presentation;

import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class TextFocusListener
{
	interface Callback {
		// caret: the text cursor's place on the desktop, or null when it is not known
		void onTextFocus(Rect caret);
		void onTextFocusLost();
		// the text field that has the focus, on the desktop: a tap in it opens the keyboard;
		// with pan false, as for a terminal, the desktop does not move to it
		void onTextField(Rect field, boolean pan);
		// the desktop keeps the window in front above the keyboard, or no longer does
		void onWindowFitted(boolean fitted);
	}

	private static final String TAG = "TextFocusListener";
	static final int PORT = 4712;

	private final Handler ui = new Handler(Looper.getMainLooper());
	private final Callback callback;
	private volatile Thread thread;
	private volatile ServerSocket server;
	private volatile Socket client;
	// writes to the script off the main thread, in order
	private final ExecutorService writer = Executors.newSingleThreadExecutor();
	// the last line for the script, sent again on each connection
	private volatile String toScript;

	TextFocusListener(Callback callback)
	{
		this.callback = callback;
	}

	void start()
	{
		if (thread != null)
			return;
		Thread t = new Thread(this::run, TAG);
		t.setDaemon(true);
		thread = t;
		t.start();
	}

	void stop()
	{
		thread = null;
		close(client);
		close(server);
	}

	// Sends one line to the script, now if it is connected and again whenever it connects.
	void send(String line)
	{
		toScript = line;
		Socket c = client;
		if (c != null)
			writer.execute(() -> write(c, line));
	}

	private static void write(Socket c, String line)
	{
		try
		{
			OutputStream out = c.getOutputStream();
			out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
			out.flush();
		}
		catch (IOException e)
		{
			// the script went away: it gets the line when it connects again
		}
	}

	private void run()
	{
		Thread self = Thread.currentThread();
		try (ServerSocket s = new ServerSocket())
		{
			s.setReuseAddress(true);
			s.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 1);
			server = s;
			while (thread == self)
			{
				try (Socket c = s.accept();
				     BufferedReader in =
				         new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8")))
				{
					client = c;
					String line0 = toScript;
					if (line0 != null)
						writer.execute(() -> write(c, line0));
					String line;
					while (thread == self && (line = in.readLine()) != null)
						handle(line.trim());
				}
				catch (IOException e)
				{
					// the session script went away, or stop() closed the socket
				}
				client = null;
			}
		}
		catch (IOException e)
		{
			if (thread == self)
				Log.w(TAG, "cannot listen on 127.0.0.1:" + PORT + ": " + e.getMessage());
		}
	}

	private void handle(String line)
	{
		if (line.equals("hide"))
		{
			ui.post(callback::onTextFocusLost);
			return;
		}
		if (line.equals("fitted") || line.equals("unfitted"))
		{
			final boolean fitted = line.equals("fitted");
			ui.post(() -> callback.onWindowFitted(fitted));
			return;
		}
		final Rect at = rect(line.split("\\s+"));
		if (line.startsWith("field"))
		{
			final boolean pan = !line.endsWith(" fixed");
			if (at != null)
				ui.post(() -> callback.onTextField(at, pan));
			return;
		}
		if (line.startsWith("show"))
			ui.post(() -> callback.onTextFocus(at));
	}

	// "WORD X Y W H [fixed]" -> the rectangle, or null
	private static Rect rect(String[] f)
	{
		if (f.length != 5 && !(f.length == 6 && f[5].equals("fixed")))
			return null;
		try
		{
			int x = Integer.parseInt(f[1]), y = Integer.parseInt(f[2]);
			int w = Integer.parseInt(f[3]), h = Integer.parseInt(f[4]);
			return new Rect(x, y, x + Math.max(w, 1), y + Math.max(h, 1));
		}
		catch (NumberFormatException e)
		{
			return null;
		}
	}

	private static void close(java.io.Closeable c)
	{
		if (c == null)
			return;
		try
		{
			c.close();
		}
		catch (IOException ignored)
		{
		}
	}
}
