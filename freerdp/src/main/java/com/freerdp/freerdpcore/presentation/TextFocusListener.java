/*
   Trixie: where text is being typed in the desktop

   trixie-text-focus, in the desktop session, follows the keyboard focus
   through the desktop's accessibility bus and sends lines to 127.0.0.1:4712:
   "field X Y W H", the place of the text field that has the focus, where a
   tap opens the keyboard; "show X Y W H", the text cursor's place (the
   numbers can be missing), to open the keyboard and keep the cursor in
   view; "hide" when the focus goes to something that takes no text; and
   "close" when a window of another program, which takes no text, comes to
   the front, which closes even a keyboard the user opened; and "open" when a
   window comes back to the front that had the keyboard open as it went to
   the back. All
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

   "panelshown" says that the desktop's panel is on the screen: sent once
   for each connection, as soon as it is.

   "turned" says that the desktop has placed its windows after a turn of the
   device (trixie-turn-windows): the session shows the desktop again.

   This also sends "size W H", the desktop's size the client asked xrdp
   for, at each connection: the script opens the session's first menu once
   the desktop has that size.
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
		// a window of another program came to the front and takes no text
		void onFrontWindowNoText();
		// a window came back to the front that had the keyboard open as it went to the back
		void onFrontWindowHadKeyboard();
		// the text field that has the focus, on the desktop: a tap in it opens the keyboard;
		// with pan false, as for a terminal, the desktop does not move to it
		void onTextField(Rect field, boolean pan);
		// the desktop keeps the window in front above the keyboard, or no longer does
		void onWindowFitted(boolean fitted);
		// the desktop's menu (Whisker) opened, under the panel's row, and the first of
		// its category buttons is there on the desktop, with an icon of that many
		// pixels in its middle; or, with null, it closed
		void onMenu(Rect button, int icon);
		// the desktop's panel is that many of its pixels high, and its menu button
		// that many wide (0: as wide as the panel is high), that far from the
		// screen's left
		void onPanel(int height, int width, int left);
		// the desktop's panel is on the screen
		void onPanelShown();
		// an Android app's window came to the front of the desktop, or one of the
		// desktop's own did
		void onFrontAndroid(boolean android);
		// the window in front is in full screen, over the panel, or no longer is
		void onFullscreen(boolean fullscreen);
		// the session's first menu (Whisker) is still to open
		void onMenuComing();
		// it is open and has stayed so, or will not open
		void onMenuReady();
		// the open menu's buttons that take a finger held on them (its foot's)
		// the desktop's windows are in their places after a turn of the device
		void onTurned();
		// answer N to askTitleBar: that place is, or is not, a window's title bar,
		// or (holds) it is a button that wants a held finger;
		void onTitleBar(int id, boolean titleBar, boolean holds);
		// answer N to askPinch: the window there takes touches, or not; N is
		// -1 when the script went before it answered
		// held: a finger held still there is the mouse after all (Chromium)
		void onPinch(int id, boolean touch, boolean held);
		// answer to askBack: what Android's Back is to do on the desktop, "done",
		// "esc", "xback" or "home" (trixie-text-focus, WindowFit.back)
		void onBack(String action);
		// what the text with the focus takes: "text", "password" or "keys"
		void onInputKind(String kind);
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
	// where the toolbar's button is, sent on each connection too
	private volatile String buttonLine;
	// the desktop's size the client asked for, sent on each connection too
	private volatile String sizeLine;
	// a line for the script's next connection only (sendWhenConnected)
	private volatile String nextLine;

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

	// Tells the script where the toolbar's button is, as send() does the keyboard's room.
	void sendButton(String line)
	{
		buttonLine = line;
		Socket c = client;
		if (c != null)
			writer.execute(() -> write(c, line));
	}

	// Tells the script the desktop's size the client asked for, as sendButton() does.
	void sendSize(int width, int height)
	{
		String line = "size " + width + " " + height;
		sizeLine = line;
		Socket c = client;
		if (c != null)
			writer.execute(() -> write(c, line));
	}

	// Sends the script one line once: now if it is connected, or else as it next
	// connects (the desktop comes back to the front, and its script with it).
	void sendWhenConnected(String line)
	{
		Socket c = thread != null ? client : null;
		if (c != null)
			writer.execute(() -> write(c, line));
		else
			nextLine = line;
	}

	// Sends the script a line that is about this moment only: not kept for later.
	void sendOnce(String line)
	{
		Socket c = client;
		if (c != null)
			writer.execute(() -> write(c, line));
	}

	// Asks the script whether that place on the desktop is a window's title bar:
	// Callback.onTitleBar answers, with the same id.
	void askTitleBar(int id, int x, int y)
	{
		sendOnce("at " + id + " " + Math.max(0, x) + " " + Math.max(0, y));
	}


	// Asks the script whether the window at that place takes touches:
	// Callback.onPinch answers, with the same id. False, and no answer, when
	// the script is not connected.
	boolean askPinch(int id, int x, int y)
	{
		return ask("pinch", id, x, y);
	}

	// Asks whether one finger at that place, in the desktop's pixels, goes to
	// the window there as a touch (inside Chromium's or an Android app's
	// window, not on its title bar): Callback.onPinch answers, with the same
	// id. False, and no answer, when the script is not connected.
	boolean askFinger(int id, int x, int y)
	{
		return ask("finger", id, x, y);
	}

	private boolean ask(String what, int id, int x, int y)
	{
		Socket c = client;
		if (c == null)
			return false;
		writer.execute(() -> write(c, what + " " + id + " " + Math.max(0, x) + " " + Math.max(0, y)));
		return true;
	}

	// Asks the script what Android's Back is to do on the desktop:
	// Callback.onBack answers. False, and no answer, when the script is not
	// connected.
	boolean askBack()
	{
		Socket c = client;
		if (c == null)
			return false;
		writer.execute(() -> write(c, "back"));
		return true;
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
					String line1 = buttonLine;
					if (line1 != null)
						writer.execute(() -> write(c, line1));
					String line2 = sizeLine;
					if (line2 != null)
						writer.execute(() -> write(c, line2));
					String line3 = nextLine;
					nextLine = null;
					if (line3 != null)
						writer.execute(() -> write(c, line3));
					String line;
					while (thread == self && (line = in.readLine()) != null)
						handle(line.trim());
				}
				catch (IOException e)
				{
					// the session script went away, or stop() closed the socket
				}
				client = null;
				// nothing says when the menu closes now
				ui.post(() -> callback.onMenu(null, 0));
				// nor answers a pinch's question
				ui.post(() -> callback.onPinch(-1, false, false));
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
		if (line.startsWith("kind "))
		{
			final String kind = line.substring(5).trim();
			if (kind.equals("text") || kind.equals("password") || kind.equals("keys"))
				ui.post(() -> callback.onInputKind(kind));
			return;
		}
		if (line.equals("hide"))
		{
			ui.post(callback::onTextFocusLost);
			return;
		}
		if (line.equals("close"))
		{
			ui.post(callback::onFrontWindowNoText);
			return;
		}
		if (line.equals("open"))
		{
			ui.post(callback::onFrontWindowHadKeyboard);
			return;
		}
		if (line.startsWith("front "))
		{
			final boolean android = line.equals("front android");
			ui.post(() -> callback.onFrontAndroid(android));
			return;
		}
		if (line.startsWith("fullscreen "))
		{
			final boolean fullscreen = line.equals("fullscreen 1");
			ui.post(() -> callback.onFullscreen(fullscreen));
			return;
		}
		if (line.startsWith("panel "))
		{
			try
			{
				final String[] word = line.substring(6).trim().split("\\s+");
				final int height = Integer.parseInt(word[0]);
				final int width = word.length > 1 ? Integer.parseInt(word[1]) : 0;
				final int left = word.length > 2 ? Integer.parseInt(word[2]) : 0;
				ui.post(() -> callback.onPanel(height, width, left));
			}
			catch (NumberFormatException e)
			{
				// not a height
			}
			return;
		}
		if (line.startsWith("pinch "))
		{
			final String[] word = line.split("\\s+");
			try
			{
				final int id = Integer.parseInt(word[1]);
				final boolean held = word.length > 2 && word[2].equals("2");
				final boolean touch = held || (word.length > 2 && word[2].equals("1"));
				ui.post(() -> callback.onPinch(id, touch, held));
			}
			catch (NumberFormatException | ArrayIndexOutOfBoundsException e)
			{
				// not an answer
			}
			return;
		}
		if (line.startsWith("title "))
		{
			final String[] word = line.split("\\s+");
			try
			{
				final int id = Integer.parseInt(word[1]);
				final boolean titleBar = word.length > 2 && word[2].equals("1");
				final boolean holds = word.length > 2 && word[2].equals("2");
				ui.post(() -> callback.onTitleBar(id, titleBar, holds));
			}
			catch (NumberFormatException | ArrayIndexOutOfBoundsException e)
			{
				// not an answer
			}
			return;
		}
		if (line.startsWith("back "))
		{
			final String action = line.substring(5).trim();
			ui.post(() -> callback.onBack(action));
			return;
		}
		if (line.equals("turned"))
		{
			ui.post(callback::onTurned);
			return;
		}
		if (line.equals("panelshown"))
		{
			ui.post(callback::onPanelShown);
			return;
		}
		if (line.equals("menucoming"))
		{
			ui.post(callback::onMenuComing);
			return;
		}
		if (line.equals("menuready"))
		{
			ui.post(callback::onMenuReady);
			return;
		}
		if (line.equals("nomenu"))
		{
			ui.post(() -> callback.onMenu(null, 0));
			return;
		}
		if (line.startsWith("menu "))
		{
			final String[] word = line.split("\\s+");
			final Rect button = rect(java.util.Arrays.copyOf(word, Math.min(word.length, 5)));
			int size = 0;
			try
			{
				size = word.length > 5 ? Integer.parseInt(word[5]) : 0;
			}
			catch (NumberFormatException e)
			{
				// no icon
			}
			final int icon = size;
			if (button != null)
				ui.post(() -> callback.onMenu(button, icon));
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
