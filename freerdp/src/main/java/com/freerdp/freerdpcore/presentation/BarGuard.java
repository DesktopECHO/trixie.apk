/*
   Keeps Android's own screens off the desktop while it is in front.

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.content.res.Resources;
import android.os.Build;
import android.os.Binder;
import android.os.IBinder;

import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * While the desktop is in front, a swipe from the top of the screen does not
 * pull Android's quick settings and notifications over it, and no
 * notification slides in over it.
 *
 * An app can only hide the system's bars: the system answers a swipe from
 * the screen's edge before the app sees the touch. The status bar service
 * can be told to leave these things out, by a caller that may (root may).
 * So this class is two things:
 *
 * - In the app, set() keeps a root shell, and has it start a helper as the
 *   desktop comes to the front and end it as the desktop leaves.
 * - The helper is this class's main(), run by app_process from the app's
 *   own APK. It calls the status bar service's disable() and disable2(),
 *   which every Android since 5 has, and stays until it is ended.
 *
 * The service keeps what a caller asked for only while that caller lives.
 * So ending the helper puts everything back, and the helper ends by itself
 * when the app is gone: nothing stays left out after a crash.
 *
 * With "Hide navigation bar", on Android 10 and older the helper also takes
 * the navigation bar off the screen: the window manager's overscan of the
 * bar's edge is made the bar's thickness below 0, so the bar lies past the
 * edge, also while the keyboard is open (Android 7 shows the bar then in
 * spite of the app's immersive mode) and after a swipe from the edge. The
 * edge follows the screen as it turns. The overscan is put back when the
 * helper is ended, and by the helper when the app is gone. Android 11 has no
 * overscan: there the app's immersive mode hides the bar, which a swipe from
 * the edge shows for a moment. The shell is
 * given command lines only, as the app's other root shell is: a helper that
 * read the shell's own input found it ended at once under SuperSU.
 */
public final class BarGuard
{
	// StatusBarManager's DISABLE_* and DISABLE2_*, the same in every release.
	private static final int EXPAND = 0x00010000;
	private static final int NOTIFICATION_ALERTS = 0x00040000;
	private static final int QUICK_SETTINGS = 0x00000001;
	private static final int NOTIFICATION_SHADE = 0x00000004;

