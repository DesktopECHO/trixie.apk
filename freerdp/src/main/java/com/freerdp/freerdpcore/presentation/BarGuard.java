/*
   Keeps Android's own screens off the desktop while it is in front.

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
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
 * notification slides in over it. When the user has asked for it, Home and
 * Recents do nothing either.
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
 * when the app is gone: nothing stays left out after a crash. The shell is
 * given command lines only, as the app's other root shell is: a helper that
 * read the shell's own input found it ended at once under SuperSU.
 */
public final class BarGuard
{
	// StatusBarManager's DISABLE_* and DISABLE2_*, the same in every release.
	private static final int EXPAND = 0x00010000;
	private static final int NOTIFICATION_ALERTS = 0x00040000;
	private static final int HOME = 0x00200000;
	private static final int RECENT = 0x01000000;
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
	 * @param context    any of the app's
	 * @param guard      true while the desktop is in front
	 * @param navigation true to leave Home and Recents out too
	 */
	public static void set(Context context, boolean guard, boolean navigation)
	{
		final String apk = context.getPackageCodePath();
		final int what = !guard ? 0 : EXPAND | NOTIFICATION_ALERTS | (navigation ? HOME | RECENT : 0);
		final int what2 = !guard ? 0 : QUICK_SETTINGS | NOTIFICATION_SHADE;
		worker.execute(() -> send(apk, what, what2));
	}

	private static void send(String apk, int what, int what2)
	{
		// Nothing to put back when no helper has left anything out.
		if (!started && what == 0 && what2 == 0)
			return;
		// The helper before this one ends, and with it what it left out.
		String line = "[ -n \"$guard\" ] && kill $guard 2>/dev/null; guard=\n";
		if (what != 0 || what2 != 0)
			line += "CLASSPATH='" + apk + "' app_process /system/bin " + BarGuard.class.getName() +
			        " " + android.os.Process.myPid() + " " + what + " " + what2 +
			        " </dev/null >/dev/null 2>&1 & guard=$!\n";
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
	 * The helper: APP-PID WHAT WHAT2. Leaves WHAT and WHAT2 out until it is
	 * ended or the app whose process id is APP-PID is gone.
	 */
	public static void main(String[] args) throws Exception
	{
		if (args.length != 3)
			System.exit(2);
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
		while (app.exists())
			Thread.sleep(1000);
		System.exit(0);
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
