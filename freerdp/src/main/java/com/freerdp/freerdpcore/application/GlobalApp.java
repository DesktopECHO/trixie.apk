/*
   Android Main Application

   Copyright 2013 Thincast Technologies GmbH, Author: Martin Fleisz

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.application;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.freerdp.freerdpcore.domain.BookmarkBase;
import com.freerdp.freerdpcore.presentation.ApplicationSettingsActivity;
import com.freerdp.freerdpcore.services.LibFreeRDP;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The client's sessions and connection events. In Trixie this is not the
 * application: init() sets it up the first time a session starts, and it
 * leaves the app's theme alone.
 */
public class GlobalApp implements LibFreeRDP.EventListener
{
	private static final String TAG = "GlobalApp";
	private static final Map<Long, SessionState> sessionMap =
	    Collections.synchronizedMap(new HashMap<Long, SessionState>());

	private static GlobalApp instance;
	private final Context context;

	/** Per-session connection event listener. Callbacks are invoked on the main thread. */
	public interface SessionEventListener
	{
		void onConnectionSuccess();

		void onConnectionFailure();

		void onDisconnected();
	}

	private static final Map<Long, SessionEventListener> sessionListeners =
	    new ConcurrentHashMap<>();
	private static final Handler mainHandler = new Handler(Looper.getMainLooper());

	// timer for disconnecting sessions after the screen was turned off
	private static Timer disconnectTimer = null;

	private GlobalApp(Context context)
	{
		this.context = context;
	}

	/** Sets the client up, once. */
	public static synchronized void init(Context context)
	{
		if (instance != null)
			return;
		instance = new GlobalApp(context.getApplicationContext());

		/* Initialize preferences. */
		ApplicationSettingsActivity.get(instance.context);

		LibFreeRDP.setEventListener(instance);

		// init screen receiver here (this can't be declared in AndroidManifest - refer to:
		// http://thinkandroid.wordpress.com/2010/01/24/handling-screen-off-and-screen-on-intents/
		IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
		filter.addAction(Intent.ACTION_SCREEN_OFF);
		ContextCompat.registerReceiver(instance.context, new ScreenReceiver(), filter,
		                               ContextCompat.RECEIVER_EXPORTED);
	}

	public static void registerSessionListener(long instance, SessionEventListener listener)
	{
		sessionListeners.put(instance, listener);
	}

	public static void unregisterSessionListener(long instance)
	{
		sessionListeners.remove(instance);
	}

	private static final int SUCCESS = 0;
	private static final int FAILURE = 1;
	private static final int DISCONNECTED = 2;

	private void dispatch(long instance, final int event)
	{
		final SessionEventListener listener = sessionListeners.get(instance);
		if (listener == null)
			return;
		mainHandler.post(new Runnable() {
			@Override public void run()
			{
				switch (event)
				{
					case SUCCESS:
						listener.onConnectionSuccess();
						break;
					case FAILURE:
						listener.onConnectionFailure();
						break;
					default:
						listener.onDisconnected();
						break;
				}
			}
		});
	}

	// Disconnect handling for Screen on/off events
	static public void startDisconnectTimer()
	{
		if (instance == null)
			return;
		final int timeoutMinutes = ApplicationSettingsActivity.getDisconnectTimeout(instance.context);
		if (timeoutMinutes > 0)
		{
			// start disconnect timeout...
			disconnectTimer = new Timer();
			disconnectTimer.schedule(new DisconnectTask(), (long)timeoutMinutes * 60 * 1000);
		}
	}

	static public void cancelDisconnectTimer()
	{
		// cancel any pending timer events
		if (disconnectTimer != null)
		{
			disconnectTimer.cancel();
			disconnectTimer.purge();
			disconnectTimer = null;
		}
	}

	// RDP session handling
	static public SessionState createSession(BookmarkBase bookmark, Context context)
	{
		SessionState session = new SessionState(LibFreeRDP.newInstance(context), bookmark);
		sessionMap.put(session.getInstance(), session);
		return session;
	}

	static public SessionState createSession(Uri openUri, Context context)
	{
		SessionState session = new SessionState(LibFreeRDP.newInstance(context), openUri);
		sessionMap.put(session.getInstance(), session);
		return session;
	}

	static public SessionState getSession(long instance)
	{
		return sessionMap.get(instance);
	}

	static public Collection<SessionState> getSessions()
	{
		// return a copy of the session items
		return new ArrayList<>(sessionMap.values());
	}

	static public void freeSession(long instance)
	{
		if (sessionMap.containsKey(instance))
		{
			sessionMap.remove(instance);
			LibFreeRDP.freeInstance(instance);
		}
	}

	// //////////////////////////////////////////////////////////////////////
	// Implementation of LibFreeRDP.EventListener
	@Override public void OnPreConnect(long instance)
	{
		Log.v(TAG, "OnPreConnect");
	}

	public void OnConnectionSuccess(long instance)
	{
		Log.v(TAG, "OnConnectionSuccess");
		dispatch(instance, SUCCESS);
	}

	public void OnConnectionFailure(long instance)
	{
		Log.v(TAG, "OnConnectionFailure");
		dispatch(instance, FAILURE);
	}

	public void OnDisconnecting(long instance)
	{
		Log.v(TAG, "OnDisconnecting");
	}

	public void OnDisconnected(long instance)
	{
		Log.v(TAG, "OnDisconnected");
		dispatch(instance, DISCONNECTED);
	}

	// TimerTask for disconnecting sessions after screen was turned off
	private static class DisconnectTask extends TimerTask
	{
		@Override public void run()
		{
			Log.v("DisconnectTask", "Doing action");
			// disconnect any running rdp session
			Collection<SessionState> sessions = GlobalApp.getSessions();
			for (SessionState session : sessions)
			{
				LibFreeRDP.disconnect(session.getInstance());
			}
		}
	}
}