	private static final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
		Thread thread = new Thread(r, "BarGuard");
		thread.setDaemon(true);
		return thread;
	});
	/** A root shell kept by the app, given the lines that start and end the helper. */
	public interface Root
	{
		/** Runs lines in the shell itself; false without root. */
		boolean run(String lines);
	}
	// The app's root shell, when it has one to share: root managers show a
	// message for each su that is started. Without it, a shell of its own.
	public static volatile Root root;
	// the root shell that starts and ends the helper
	private static Process helper;
	private static OutputStream toHelper;
	// a helper may be running
	private static boolean started;

	private BarGuard()
	{
	}

	/**
	 * Says whether the desktop is in front.
	 *
	 * @param context any of the app's
	 * @param guard   true while the desktop is in front
	 * @param hideBar true to keep the navigation bar off the screen
	 */
	public static synchronized void set(Context context, boolean guard, boolean hideBar)
	{
		apk = context.getPackageCodePath();
		guarding = guard;
		shadeAllowed = false;
		barPastEdge = guard && hideBar && Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q;
		resend();
	}

	/**
	 * Whether a pull-down may open the notifications and quick settings,
	 * while the desktop is in front: while the status bar is in view, as a
	 * swipe from the top brings it in.
	 */
	public static synchronized void allowShade(boolean allow)
	{
		if (!guarding || allow == shadeAllowed)
			return;
		shadeAllowed = allow;
		resend();
	}

	private static String apk;
	private static boolean guarding;
	private static boolean shadeAllowed;

	private static void resend()
	{
		final String path = apk;
		final int what = !guarding ? 0 : shadeAllowed ? NOTIFICATION_ALERTS
		                                               : EXPAND | NOTIFICATION_ALERTS;
		final int what2 = !guarding || shadeAllowed ? 0 : QUICK_SETTINGS | NOTIFICATION_SHADE;
		final boolean overscan = barPastEdge;
		worker.execute(() -> send(path, what, what2, overscan));
	}

	// the helper was asked to keep the navigation bar past the screen's edge
	private static volatile boolean barPastEdge;

	/**
	 * Whether the navigation bar is kept past the screen's edge: the
	 * keyboard's window then reaches past it as well, by the bar.
	 */
	public static boolean barPastEdge()
	{
		return barPastEdge;
	}

	private static void send(String apk, int what, int what2, boolean overscan)
	{
		// Nothing to put back when no helper has left anything out.
		if (!started && what == 0 && what2 == 0)
			return;
		// The helper before this one ends, and with it what it left out; the
		// overscan it set is put back.
		String line = "[ -n \"$guard\" ] && kill $guard 2>/dev/null; guard=; " +
		              "[ -n \"$overscan\" ] && wm overscan reset >/dev/null 2>&1; overscan=\n";
		if (what != 0 || what2 != 0)
			line += "CLASSPATH='" + apk + "' app_process /system/bin " + BarGuard.class.getName() +
			        " " + android.os.Process.myPid() + " " + what + " " + what2 + " " +
			        (overscan ? 1 : 0) + " </dev/null >/dev/null 2>&1 & guard=$!" +
			        (overscan ? "; overscan=1" : "") + "\n";
		Root shared = root;
		if (shared != null)
		{
			if (shared.run(line))
				started = what != 0 || what2 != 0;
			return;
		}
		// A shell that ended since the last line is started again, once.
		for (int attempt = 0; attempt < 2; attempt++)
		{
			try
			{
				if (helper == null)
				{
					helper = Runtime.getRuntime().exec("su");
					toHelper = helper.getOutputStream();
				}
				toHelper.write(line.getBytes());
				toHelper.flush();
				started = true;
				return;
			}
			catch (Exception e)
			{
				// no root, or the shell ended
				if (helper != null)
					helper.destroy();
				helper = null;
				toHelper = null;
			}
		}
	}

	/**
	 * The helper: APP-PID WHAT WHAT2 [OVERSCAN]. Leaves WHAT and WHAT2 out
	 * until it is ended or the app whose process id is APP-PID is gone; with
	 * OVERSCAN 1, keeps the navigation bar past the screen's edge meanwhile.
	 */
	public static void main(String[] args) throws Exception
	{
		if (args.length != 3 && args.length != 4)
			System.exit(2);
		Bar bar = args.length == 4 && args[3].equals("1") ? Bar.of() : null;
		IBinder binder = (IBinder)Class.forName("android.os.ServiceManager")
		                     .getMethod("getService", String.class)
		                     .invoke(null, "statusbar");
		Object service = Class.forName("com.android.internal.statusbar.IStatusBarService$Stub")
		                     .getMethod("asInterface", IBinder.class)
		                     .invoke(null, binder);
		Method disable = find(service, "disable");
		Method disable2 = find(service, "disable2");
		// What the service remembers the caller by, and watches the life of.
		IBinder token = new Binder();
		try
		{
			if (disable != null)
				disable.invoke(service, Integer.parseInt(args[1]), token, "android");
			if (disable2 != null)
				disable2.invoke(service, Integer.parseInt(args[2]), token, "android");
		}
		catch (Exception e)
		{
			// a release whose service takes it another way: nothing is left out
			System.exit(1);
		}
		File app = new File("/proc/" + args[0]);
		if (bar == null)
		{
			while (app.exists())
				Thread.sleep(1000);
			System.exit(0);
		}
		while (app.exists())
		{
			bar.follow();
			Thread.sleep(BAR_CHECK_MS);
		}
		bar.putBack();
		System.exit(0);
	}

	// How often the helper looks whether the screen has turned.
	private static final int BAR_CHECK_MS = 300;

	/**
	 * The navigation bar kept past the screen's edge, on Android 10 and
	 * older, through the window manager's overscan of display 0. Overscan is
	 * of the display's own edges (left, top, right, bottom as it stands
	 * unturned), and the bar is at an edge of the turned screen.
	 */
	private static final class Bar
	{
		private static final int LEFT = 0, TOP = 1, RIGHT = 2, BOTTOM = 3;
		private final Object manager;
		private final Method setOverscan;
		private final int width, height; // the display unturned, in pixels
		private final boolean canMove;   // to the side, turned (phones)
		private int rotation = -1;

		private Bar(Object manager, Method setOverscan, int width, int height, boolean canMove)
		{
			this.manager = manager;
			this.setOverscan = setOverscan;
			this.width = width;
			this.height = height;
			this.canMove = canMove;
		}

		/** The window manager's, or null without a bar or overscan. */
		static Bar of()
		{
			try
			{
				IBinder binder = (IBinder)Class.forName("android.os.ServiceManager")
				                     .getMethod("getService", String.class)
				                     .invoke(null, "window");
				Object manager = Class.forName("android.view.IWindowManager$Stub")
				                     .getMethod("asInterface", IBinder.class)
				                     .invoke(null, binder);
				Class<?> type = manager.getClass();
				Method setOverscan = type.getMethod("setOverscan", int.class, int.class,
				                                    int.class, int.class, int.class);
				boolean hasBar;
				try
				{
					hasBar = (Boolean)type.getMethod("hasNavigationBar").invoke(manager);
				}
				catch (NoSuchMethodException e)
				{
					// Android 10
					hasBar = (Boolean)type.getMethod("hasNavigationBar", int.class)
					             .invoke(manager, 0);
				}
				if (!hasBar)
					return null;
				android.graphics.Point size = new android.graphics.Point();
				type.getMethod("getBaseDisplaySize", int.class, android.graphics.Point.class)
				    .invoke(manager, 0, size);
				int density = (Integer)type.getMethod("getBaseDisplayDensity", int.class)
				                  .invoke(manager, 0);
				// as the window manager decides it: a display that is not
				// square and less than 600dp across (a phone's)
				int shortest = Math.min(size.x, size.y) * 160 / Math.max(density, 1);
				boolean canMove = size.x != size.y && shortest < 600;
				Resources system = Resources.getSystem();
				int id = system.getIdentifier("config_navBarCanMove", "bool", "android");
				if (id != 0)
					canMove = canMove && system.getBoolean(id);
				return new Bar(manager, setOverscan, size.x, size.y, canMove);
			}
			catch (Exception e)
			{
				return null;
			}
		}

		/** Past the edge where the bar is with the screen as it is turned now. */
		void follow() throws Exception
		{
			int now = rotation();
			if (now == rotation)
				return;
			rotation = now;
			boolean wide = (width > height) != (now % 2 == 1);
			int edge, thickness;
			if (canMove && wide)
			{
				// at the turned screen's right, or its left turned the other
				// way round (Android 8 and later)
				int side = now == 3 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? LEFT : RIGHT;
				edge = (side + now) % 4;
				thickness = size("navigation_bar_width");
			}
			else
			{
				edge = (BOTTOM + now) % 4;
				thickness = size(wide ? "navigation_bar_height_landscape" : "navigation_bar_height");
			}
			int[] overscan = new int[4];
			overscan[edge] = -thickness;
			setOverscan.invoke(manager, 0, overscan[LEFT], overscan[TOP], overscan[RIGHT],
			                   overscan[BOTTOM]);
		}

		void putBack()
		{
			try
			{
				setOverscan.invoke(manager, 0, 0, 0, 0, 0);
			}
			catch (Exception e)
			{
				// the window manager is gone with the system
			}
		}

		private int rotation() throws Exception
		{
			try
			{
				return (Integer)manager.getClass().getMethod("getDefaultDisplayRotation")
				    .invoke(manager);
			}
			catch (NoSuchMethodException e)
			{
				// Android 7
				return (Integer)manager.getClass().getMethod("getRotation").invoke(manager);
			}
		}

		private static int size(String name)
		{
			Resources system = Resources.getSystem();
			int id = system.getIdentifier(name, "dimen", "android");
			return id == 0 ? 0 : system.getDimensionPixelSize(id);
		}
	}

	// The service's NAME(int, IBinder, String), or null where it has none
	// (disable2 came with Android 7).
	private static Method find(Object service, String name)
	{
		try
		{
			return service.getClass().getMethod(name, int.class, IBinder.class, String.class);
		}
		catch (NoSuchMethodException e)
		{
			return null;
		}
	}
}
