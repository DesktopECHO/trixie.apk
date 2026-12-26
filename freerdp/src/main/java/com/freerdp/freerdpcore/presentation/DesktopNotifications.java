package com.freerdp.freerdpcore.presentation;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * The desktop's notifications in Android's shade. The session script
 * (trixie-text-focus, NotifyBridge) sends each notification the desktop gets
 * to 127.0.0.1:4719, one line a connection:
 *
 *     notify ID APP<tab>SUMMARY<tab>BODY<tab>ICON
 *     close ID
 *
 * A tap brings the desktop to the front, and the window of the program that
 * sent the notification: the session script is told "open ID"
 * (SessionActivity.onNewIntent).
 *
 * ICON, the program's own icon or the notification's picture (a PNG in
 * base64, or nothing), is the notification's large icon; the small one is
 * the app's, as Android draws that in one colour.
 *
 * Each is posted, and shows at the top of the screen as any app's does, with
 * no sound, whether the desktop is in front or behind; a tap brings the
 * desktop to the front. The desktop shows none of its own meanwhile: the
 * session script keeps them for a computer connected to the desktop instead
 * of this client. A notification goes when it is tapped or swiped away, when
 * its program takes it back ("close") and when the session ends. It listens
 * while a session is open.
 */
final class DesktopNotifications
{
	private static final String TAG = "DesktopNotifications";
	static final int PORT = 4719;
	/** The tapped notification's ID, in the intent that opens the desktop. */
	static final String EXTRA_ID = "com.freerdp.freerdpcore.DESKTOP_NOTIFICATION";
	// shown at the top of the screen (high importance), with no sound
	private static final String CHANNEL = "DESKTOP_ALERT_CHANNEL";
	// the channel of versions that posted only while the desktop was behind
	private static final String OLD_CHANNEL = "DESKTOP_CHANNEL";
	// ids of the desktop's notifications are offset from the app's own
	private static final int ID_BASE = 0x40000000;

	private final Context context;
	private final Handler ui = new Handler(Looper.getMainLooper());
	private final Set<Integer> posted = new HashSet<>();
	private ServerSocket server;
	private Thread thread;

	DesktopNotifications(Context context)
	{
		this.context = context.getApplicationContext();
	}

	void start()
	{
		if (thread != null)
			return;
		try
		{
			server = new ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"));
			server.setReuseAddress(true);
		}
		catch (IOException e)
		{
			Log.w(TAG, "no notifications from the desktop: " + e);
			return;
		}
		final ServerSocket s = server;
		thread = new Thread(() -> {
			while (!s.isClosed())
			{
				try (Socket c = s.accept())
				{
					c.setSoTimeout(2000);
					BufferedReader in = new BufferedReader(
					    new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
					String line;
					while ((line = in.readLine()) != null)
					{
						final String l = line;
						ui.post(() -> handle(l));
					}
				}
				catch (IOException ignored)
				{
				}
			}
		}, TAG);
		thread.setDaemon(true);
		thread.start();
	}

	void stop()
	{
		if (server != null)
		{
			try
			{
				server.close();
			}
			catch (IOException ignored)
			{
			}
		}
		server = null;
		thread = null;
		clear();
	}

	private void clear()
	{
		NotificationManagerCompat nm = NotificationManagerCompat.from(context);
		for (int id : posted)
			nm.cancel(ID_BASE + id);
		posted.clear();
	}

	private void handle(String line)
	{
		NotificationManagerCompat nm = NotificationManagerCompat.from(context);
		if (line.startsWith("close "))
		{
			try
			{
				int id = Integer.parseInt(line.substring(6).trim());
				if (posted.remove(id))
					nm.cancel(ID_BASE + id);
			}
			catch (NumberFormatException ignored)
			{
			}
			return;
		}
		if (!line.startsWith("notify "))
			return;
		String rest = line.substring(7);
		int space = rest.indexOf(' ');
		if (space < 0)
			return;
		int id;
		try
		{
			id = Integer.parseInt(rest.substring(0, space)) & 0x3fffffff;
		}
		catch (NumberFormatException e)
		{
			return;
		}
		String[] parts = rest.substring(space + 1).split("\t", -1);
		String app = parts.length > 0 ? parts[0] : "";
		String summary = parts.length > 1 ? parts[1] : "";
		String body = parts.length > 2 ? parts[2] : "";
		if (summary.isEmpty() && body.isEmpty())
			return;
		channel();
		Intent open = new Intent(context, SessionActivity.class);
		open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		open.putExtra(EXTRA_ID, id);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT;
		if (Build.VERSION.SDK_INT >= 23)
			flags |= PendingIntent.FLAG_IMMUTABLE;
		PendingIntent tap = PendingIntent.getActivity(context, id, open, flags);
		NotificationCompat.Builder b =
		    new NotificationCompat.Builder(context, CHANNEL)
		        .setSmallIcon(icon())
		        .setContentTitle(summary.isEmpty() ? app : summary)
		        .setContentText(body)
		        .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
		        .setContentIntent(tap)
		        .setAutoCancel(true)
		        // before Android 8, which has no channels: at the top of the
		        // screen (high priority, and a vibration that is none), silent
		        .setPriority(NotificationCompat.PRIORITY_HIGH)
		        .setVibrate(new long[0]);
		if (!app.isEmpty() && !summary.isEmpty())
			b.setSubText(app);
		if (parts.length > 3 && !parts[3].isEmpty())
		{
			try
			{
				byte[] png = android.util.Base64.decode(parts[3], android.util.Base64.DEFAULT);
				android.graphics.Bitmap picture =
				    android.graphics.BitmapFactory.decodeByteArray(png, 0, png.length);
				if (picture != null)
					b.setLargeIcon(picture);
			}
			catch (IllegalArgumentException ignored)
			{
				// not base64: the notification has no picture
			}
		}
		try
		{
			nm.notify(ID_BASE + id, b.build());
			posted.add(id);
		}
		catch (SecurityException e)
		{
			// no POST_NOTIFICATIONS
			Log.w(TAG, "notification not posted: " + e);
		}
	}

	private int icon()
	{
		int id = context.getResources().getIdentifier("ic_launcher", "mipmap",
		                                              context.getPackageName());
		return id != 0 ? id : android.R.drawable.stat_notify_chat;
	}

	private void channel()
	{
		if (Build.VERSION.SDK_INT < 26)
			return;
		NotificationManager nm = context.getSystemService(NotificationManager.class);
		if (nm == null || nm.getNotificationChannel(CHANNEL) != null)
			return;
		nm.deleteNotificationChannel(OLD_CHANNEL);
		int name = context.getResources().getIdentifier(
		    "desktop_notification_channel_name", "string", context.getPackageName());
		NotificationChannel c = new NotificationChannel(
		    CHANNEL, name != 0 ? context.getString(name) : "Desktop",
		    NotificationManager.IMPORTANCE_HIGH);
		c.setSound(null, null);
		c.enableVibration(false);
		nm.createNotificationChannel(c);
	}
}
