/*
   Android Session Activity

   Copyright 2013 Thincast Technologies GmbH, Author: Martin Fleisz
   Copyright 2026 Ibrahim Sevinc <ibrahim.sevinc.mail@gmail.com>

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
 */

package com.freerdp.freerdpcore.presentation;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Bitmap.Config;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver.OnGlobalLayoutListener;
import android.view.RoundedCorner;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Toast;

import com.freerdp.freerdpcore.R;
import com.freerdp.freerdpcore.application.GlobalApp;
import com.freerdp.freerdpcore.application.SessionState;
import com.freerdp.freerdpcore.domain.BookmarkBase;
import com.freerdp.freerdpcore.services.LibFreeRDP;
import com.freerdp.freerdpcore.utils.ClipboardManagerProxy;

public class SessionActivity extends AppCompatActivity
    implements LibFreeRDP.UIEventListener, ClipboardManagerProxy.OnClipboardChangedListener
{
	/** The connection to open, a BookmarkBase. */
	public static final String PARAM_BOOKMARK = "bookmark";
	public static final String PARAM_INSTANCE = "instance";
	private static final String TAG = "FreeRDP.SessionActivity";
	static volatile SessionActivity activeSession;
	private Bitmap bitmap;
	private SessionState session;
	private SessionView sessionView;
	private TouchPointerView touchPointerView;

	private static final int REFRESH_SESSIONVIEW = 1;
	private static final int DISPLAY_TOAST = 2;
	private static final int GRAPHICS_CHANGED = 6;
	private static final int POINTER_SET = 7;
	private static final int REQUEST_MEDIA_PERMISSIONS = 100;

	private RailWindowManager railManager;

	private final Handler uiHandler = new Handler(Looper.getMainLooper()) {
		@Override public void handleMessage(Message msg)
		{
			switch (msg.what)
			{
				case GRAPHICS_CHANGED:
				{
					sessionView.onSurfaceChange(session);
					scrollView.requestLayout();
					break;
				}
				case REFRESH_SESSIONVIEW:
				{
					sessionView.invalidateRegion();
					break;
				}
				case DISPLAY_TOAST:
				{
					Toast errorToast = Toast.makeText(getApplicationContext(), msg.obj.toString(),
					                                  Toast.LENGTH_LONG);
					errorToast.show();
					break;
				}
				case POINTER_SET:
				{
					Bundle data = msg.getData();
					if (data != null && data.containsKey("pixels"))
					{
						int[] pixels = data.getIntArray("pixels");
						int width = data.getInt("width");
						int height = data.getInt("height");
						int hotX = data.getInt("hotX");
						int hotY = data.getInt("hotY");
						sessionView.setRemoteCursor(pixels, width, height, hotX, hotY);
						if (touchPointerView != null)
							touchPointerView.setRemoteCursor(pixels, width, height, hotX, hotY);
					}
					else
					{
						sessionView.setRemoteCursor(null, 0, 0, 0, 0);
						if (touchPointerView != null)
							touchPointerView.setRemoteCursor(null, 0, 0, 0, 0);
					}
					break;
				}
			}
		}
	};

	private int screen_width;
	private int screen_height;
	// Trixie: the session view's size when the configuration last changed (as the device turned),
	// while the desktop has yet to be told the new one; -1 when nothing is waiting
	private int resize_from_width = -1;
	private int resize_from_height = -1;
	// the session view's width the new configuration gives, in pixels, and which wait is current
	private int resize_to_width = -1;
	private int resize_wait = 0;
	// the session view's bottom padding with no keyboard open, to size the desktop as if none were
	private int noKeyboardBottom = 0;
	// the screen's size in the last configuration, to tell a turn from other changes
	private int config_width_dp = -1;
	private int config_height_dp = -1;

	private BookmarkBase pendingConnectBookmark = null;
	private boolean connectCancelledByUser = false;
	private boolean sessionRunning = false;
	private long backPressedTime = 0;

	// The session whose connection events this activity gets, 0 for none.
	private long registeredInstance = 0;
	private ScrollView2D scrollView;
	// Trixie: opens Android's keyboard when text is being typed in the desktop
	private TextFocusListener textFocus;
	// the room above the keyboard last told to the desktop (TextFocusListener.send)
	private int keyboardRoom = -1;
	// true while the keyboard slides away: the desktop has been told it is closed
	private boolean keyboardClosing = false;
	// false for a text field the desktop must not move to, as a terminal's
	private boolean textFieldPans = true;
	// true while textCaret is the focused text field itself, not a text cursor the desktop sent
	private boolean caretIsField = false;
	// true while the keyboard is open because the desktop asked for it, not the user
	private boolean keyboardForTextFocus = false;
	// Trixie: the desktop has fitted the window in front above the keyboard, so nothing of it
	// is behind the keyboard and the desktop stays in place
	private boolean windowFitted = false;
	// a keyboard, Android's or the key bar, covers part of the desktop
	private boolean keyboardCovers = false;
	// where the desktop's text cursor is, in desktop pixels, to keep in view
	private android.graphics.Rect textCaret = null;
	// the desktop's text field that has the focus: a tap in it opens the keyboard
	private android.graphics.Rect textField = null;
	private ClipboardManagerProxy mClipboardManager;
	private SessionInputManager inputManager;
	private SessionDialogs dialogs;

	private FloatingToolbar floatingToolbar;

	void hideSystemBars()
	{
		boolean hideStatusBar = ApplicationSettingsActivity.getHideStatusBar(this);
		boolean hideNavBar = ApplicationSettingsActivity.getHideNavigationBar(this);

		if (inputManager != null && inputManager.isSoftInputActive())
		{
			// out of immersive mode while the IME is up, so the back gesture works right away
			hideNavBar = false;
		}

		WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

		// Before the bars are hidden, and only when it changes: on Android 11
		// setAttributes() puts the bars' behaviour back to "any touch shows
		// them", so the navigation bar came back at the first touch and stayed.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
		{
			int cutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
			                     ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
			                     : WindowManager.LayoutParams
			                           .LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
			WindowManager.LayoutParams lp = getWindow().getAttributes();
			if (lp.layoutInDisplayCutoutMode != cutoutMode)
			{
				lp.layoutInDisplayCutoutMode = cutoutMode;
				getWindow().setAttributes(lp);
			}
		}

		if (getSupportActionBar() != null)
			getSupportActionBar().hide();

		WindowInsetsControllerCompat controller =
		    WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
		controller.setAppearanceLightStatusBars(false);
		controller.setAppearanceLightNavigationBars(false);

		getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
		getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
			getWindow().setNavigationBarContrastEnforced(false);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
		{
			int toHide = 0;
			int toShow = 0;
			if (hideStatusBar)
				toHide |= WindowInsetsCompat.Type.statusBars();
			else
				toShow |= WindowInsetsCompat.Type.statusBars();

			if (hideNavBar)
				toHide |= WindowInsetsCompat.Type.navigationBars();
			else
				toShow |= WindowInsetsCompat.Type.navigationBars();

			if (toHide != 0)
			{
				// whatever stays hidden keeps immersive behaviour; BEHAVIOR_DEFAULT would let any
				// tap on the session pull the bar back in
				controller.setSystemBarsBehavior(
				    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
				controller.hide(toHide);
			}

			if (toShow != 0)
			{
				controller.show(toShow);
			}
		}
		else
		{
			// API 29: layout flags must be set explicitly to keep drawing behind system bars.
			int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
			            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
			if (hideStatusBar)
				flags |= View.SYSTEM_UI_FLAG_FULLSCREEN;
			if (hideNavBar)
				flags |= View.SYSTEM_UI_FLAG_HIDE_NAVIGATION;
			if ((flags & (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION)) !=
			    0)
				flags |= View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;

			getWindow().getDecorView().setSystemUiVisibility(flags);
		}
	}

	@Override public void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);

		hideSystemBars();

		this.setContentView(R.layout.session);
		config_width_dp = getResources().getConfiguration().screenWidthDp;
		config_height_dp = getResources().getConfiguration().screenHeightDp;

		Log.v(TAG, "Session.onCreate");

		// ATTENTION: We use the onGlobalLayout notification to start our
		// session.
		// This is because only then we can know the exact size of our session
		// when using fit screen
		// accounting for any status bars etc. that Android might throws on us.
		// A bit weird looking
		// but this is the only way ...
		final View activityRootView = findViewById(R.id.session_root_view);
		activityRootView.setFitsSystemWindows(false);
		ViewCompat.setOnApplyWindowInsetsListener(activityRootView,
		                                          (v, insets) -> onWindowInsetsChanged(v, insets));
		// Trixie: the desktop hears that the keyboard is closing as it starts to slide away,
		// so the window fitted above it grows back meanwhile. Android 11 and newer only:
		// before, AndroidX stands in for these calls by taking over the listener above.
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
			activityRootView.setWindowInsetsAnimationCallback(
			    new android.view.WindowInsetsAnimation.Callback(
			        android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
				    @NonNull @Override
				    public android.view.WindowInsetsAnimation.Bounds
				    onStart(@NonNull android.view.WindowInsetsAnimation animation,
				            @NonNull android.view.WindowInsetsAnimation.Bounds bounds)
				    {
					    WindowInsets now = activityRootView.getRootWindowInsets();
					    if ((animation.getTypeMask() & WindowInsets.Type.ime()) != 0 && now != null &&
					        !now.isVisible(WindowInsets.Type.ime()))
					    {
						    keyboardClosing = true;
						    if (keyboardRoom != 0 && textFocus != null)
						    {
							    keyboardRoom = 0;
							    textFocus.send("keyboard 0");
						    }
					    }
					    return bounds;
				    }

				    @NonNull @Override
				    public WindowInsets
				    onProgress(@NonNull WindowInsets insets,
				               @NonNull java.util.List<android.view.WindowInsetsAnimation> running)
				    {
					    return insets;
				    }

				    @Override public void onEnd(@NonNull android.view.WindowInsetsAnimation animation)
				    {
					    if ((animation.getTypeMask() & WindowInsets.Type.ime()) == 0)
						    return;
					    keyboardClosing = false;
					    reportKeyboardRoom();
				    }
			    });
		activityRootView.getViewTreeObserver().addOnGlobalLayoutListener(
		    new OnGlobalLayoutListener() {
			    @Override public void onGlobalLayout()
			    {
				    screen_width = scrollView.getWidth() - scrollView.getPaddingLeft() -
				                   scrollView.getPaddingRight();
				    screen_height = scrollView.getHeight() - scrollView.getPaddingTop() -
				                    scrollView.getPaddingBottom();
				    sendPendingResize();

				    // the keyboard's room is known only once the session has been laid out
				    // again: keep the desktop's text in view then, and tell the desktop
				    reportKeyboardRoom();
				    if (textCaret != null)
					    scrollView.post(SessionActivity.this::scrollToTextCaret);

				    // start session
				    if (!sessionRunning && getIntent() != null)
				    {
					    processIntent(getIntent());
					    sessionRunning = true;
				    }
			    }
		    });

		sessionView = findViewById(R.id.sessionView);
		sessionView.requestFocus();

		touchPointerView = findViewById(R.id.touchPointerView);

		floatingToolbar = new FloatingToolbar(this, new FloatingToolbar.Listener() {
			@Override public void onToggleTouchPointer()
			{
				if (inputManager != null)
					inputManager.toggleTouchPointer();
			}
			@Override public void onToggleKeyboard()
			{
				keyboardForTextFocus = false;
				if (inputManager != null)
					inputManager.toggleKeyboard();
			}
		});

		ExtendedKeyboardView keyboard = findViewById(R.id.extended_keyboard);

		scrollView = findViewById(R.id.sessionScrollView);
		scrollView.setScrollViewListener(null);
		textFocus = new TextFocusListener(new TextFocusListener.Callback() {
			@Override public void onTextFocus(android.graphics.Rect caret)
			{
				onDesktopTextFocus(caret);
			}
			@Override public void onTextFocusLost()
			{
				onDesktopTextFocusLost();
			}
			@Override public void onTextField(android.graphics.Rect field, boolean pan)
			{
				textField = field;
				textFieldPans = pan;
				// the field moved, as when the panel's menu was fitted above the keyboard
				if (caretIsField && textCaret != null && !textCaret.equals(field))
				{
					textCaret = new android.graphics.Rect(field);
					scrollView.post(SessionActivity.this::scrollToTextCaret);
				}
			}
			@Override public void onWindowFitted(boolean fitted)
			{
				windowFitted = fitted;
				applyVerticalPan();
			}
		});
		railManager = new RailWindowManager(this, findViewById(R.id.railContainer), sessionView);
		GlobalApp.init(getApplicationContext());

		dialogs = new SessionDialogs(this, new SessionDialogs.OnUserCancelListener() {
			@Override public void onUserCancel()
			{
				connectCancelledByUser = true;
			}
		});

		// Wire up the input manager (instance is attached later in bindSession()).
		inputManager =
		    new SessionInputManager(this, scrollView, sessionView, touchPointerView, keyboard);
		inputManager.setTapListener(this::onDesktopTap);
		sessionView.setSessionViewListener(inputManager);
		touchPointerView.setTouchPointerListener(inputManager);
		// No pinch-to-zoom: the desktop always fills the screen, and two
		// fingers scroll (and tap for a right-click).

		mClipboardManager = ClipboardManagerProxy.getClipboardManager(this);
		mClipboardManager.addClipboardChangedListener(this);

		getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			@Override public void handleOnBackPressed()
			{
				handleBackPressed();
			}
		});

		hideSystemBars();
	}

	@Override public void onWindowFocusChanged(boolean hasFocus)
	{
		super.onWindowFocusChanged(hasFocus);
		if (hasFocus)
		{
			hideSystemBars();
			mClipboardManager.getPrimaryClipManually();
		}
	}

	@Override protected void onStart()
	{
		super.onStart();
		Log.v(TAG, "Session.onStart");
		if (session != null)
			LibFreeRDP.setForeground(session.getInstance(), true);
	}

	@Override protected void onRestart()
	{
		super.onRestart();
		Log.v(TAG, "Session.onRestart");
	}

	@Override protected void onResume()
	{
		super.onResume();
		Log.v(TAG, "Session.onResume");
		activeSession = this;
		textFocus.start();
	}

	@Override protected void onPause()
	{
		super.onPause();
		Log.v(TAG, "Session.onPause");
		if (activeSession == this)
			activeSession = null;
		// the keyboard closes with the session: the script sets the menu back to its
		// full size when the connection ends, and gets this when it connects again
		textFocus.send("keyboard 0");
		keyboardRoom = 0;
		textFocus.stop();
		keyboardForTextFocus = false;
		windowFitted = false;
		textCaret = null;
		textField = null;
		// hide any visible keyboards
		inputManager.hideKeyboards();
	}

	@Override protected void onStop()
	{
		super.onStop();
		Log.v(TAG, "Session.onStop");
		if (session != null)
			LibFreeRDP.setForeground(session.getInstance(), false);
	}

	@Override protected void onDestroy()
	{
		if (connectThread != null)
		{
			connectThread.interrupt();
		}
		super.onDestroy();
		Log.v(TAG, "Session.onDestroy");

		// Cancel running disconnect timers.
		GlobalApp.cancelDisconnectTimer();

		// Disconnect only this activity's session.
		if (session != null)
			LibFreeRDP.disconnect(session.getInstance());

		// unregister freerdp session listener
		unregisterSessionListener();

		// remove clipboard listener
		mClipboardManager.removeClipboardboardChangedListener(this);

		// free session
		if (session != null)
			GlobalApp.freeSession(session.getInstance());

		session = null;
	}

	@Override public void onConfigurationChanged(Configuration newConfig)
	{
		super.onConfigurationChanged(newConfig);

		hideSystemBars();

		// Trixie: the desktop gets the new size once the session view has been laid out at it
		// (sendPendingResize, from onGlobalLayout). Sent from here, it was the size measured
		// before the device turned when the layout had not been done yet: turned back, a tablet
		// kept a desktop of the other orientation, with black bars beside it.
		// Only for a change of the screen's size: the keyboard changes the session view's height
		// too, and must not resize the desktop. The view is laid out again before the turn's own
		// layout when the keyboard was open (as it closes), at the old width, so the resize waits
		// for the width of the new configuration, which the keyboard does not change. A resize
		// that has not come within five seconds is given up.
		boolean resized = newConfig.screenWidthDp != config_width_dp ||
		                  newConfig.screenHeightDp != config_height_dp;
		config_width_dp = newConfig.screenWidthDp;
		config_height_dp = newConfig.screenHeightDp;
		if (resized && session != null && session.getBookmark() != null &&
		    session.getBookmark().getActiveScreenSettings().isFitScreen())
		{
			resize_from_width = screen_width;
			resize_from_height = screen_height;
			resize_to_width =
			    Math.round(newConfig.screenWidthDp * getResources().getDisplayMetrics().density);
			final int wait = ++resize_wait;
			scrollView.requestLayout();
			scrollView.postDelayed(() -> {
				if (wait == resize_wait)
					resize_from_width = -1;
			}, 5000);
		}
	}

	// Trixie: tells the desktop the session view's size after a change of configuration, once the
	// view has been laid out at a size other than the one it had then, and at about the width of
	// the new configuration (the screen's edges can take a little of it). The height is the
	// view's with no keyboard open: a keyboard open through the turn leaves the view only the
	// room above it (the extended keyboard sits above Android's, and the view above both), and
	// the desktop took that strip for its size, and kept it once the keyboard closed.
	private void sendPendingResize()
	{
		if (resize_from_width < 0 || session == null || screen_width <= 0 || screen_height <= 0)
			return;
		if (screen_width == resize_from_width && screen_height == resize_from_height)
			return;
		if (Math.abs(screen_width - resize_to_width) > resize_to_width / 7)
			return;
		resize_from_width = -1;
		LibFreeRDP.sendMonitorLayout(session.getInstance(), screen_width, heightWithoutKeyboard());
	}

	// The session view's height as it is with no keyboard open: from the top of the root view's
	// room to its bottom, less the view's own padding then (the navigation bar or the screen's
	// rounded corners). The view's height itself while no keyboard covers it.
	private int heightWithoutKeyboard()
	{
		View root = findViewById(R.id.session_root_view);
		if (!keyboardCovers || root == null || scrollView == null)
			return screen_height;
		int height = root.getHeight() - root.getPaddingTop() - root.getPaddingBottom() -
		             scrollView.getPaddingTop() - noKeyboardBottom;
		return height >= screen_height ? height : screen_height;
	}

	private WindowInsetsCompat onWindowInsetsChanged(View rootView, WindowInsetsCompat windowInsets)
	{
		boolean fitSafeArea = ApplicationSettingsActivity.getFitRoundedCorners(this);
		boolean hideStatusBar = ApplicationSettingsActivity.getHideStatusBar(this);
		boolean hideNavBar = ApplicationSettingsActivity.getHideNavigationBar(this);

		int insetsTop = windowInsets
		                    .getInsets(WindowInsetsCompat.Type.statusBars() |
		                               WindowInsetsCompat.Type.displayCutout())
		                    .top;
		// Trixie: the desktop stays clear of the camera's cutout, which is left black. Across the
		// top of an upright phone that strip is also where a swipe brings Android's bars in, so a
		// window's title bar is never there.
		Insets cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout());
		rootView.setPadding(cutout.left, hideStatusBar ? cutout.top : insetsTop, cutout.right,
		                    cutout.bottom);
		Insets navInsets = hideNavBar
		                       ? Insets.NONE
		                       : windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars());
		if (floatingToolbar != null)
			floatingToolbar.setInsets(navInsets.left, hideStatusBar ? 0 : insetsTop,
			                          navInsets.right, navInsets.bottom);

		int safeLeft = 0, safeTop = 0, safeRight = 0, safeBottom = 0;
		if (fitSafeArea && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
		{
			WindowInsets platformInsets = windowInsets.toWindowInsets();
			if (platformInsets != null)
			{
				boolean landscape = getResources().getConfiguration().orientation ==
				                    Configuration.ORIENTATION_LANDSCAPE;

				int radTL = cornerRadius(platformInsets, RoundedCorner.POSITION_TOP_LEFT);
				int radBL = cornerRadius(platformInsets, RoundedCorner.POSITION_BOTTOM_LEFT);
				int radTR = cornerRadius(platformInsets, RoundedCorner.POSITION_TOP_RIGHT);
				int radBR = cornerRadius(platformInsets, RoundedCorner.POSITION_BOTTOM_RIGHT);

				if (landscape)
				{
					safeLeft = Math.max(0, Math.max(radTL, radBL) - rootView.getPaddingLeft());
					safeRight = Math.max(0, Math.max(radTR, radBR) - rootView.getPaddingRight());
				}
				else
				{
					safeTop = Math.max(0, Math.max(radTL, radTR) - rootView.getPaddingTop());
					safeBottom = Math.max(0, Math.max(radBL, radBR) - rootView.getPaddingBottom());
				}
			}
		}

		int imeBottom = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;

		// the only reliable account of whether the IME is really on screen: it lets the input
		// manager tell an external dismissal from a show request that has not animated in yet
		if (inputManager != null)
			inputManager.onImeVisibilityChanged(imeBottom > 0);

		View extKeyboard = findViewById(R.id.extended_keyboard);
		if (extKeyboard instanceof ExtendedKeyboardView)
		{
			// imeBottom already covers the nav bar, so don't pad for it twice
			int kbdBottom = imeBottom > 0 ? 0 : navInsets.bottom;
			((ExtendedKeyboardView)extKeyboard)
			    .setInsets(Math.max(navInsets.left, safeLeft), Math.max(navInsets.right, safeRight),
			               kbdBottom);
		}

		// the keyboard reserves the bottom inset through its own margin, so the scroll view
		// above it must not pad for the nav bar again
		boolean kbdVisible = extKeyboard != null && extKeyboard.getVisibility() == View.VISIBLE;
		// Trixie: the desktop moves up and down only while a keyboard covers part of it, and
		// goes back in place when it closes
		keyboardCovers = kbdVisible || imeBottom > 0;
		applyVerticalPan();
		noKeyboardBottom = Math.max(safeBottom, navInsets.bottom);
		int scrollBottom = kbdVisible ? 0 : noKeyboardBottom;
		scrollView.setPadding(Math.max(safeLeft, navInsets.left), safeTop,
		                      Math.max(safeRight, navInsets.right), scrollBottom);

		// insets are consumed here, so lift the extended keyboard above the IME
		if (extKeyboard != null)
		{
			ViewGroup.MarginLayoutParams lp =
			    (ViewGroup.MarginLayoutParams)extKeyboard.getLayoutParams();
			if (lp.bottomMargin != imeBottom)
			{
				lp.bottomMargin = imeBottom;
				extKeyboard.setLayoutParams(lp);
			}
		}

		// the keyboard took or gave back room: keep the desktop's text cursor in view once
		// the session has been laid out again
		if (textCaret != null)
			scrollView.post(this::scrollToTextCaret);

		return WindowInsetsCompat.CONSUMED;
	}

	// Trixie: the desktop has focused something that takes text (TextFocusListener). Opens
	// Android's keyboard, unless one is open already or a physical keyboard is attached, and
	// keeps the text cursor in view.
	private void onDesktopTextFocus(android.graphics.Rect caret)
	{
		if (inputManager == null || hasPhysicalKeyboard())
			return;
		if (!inputManager.isKeyboardShown())
		{
			inputManager.toggleKeyboard();
			keyboardForTextFocus = true;
		}
		// no place, as for a terminal: the desktop stays where it is
		if (caret == null)
		{
			textCaret = null;
			caretIsField = false;
		}
		else
		{
			textCaret = caret;
			caretIsField = false;
			scrollToTextCaret();
		}
	}

	// The focus went to something that takes no text: closes the keyboard if it was opened
	// for the desktop, never one the user opened.
	private void onDesktopTextFocusLost()
	{
		textCaret = null;
		caretIsField = false;
		textField = null;
		if (inputManager != null && keyboardForTextFocus && inputManager.isKeyboardShown())
			inputManager.hideKeyboards();
		keyboardForTextFocus = false;
	}

	// A tap in the desktop's focused text field opens the keyboard, as a tap in a text field
	// does in Android: in a field the desktop opens it for by itself after it was closed, and
	// in one it does not open it for, such as the search field of the panel's menu.
	private void onDesktopTap(int x, int y)
	{
		if (textField == null || !textField.contains(x, y) || inputManager == null ||
		    inputManager.isKeyboardShown() || hasPhysicalKeyboard())
			return;
		inputManager.toggleKeyboard();
		keyboardForTextFocus = true;
		if (!textFieldPans)
			return;
		textCaret = new android.graphics.Rect(textField);
		caretIsField = true;
		scrollToTextCaret();
	}

	// Tells the desktop how much of it, from its top, the keyboard leaves in view, in desktop
	// pixels, or 0 with no keyboard open: it fits the panel's menu above the keyboard.
	private void reportKeyboardRoom()
	{
		if (textFocus == null || sessionView == null || inputManager == null || keyboardClosing)
			return;
		float zoom = sessionView.getZoom();
		int room = (inputManager.isKeyboardShown() && zoom > 0 && screen_height > 0)
		               ? (int)(screen_height / zoom)
		               : 0;
		if (room == keyboardRoom)
			return;
		keyboardRoom = room;
		textFocus.send("keyboard " + room);
	}

	private boolean hasPhysicalKeyboard()
	{
		Configuration c = getResources().getConfiguration();
		return c.keyboard == Configuration.KEYBOARD_QWERTY &&
		    c.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO;
	}

	// The desktop can be moved up and down while a keyboard covers part of it, to get at what
	// is behind the keyboard. Not once the desktop has fitted the window in front above the
	// keyboard: all of the window is in view then, and moving the desktop would only push
	// part of it off the screen. The desktop goes back in place.
	private void applyVerticalPan()
	{
		if (scrollView != null)
			scrollView.setVerticalPanAllowed(keyboardCovers && !windowFitted);
	}

	// Scrolls the session so the desktop's text cursor is above the keyboard, with a margin.
	private void scrollToTextCaret()
	{
		if (textCaret == null || scrollView == null || sessionView == null || windowFitted)
			return;
		if (inputManager != null && !inputManager.isKeyboardShown())
		{
			textCaret = null;
			return;
		}
		// up and down only: the desktop never moves sideways (ScrollView2D)
		float zoom = sessionView.getZoom();
		int margin = (int)(24 * getResources().getDisplayMetrics().density);
		int top = (int)(textCaret.top * zoom), bottom = (int)(textCaret.bottom * zoom);
		int height = scrollView.getHeight() - scrollView.getPaddingTop() - scrollView.getPaddingBottom();
		// as little of the desktop's top as can be: the cursor just above the keyboard, or at
		// the top of the view when it is taller than the view
		int y = bottom + margin - height;
		if (top - margin < y)
			y = top - margin;
		scrollView.scrollTo(0, Math.max(0, y));
	}

	@RequiresApi(Build.VERSION_CODES.S)
	private static int cornerRadius(WindowInsets insets, int position)
	{
		RoundedCorner corner = insets.getRoundedCorner(position);
		return (corner != null) ? corner.getRadius() : 0;
	}

	private void processIntent(Intent intent)
	{
		// get either session instance or create one from a bookmark/uri
		Bundle bundle = intent.getExtras();
		Uri openUri = intent.getData();
		if (openUri != null)
		{
			// Launched from URI, e.g:
			// freerdp://user@ip:port/connect?sound=&rfx=&p=password&clipboard=%2b&themes=-
			connect(openUri);
		}
		else if (bundle != null && bundle.containsKey(PARAM_INSTANCE))
		{
			int inst = bundle.getInt(PARAM_INSTANCE);
			session = GlobalApp.getSession(inst);
			bitmap = session.getSurface().getBitmap();
			bindSession();
		}
		else if (bundle != null && bundle.containsKey(PARAM_BOOKMARK))
		{
			BookmarkBase bookmark = bundle.getParcelable(PARAM_BOOKMARK);
			if (bookmark != null)
				connect(bookmark);
			else
				closeSessionActivity(RESULT_CANCELED);
		}
		else
		{
			// no session found - exit
			closeSessionActivity(RESULT_CANCELED);
		}
	}

	private void connect(BookmarkBase bookmark)
	{
		session = GlobalApp.createSession(bookmark, getApplicationContext());

		BookmarkBase.ScreenSettings screenSettings =
		    session.getBookmark().getActiveScreenSettings();
		Log.v(TAG, "Screen Resolution: " + screenSettings.getResolutionString());
		if (screenSettings.isAutomatic())
		{
			// Instead of enforcing obsolete ratios based on screen categories,
			// directly map to actual device metrics without arbitrary multi-scaling.
			screenSettings.setHeight(screen_height);
			screenSettings.setWidth(screen_width);
		}
		if (screenSettings.isFitScreen())
		{
			screenSettings.setHeight(screen_height);
			screenSettings.setWidth(screen_width);
		}

		// RECORD_AUDIO / CAMERA: only if the matching redirect is enabled.
		java.util.ArrayList<String> needed = new java.util.ArrayList<>();
		if (bookmark.getAdvancedSettings().getRedirectMicrophone() &&
		    ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
		        PackageManager.PERMISSION_GRANTED)
			needed.add(Manifest.permission.RECORD_AUDIO);
		if (bookmark.getAdvancedSettings().getRedirectCamera() &&
		    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
		        PackageManager.PERMISSION_GRANTED)
			needed.add(Manifest.permission.CAMERA);

		if (!needed.isEmpty())
		{
			pendingConnectBookmark = bookmark;
			ActivityCompat.requestPermissions(this, needed.toArray(new String[0]),
			                                  REQUEST_MEDIA_PERMISSIONS);
			return;
		}

		connectWithTitle(bookmark.getLabel());
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
	                                       @NonNull int[] grantResults)
	{
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == REQUEST_MEDIA_PERMISSIONS && pendingConnectBookmark != null)
		{
			BookmarkBase bookmark = pendingConnectBookmark;
			pendingConnectBookmark = null;
			connectWithTitle(bookmark.getLabel());
		}
	}

	private void connect(Uri openUri)
	{
		session = GlobalApp.createSession(openUri, getApplicationContext());

		connectWithTitle(openUri.getAuthority());
	}

	static class ConnectThread extends Thread
	{
		private final SessionState runnableSession;
		private final Context context;

		public ConnectThread(@NonNull Context context, @NonNull SessionState session)
		{
			this.context = context;
			runnableSession = session;
		}

		public void run()
		{
			runnableSession.connect(context.getApplicationContext());
		}
	}

	private ConnectThread connectThread = null;

	private void connectWithTitle(String title)
	{
		session.setUIEventListener(this);

		registerSessionListener(session.getInstance());

		connectThread = new ConnectThread(getApplicationContext(), session);
		connectThread.start();
	}

	// binds the current session to the activity by wiring it up with the
	// sessionView and updating all internal objects accordingly
	private void bindSession()
	{
		Log.v(TAG, "bindSession called");
		session.setUIEventListener(this);
		sessionView.onSurfaceChange(session);
		scrollView.requestLayout();

		Bitmap surface = session.getSurface() != null ? session.getSurface().getBitmap() : null;
		inputManager.attachSession(session.getInstance(), surface);
		inputManager.setScreenSize(screen_width, screen_height);
		hideSystemBars();
		View rootView = findViewById(R.id.session_root_view);
		if (rootView != null)
			ViewCompat.requestApplyInsets(rootView);
	}

	private void closeSessionActivity(int resultCode)
	{
		// Go back to home activity (and send intent data back to home)
		setResult(resultCode, getIntent());
		finish();
	}

	public void handleBackPressed()
	{
		// hide keyboards (if any visible) or send alt+f4 to the session
		if (inputManager != null)
		{
			if (inputManager.handleKeyboardBack())
				return;
			if (inputManager.handleBackAsAltF4())
				return;
		}
		if (System.currentTimeMillis() - backPressedTime < 2000)
		{
			connectCancelledByUser = true;
			LibFreeRDP.disconnect(session.getInstance());
		}
		else
		{
			backPressedTime = System.currentTimeMillis();
			Toast.makeText(this, R.string.session_double_back_to_exit, Toast.LENGTH_SHORT).show();
		}
	}

	@Override public boolean onKeyLongPress(int keyCode, KeyEvent event)
	{
		if (inputManager.onAndroidKeyLongPress(keyCode))
			return true;
		return super.onKeyLongPress(keyCode, event);
	}

	boolean handleKeyEvent(KeyEvent event)
	{
		return inputManager != null && inputManager.onAndroidKeyEvent(event);
	}

	// android keyboard input handling
	// We always use the unicode value to process input from the android
	// keyboard except if key modifiers
	// (like Win, Alt, Ctrl) are activated. In this case we will send the
	// virtual key code to allow key
	// combinations (like Win + E to open the explorer).
	// Android 5 turns the right button of a mouse into the Back key before
	// an app sees it (Android 6 and newer send the button itself). Such a
	// Back comes from the mouse, not from a key or the navigation bar.
	private static boolean isMouseRightButton(int keycode, KeyEvent event)
	{
		return Build.VERSION.SDK_INT < Build.VERSION_CODES.M && keycode == KeyEvent.KEYCODE_BACK &&
		    (event.getSource() & android.view.InputDevice.SOURCE_MOUSE) ==
		        android.view.InputDevice.SOURCE_MOUSE;
	}

	@Override public boolean onKeyDown(int keycode, KeyEvent event)
	{
		if (isMouseRightButton(keycode, event))
		{
			if (event.getRepeatCount() == 0 && sessionView != null)
				sessionView.mouseRightButton(true);
			return true;
		}
		if (keycode == KeyEvent.KEYCODE_BACK)
			return super.onKeyDown(keycode, event);
		return inputManager.onAndroidKeyEvent(event);
	}

	@Override public boolean onKeyUp(int keycode, KeyEvent event)
	{
		if (isMouseRightButton(keycode, event))
		{
			if (sessionView != null)
				sessionView.mouseRightButton(false);
			return true;
		}
		if (keycode == KeyEvent.KEYCODE_BACK)
			return super.onKeyUp(keycode, event);
		return inputManager.onAndroidKeyEvent(event);
	}

	// onKeyMultiple is called for input of some special characters like umlauts
	// and some symbol characters
	@Override public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event)
	{
		return inputManager.onAndroidKeyEvent(event);
	}

	// ****************************************************************************
	// KeyboardMapper.KeyProcessingListener — delegated to SessionInputManager

	// ****************************************************************************
	// LibFreeRDP UI event listener implementation
	@Override public void OnSettingsChanged(int width, int height, int bpp)
	{

		if (bpp > 16)
			bitmap = Bitmap.createBitmap(width, height, Config.ARGB_8888);
		else
			bitmap = Bitmap.createBitmap(width, height, Config.RGB_565);

		session.setSurface(new BitmapDrawable(getResources(), bitmap));

		if (inputManager != null)
			inputManager.setBitmap(bitmap);

		if (session.getBookmark() == null)
		{
			// Return immediately if we launch from URI
			return;
		}
		// check this settings and initial settings - if they are not equal the
		// server doesn't support our settings
		// FIXME: the additional check (settings.getWidth() != width + 1) is for
		// the RDVH bug fix to avoid accidental notifications
		// (refer to android_freerdp.c for more info on this problem)
		BookmarkBase.ScreenSettings settings = session.getBookmark().getActiveScreenSettings();
		if ((settings.getWidth() != width && settings.getWidth() != width + 1) ||
		    settings.getHeight() != height || settings.getColors() != bpp)
			uiHandler.sendMessage(Message.obtain(
			    null, DISPLAY_TOAST, getResources().getText(R.string.info_capabilities_changed)));
	}

	@Override public void OnGraphicsUpdate(int x, int y, int width, int height)
	{
		LibFreeRDP.updateGraphics(session.getInstance(), bitmap, x, y, width, height);

		sessionView.addInvalidRegion(new Rect(x, y, x + width, y + height));

		/*
		 * since sessionView can only be modified from the UI thread any
		 * modifications to it need to be scheduled
		 */

		uiHandler.sendEmptyMessage(REFRESH_SESSIONVIEW);
	}

	@Override public void OnReconnecting()
	{
		railManager.onSessionEnd();
		uiHandler.sendMessage(Message.obtain(null, DISPLAY_TOAST,
		                                     getResources().getText(R.string.info_reconnecting)));
	}

	@Override public void OnGraphicsResize(int width, int height, int bpp)
	{
		// replace bitmap
		if (bpp > 16)
			bitmap = Bitmap.createBitmap(width, height, Config.ARGB_8888);
		else
			bitmap = Bitmap.createBitmap(width, height, Config.RGB_565);
		session.setSurface(new BitmapDrawable(getResources(), bitmap));

		if (inputManager != null)
			inputManager.setBitmap(bitmap);

		/*
		 * since sessionView can only be modified from the UI thread any
		 * modifications to it need to be scheduled
		 */
		uiHandler.sendEmptyMessage(GRAPHICS_CHANGED);
	}

	@Override
	public boolean OnAuthenticate(StringBuilder username, StringBuilder domain,
	                              StringBuilder password)
	{
		return dialogs.promptCredentials(username, domain, password);
	}

	@Override
	public boolean OnGatewayAuthenticate(StringBuilder username, StringBuilder domain,
	                                     StringBuilder password)
	{
		return dialogs.promptCredentials(username, domain, password);
	}

	@Override
	public int OnVerifiyCertificateEx(String host, long port, String commonName, String subject,
	                                  String issuer, String fingerprint, long flags)
	{
		if (ApplicationSettingsActivity.getAcceptAllCertificates(this))
			return 0;
		return dialogs.verifyCertificate(host, port, subject, issuer, fingerprint, flags);
	}

	@Override
	public int OnVerifyChangedCertificateEx(String host, long port, String commonName,
	                                        String subject, String issuer, String fingerprint,
	                                        String oldSubject, String oldIssuer,
	                                        String oldFingerprint, long flags)
	{
		if (ApplicationSettingsActivity.getAcceptAllCertificates(this))
			return 0;
		return dialogs.verifyChangedCertificate(host, port, subject, issuer, fingerprint, flags);
	}

	@Override public boolean OnExperimentalFeature(int feature)
	{
		final String featureKey;
		final String displayName;
		switch (feature)
		{
			case LibFreeRDP.EXPERIMENTAL_REMOTEAPP:
				featureKey = "remoteapp";
				displayName = getString(R.string.experimental_feature_remoteapp);
				break;
			case LibFreeRDP.EXPERIMENTAL_CAMERA:
				featureKey = "camera";
				displayName = getString(R.string.experimental_feature_camera);
				break;
			default:
				return true;
		}
		if (ApplicationSettingsActivity.isExperimentalEnabled(this, featureKey))
			return true;
		// suppress the generic failure toast; the dialog explains the abort
		connectCancelledByUser = true;
		dialogs.showExperimentalBlocked(displayName);
		return false;
	}

	@Override public void OnRemoteClipboardChanged(String data)
	{
		Log.v(TAG, "OnRemoteClipboardChanged: " + data);
		mClipboardManager.setClipboardData(data);
	}

	@Override public void OnRemoteClipboardImageChanged(byte[] data)
	{
		Log.v(TAG, "OnRemoteClipboardImageChanged: " + data.length + " bytes");
		mClipboardManager.setClipboardImage(data);
	}

	@Override public void OnPointerSet(int[] pixels, int width, int height, int hotX, int hotY)
	{
		Bundle data = new Bundle();
		data.putIntArray("pixels", pixels);
		data.putInt("width", width);
		data.putInt("height", height);
		data.putInt("hotX", hotX);
		data.putInt("hotY", hotY);
		Message msg = uiHandler.obtainMessage(POINTER_SET);
		msg.setData(data);
		uiHandler.sendMessage(msg);
	}

	@Override public void OnPointerSetNull()
	{
		uiHandler.sendEmptyMessage(POINTER_SET);
	}

	@Override public void OnPointerSetDefault()
	{
		sessionView.setDefaultCursor();
	}

	@Override public void OnRailWindowUpdate(long windowId, int width, int height, int[] pixels)
	{
		railManager.onWindowUpdate(windowId, width, height, pixels);
	}

	@Override public void OnRailWindowMove(long windowId, int x, int y, int w, int h)
	{
		railManager.onWindowMove(windowId, x, y, w, h);
	}

	@Override public void OnRailWindowHide(long windowId)
	{
		railManager.onWindowHide(windowId);
	}

	@Override public void OnRailWindowDestroy(long windowId)
	{
		railManager.onWindowDestroy(windowId);
	}

	@Override public void OnRailSessionEnd()
	{
		railManager.onSessionEnd();
	}

	@Override public void OnRailMonitoredDesktop(long[] windowIds, long activeWindowId)
	{
		railManager.onMonitoredDesktop(windowIds, activeWindowId);
	}

	// ****************************************************************************
	// SessionView.SessionViewListener and TouchPointerView.TouchPointerListener
	// — delegated to SessionInputManager

	@Override public boolean onGenericMotionEvent(MotionEvent e)
	{
		super.onGenericMotionEvent(e);
		return inputManager != null && inputManager.onGenericMotionEvent(e);
	}

	// ****************************************************************************
	// ClipboardManagerProxy.OnClipboardChangedListener
	@Override public void onClipboardChanged(String data)
	{
		Log.v(TAG, "onClipboardChanged: " + data);
		if (session != null)
			LibFreeRDP.sendClipboardData(session.getInstance(), data);
	}

	@Override public void onClipboardImageChanged(byte[] data, String mimeType)
	{
		if (session != null && data != null)
			LibFreeRDP.sendClipboardImageData(session.getInstance(), data, mimeType);
	}

	// Connection events of the session, on the main thread.
	private void registerSessionListener(long instance)
	{
		unregisterSessionListener();
		registeredInstance = instance;
		GlobalApp.registerSessionListener(instance, new GlobalApp.SessionEventListener() {
			@Override public void onConnectionSuccess()
			{
				if (session != null)
					onSessionConnected();
			}
			@Override public void onConnectionFailure()
			{
				if (session != null)
					onSessionFailed();
			}
			@Override public void onDisconnected()
			{
				if (session != null)
					onSessionDisconnected();
			}
		});
	}

	private void unregisterSessionListener()
	{
		if (registeredInstance != 0)
		{
			GlobalApp.unregisterSessionListener(registeredInstance);
			registeredInstance = 0;
		}
	}

	private void onSessionConnected()
	{
		Log.v(TAG, "onSessionConnected");

		if (connectCancelledByUser)
		{
			LibFreeRDP.disconnect(session.getInstance());
			closeSessionActivity(RESULT_CANCELED);
			return;
		}

		// bind session
		bindSession();

		if (ApplicationSettingsActivity.getKeepScreenOnWhenConnected(this))
		{
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			// A change of window flags resets the bars' behaviour on Android 11.
			hideSystemBars();
		}

		if (session.getBookmark() == null)
		{
			// Return immediately if we launch from URI
			return;
		}

	}

	private void onSessionFailed()
	{
		Log.v(TAG, "onSessionFailed");

		// cancel any pending input events
		if (inputManager != null)
			inputManager.cancelPendingEvents();

		// Trixie: no "Could not establish a connection" toast; the session
		// just closes.
		closeSessionActivity(RESULT_CANCELED);
	}

	private void onSessionDisconnected()
	{
		Log.v(TAG, "onSessionDisconnected");

		// cancel any pending input events
		if (inputManager != null)
			inputManager.cancelPendingEvents();

		if (ApplicationSettingsActivity.getKeepScreenOnWhenConnected(this))
		{
			getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}

		railManager.clear();

		session.setUIEventListener(null);
		closeSessionActivity(RESULT_OK);
	}
}
