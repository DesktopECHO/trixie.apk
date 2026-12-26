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
import android.os.SystemClock;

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
	// Trixie: the desktop's size as a percentage of the screen's, 25 to 100
	public static final String PARAM_DISPLAY_SCALE = "display_scale";
	// true: Home and Recents do nothing while the desktop is in front
	public static final String PARAM_FINGER_SCROLL = "finger_scroll";
	// Trixie: at a new login the toolbar's button keeps out of sight until the
	// desktop's panel is on the screen (the desktop says "panelshown"), at
	// most BUTTON_WAIT_MS from the client's start. The app finds out whether
	// it is a new login as the client opens, not before (nothing waits for
	// it): the button keeps out of sight until it is known (showButton).
	private static final long BUTTON_WAIT_MS = 10000;
	private static boolean buttonWaits;
	private static java.lang.ref.WeakReference<SessionActivity> awaitingButton;

	/** The app is about to open the client, and looks whether it is a new login. */
	public static void buttonWaits()
	{
		new Handler(Looper.getMainLooper()).post(() -> buttonWaits = true);
	}

	/** Not a new login, or the desktop's panel is on the screen: the button shows. */
	public static void showButton()
	{
		new Handler(Looper.getMainLooper()).post(() -> {
			buttonWaits = false;
			SessionActivity a = awaitingButton == null ? null : awaitingButton.get();
			awaitingButton = null;
			if (a != null && a.floatingToolbar != null)
				a.floatingToolbar.hideFor(0);
		});
	}
	private static final String TAG = "FreeRDP.SessionActivity";
	static volatile SessionActivity activeSession;
	// the desktop's notifications in Android's, while the desktop is behind
	private DesktopNotifications notifications;
	// Trixie: the session that is open, in front or not (Trixie Launcher's
	// Home), and a press of Home to open the desktop's menu with
	private static volatile SessionActivity openSession;
	private static boolean menuOnResume;

	/** Whether a desktop session is open, in front or behind another app. */
	public static boolean isOpen()
	{
		SessionActivity a = openSession;
		return a != null && !a.isFinishing();
	}

	/**
	 * The device is about to restart or power off (the Whisker menu's buttons, ExecService):
	 * the open session disconnects at once and its screen closes, before the container
	 * stops under it.
	 */
	public static void closeForPower()
	{
		new Handler(Looper.getMainLooper()).post(() -> {
			SessionActivity a = openSession;
			if (a == null || a.isFinishing())
				return;
			if (a.session != null)
				LibFreeRDP.disconnect(a.session.getInstance());
			a.closeSessionActivity(RESULT_CANCELED);
		});
	}

	/**
	 * Home was pressed while Trixie.apk is Android's home screen (Trixie
	 * Launcher): the desktop's menu opens, and an open one stays open, as soon
	 * as the desktop is in front again.
	 */
	public static void menuWhenShown()
	{
		new Handler(Looper.getMainLooper()).post(() -> {
			SessionActivity a = activeSession;
			if (a != null)
				a.showMenu();
			else
				menuOnResume = true;
		});
	}

	// Home opened the desktop (no session was open): its menu is asked for
	// once the session is there, as a key cannot be sent before then.
	private static volatile boolean menuWhenThere;

	/**
	 * Home is opening the desktop, with Trixie.apk Launcher: the desktop's
	 * menu opens once the session is connected and its panel is on the
	 * screen. The key only opens the menu, so a new desktop session's own
	 * first menu (trixie-text-focus) is not closed by it.
	 */
	public static void menuWhenOpened()
	{
		menuWhenThere = true;
	}

	/**
	 * Brings the open session back to the front, as it is, and opens
	 * the desktop's menu there (menuWhenShown). False when no session is open.
	 */
	public static boolean menuInFront(android.content.Context context)
	{
		SessionActivity a = openSession;
		if (a == null || a.isFinishing())
			return false;
		menuWhenThere = false;
		menuWhenShown();
		// Its own activity is started, not its task moved to the front: the
		// app's screen can be over the desktop in the same task, and stayed
		// there. The session's activity is there once (singleTask), so a
		// start takes off what is over it and shows it as it is. Before
		// Android 12, Home also stops every task from being moved to the front
		// for five seconds, but lets the app in front start an activity.
		context.startActivity(new Intent(context, SessionActivity.class)
		                          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
		                                    Intent.FLAG_ACTIVITY_NO_ANIMATION |
		                                    Intent.FLAG_ACTIVITY_NO_USER_ACTION));
		return true;
	}

	// Super+Space, which the panel takes for its menu (libtrixie-dialogs):
	// the Whisker menu opens, or closes if it is open.
	private void openMenu()
	{
		menuKey(false);
	}

	// Super+Shift+Space: the Whisker menu opens, and an open one stays open;
	// either way it shows its Favorites (the desktop's libtrixie-dialogs
	// takes the key). Android's Home sends it: Home always brings the menu.
	private void showMenu()
	{
		menuKey(true);
	}

	// Virtual-key codes, as sendKeyEvent takes: the left Windows key (an
	// extended key), the left Shift (VK_LSHIFT, 0xA0) and the space.
	private void menuKey(boolean shift)
	{
		if (session == null)
			return;
		long instance = session.getInstance();
		LibFreeRDP.sendKeyEvent(instance, 0x5B | 0x100, true);
		if (shift)
			LibFreeRDP.sendKeyEvent(instance, 0xA0, true);
		LibFreeRDP.sendKeyEvent(instance, 0x20, true);
		LibFreeRDP.sendKeyEvent(instance, 0x20, false);
		if (shift)
			LibFreeRDP.sendKeyEvent(instance, 0xA0, false);
		LibFreeRDP.sendKeyEvent(instance, 0x5B | 0x100, false);
	}
	private Bitmap bitmap;
	private SessionState session;
	private SessionView sessionView;
	// Trixie: the desktop's picture straight from the container, when it offers it
	private DirectDisplay directDisplay;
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
					applyDisplayZoom();
					scrollView.requestLayout();
					// a desktop of a new size: xrdp forgot that it was to send no picture
					applyDirectDisplay();
					// the views take the desktop's new size from this
					turnLaidOut = true;
					turnLaidOutAt = SystemClock.uptimeMillis();
					uncoverTurn();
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
	// the desktop's menu (Whisker) is open
	private boolean menuOpen = false;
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

	// Trixie: this device shows the status bar while the keyboard is open unless
	// the window is full screen. Such a window is not told the keyboard's
	// height: it is read off what the keyboard leaves in view (keyboardInView).
	private static boolean keyboardShowsStatusBar;
	// the system shows the status bar although it is to be hidden
	private boolean statusBarShown;

	// Kept, so that the bar is seen only the first time the keyboard opens.
	private static final String SHOWS_STATUS_BAR = "trixie.keyboard_brings_status_bar";
	private boolean suspected;

	// The status bar shows although it is to be hidden. Where it only came in
	// for a moment, as after a swipe from the screen's edge, hiding it again
	// works and the system says so. It is this device's way with the keyboard
	// only if, a moment later, the bar still shows and the keyboard is open.
	private void suspectKeyboardShowsStatusBar()
	{
		if (suspected || keyboardShowsStatusBar)
			return;
		suspected = true;
		getWindow().getDecorView().postDelayed(() -> {
			suspected = false;
			if (!statusBarShown || lastImeBottom <= 0 || keyboardShowsStatusBar)
				return;
			rememberKeyboardShowsStatusBar();
			hideSystemBars();
		}, 700);
	}

	private void rememberKeyboardShowsStatusBar()
	{
		keyboardShowsStatusBar = true;
		androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
		    .edit()
		    .putBoolean(SHOWS_STATUS_BAR, true)
		    .apply();
	}

	// A full screen window is not always laid out again as the keyboard opens
	// or closes, so its height is looked at now and then while the desktop is
	// in front; only on a device that needs the window full screen.
	private boolean watchingKeyboard;
	private final Runnable keyboardWatch = new Runnable() {
		@Override public void run()
		{
			if (!watchingKeyboard)
				return;
			View root = findViewById(R.id.session_root_view);
			if (keyboardShowsStatusBar && root != null && lastInsets != null &&
			    keyboardInView() != lastImeBottom)
				onWindowInsetsChanged(root, lastInsets);
			getWindow().getDecorView().postDelayed(this, 250);
		}
	};

	// How much of the window's foot the keyboard covers. The input method
	// service says how high the keyboard's window is (a call Android has
	// had since 5, though not among those it lists for apps); a full screen
	// window is told nothing itself until it is laid out for another reason.
	// Without that call, by what the keyboard leaves of the window in view.
	private java.lang.reflect.Method keyboardHeight;
	private boolean keyboardHeightSought;
	// the service has told a keyboard's height on this device: its 0 is taken as the keyboard
	// gone, though the insets last given still count it, as after the device turned with it open
	private boolean keyboardHeightTold;
	private int keyboardInView()
	{
		android.view.inputmethod.InputMethodManager manager =
		    (android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
		if (!keyboardHeightSought)
		{
			keyboardHeightSought = true;
			try
			{
				keyboardHeight = android.view.inputmethod.InputMethodManager.class.getMethod(
				    "getInputMethodWindowVisibleHeight");
			}
			catch (Exception e)
			{
				keyboardHeight = null;
			}
		}
		View decor = getWindow().getDecorView();
		android.graphics.Rect inView = new android.graphics.Rect();
		decor.getWindowVisibleDisplayFrame(inView);
		int height = decor.getHeight();
		int covered = height - inView.bottom;
		// less than that is the navigation bar
		if (height <= 0 || covered <= height / 6)
			covered = 0;
		if (keyboardHeight != null && manager != null)
		{
			try
			{
				int keyboard = (Integer)keyboardHeight.invoke(manager);
				if (keyboard <= 0)
					return 0;
				keyboardHeightTold = true;
				// the service's height ends at the navigation bar, the window's at the
				// foot of the screen
				int bar = lastInsets == null ? 0 :
				    lastInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
				return Math.max(covered, keyboard + bar);
			}
			catch (Exception e)
			{
				keyboardHeight = null;
			}
		}
		return covered;
	}

	void hideSystemBars()
	{
		boolean hideStatusBar = ApplicationSettingsActivity.getHideStatusBar(this);
		boolean hideNavBar = ApplicationSettingsActivity.getHideNavigationBar(this);

		// Trixie: the navigation bar stays hidden with the keyboard up too (a first swipe
		// shows it, the toolbar's keyboard button closes the keyboard). Android 7 shows it
		// with the keyboard anyway.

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
			if (hideStatusBar && keyboardShowsStatusBar)
				getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
			else
				getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
		}
	}

	@Override public void onCreate(Bundle savedInstanceState)
	{
		super.onCreate(savedInstanceState);
		openSession = this;

		keyboardShowsStatusBar =
		    androidx.preference.PreferenceManager.getDefaultSharedPreferences(this).getBoolean(
		        SHOWS_STATUS_BAR, false);
		hideSystemBars();
		// Before Android 11 some releases put the status bar back over the top
		// of the desktop for as long as the keyboard is open, whatever the
		// view asks for. Where that is seen, the window itself is made full
		// screen, which those releases do keep to (hideSystemBars).
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
		{
			final View decor = getWindow().getDecorView();
			decor.setOnSystemUiVisibilityChangeListener(visibility -> {
				statusBarShown = (visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0 &&
				                 ApplicationSettingsActivity.getHideStatusBar(this);
				if (!statusBarShown)
					return;
				decor.post(this::hideSystemBars);
				suspectKeyboardShowsStatusBar();
			});
		}

		this.setContentView(R.layout.session);
		// Trixie: as the device turns, the old screen fades into the turn's cover (black), and
		// the desktop fades in as the cover goes, instead of Android turning a picture of it.
		WindowManager.LayoutParams attributes = getWindow().getAttributes();
		attributes.rotationAnimation = WindowManager.LayoutParams.ROTATION_ANIMATION_CROSSFADE;
		getWindow().setAttributes(attributes);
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
		// Trixie: a full screen window (keyboardShowsStatusBar) hears of the keyboard by
		// being laid out again
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
			activityRootView.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
				if (keyboardShowsStatusBar && lastInsets != null &&
				    keyboardInView() != lastImeBottom)
					onWindowInsetsChanged(activityRootView, lastInsets);
			});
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
						    if (keyboardResizes && !(inputManager != null && inputManager.isPanelOpen()))
							    sizeDesktopForNoKeyboard();
						    // not when the bar's panel takes the keyboard's place, in the same room
						    if (keyboardRoom != 0 && textFocus != null &&
						        !(inputManager != null && inputManager.isPanelOpen()))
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
				    if (!keyboardCovers && screen_width > 0 && screen_height > 0)
				    {
					    fullHeightSeen = screen_height;
					    fullHeightWidth = screen_width;
				    }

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

		DirectView directView = findViewById(R.id.directView);
		directView.setSessionView(sessionView);
		directDisplay = new DirectDisplay(directView, shown -> applyDirectDisplay());
		directDisplay.setOnSized(() -> {
			turnDrawn = true;
			uncoverTurn();
		});
		turnCover = findViewById(R.id.turnCover);
		tricerasplash = findViewById(R.id.tricerasplash);
		// only with Trixie.apk Launcher
		if (!Tricerasplash.isWanted())
			tricerasplash.setVisibility(View.GONE);
		// the console's text, kept on the app's splash until now, is not on this one
		Tricerasplash.setConsoleShown(false);
		uiHandler.post(splashWatch);

		touchPointerView = findViewById(R.id.touchPointerView);

		floatingToolbar = new FloatingToolbar(this, new FloatingToolbar.Listener() {
			// Trixie: the desktop's panel fades out while the button is moved
			@Override public void onDrag()
			{
				if (textFocus != null)
					textFocus.sendOnce("dragging");
			}
			// Trixie: the desktop's panel goes where the button is
			@Override public void onPlace(String edge, float x, float y)
			{
				if (sessionView == null || textFocus == null)
					return;
				float zoom = sessionView.getZoom();
				if (zoom <= 0)
					return;
				// on the desktop where it shows with nothing moved for the keyboard: from
				// where the view that holds the desktop starts, not the desktop itself
				int[] view = new int[2], root = new int[2];
				scrollView.getLocationInWindow(view);
				findViewById(R.id.session_root_view).getLocationInWindow(root);
				view[0] += scrollView.getPaddingLeft();
				view[1] += scrollView.getPaddingTop();
				textFocus.sendButton("button " + edge + " " +
				                     Math.max(0, Math.round((x + root[0] - view[0]) / zoom)) + " " +
				                     Math.max(0, Math.round((y + root[1] - view[1]) / zoom)));
			}
			@Override public void onToggleKeyboard()
			{
				keyboardForTextFocus = false;
				if (inputManager != null)
					inputManager.toggleKeyboard();
			}
			@Override public void onMenu()
			{
				// Trixie: the toolbar's button opens the desktop's menu when tapped
				openMenu();
			}
		});
		if (savedInstanceState == null && buttonWaits)
		{
			awaitingButton = new java.lang.ref.WeakReference<>(this);
			floatingToolbar.hideFor(BUTTON_WAIT_MS);
		}

		ExtendedKeyboardView keyboard = findViewById(R.id.extended_keyboard);
		// its row of keys comes, goes and is laid out apart from the insets
		keyboard.getViewTreeObserver().addOnGlobalLayoutListener(this::liftToolbar);

		scrollView = findViewById(R.id.sessionScrollView);
		scrollView.setScrollViewListener(null);
		notifications = new DesktopNotifications(this);
		notifications.start();
		textFocus = new TextFocusListener(new TextFocusListener.Callback() {
			@Override public void onTextFocus(android.graphics.Rect caret)
			{
				onDesktopTextFocus(caret);
			}
			@Override public void onTextFocusLost()
			{
				onDesktopTextFocusLost();
			}
			@Override public void onFrontWindowNoText()
			{
				onDesktopFrontWindowNoText();
			}
			@Override public void onFrontWindowHadKeyboard()
			{
				onDesktopFrontWindowHadKeyboard();
			}
			@Override public void onTitleBar(int id, boolean titleBar, boolean holds)
			{
				if (sessionView != null)
					sessionView.onTitleBar(id, titleBar, holds);
			}
			@Override public void onPinch(int id, boolean touch, boolean held)
			{
				if (sessionView != null)
					sessionView.onPinch(id, touch, held);
			}
			@Override public void onBack(String action)
			{
				backOnDesktop(action);
			}
			@Override public void onInputKind(String kind)
			{
				if (sessionView != null)
					sessionView.setInputKind(kind);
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
			// the panel's height on the desktop, 0 until the desktop has said
			private int panel;
			// its menu button's width, of the desktop's pixels (0: the panel's height)
			private int panelButton, panelButtonLeft;
			@Override public void onTurned()
			{
				turnPlacedAt = SystemClock.uptimeMillis();
			}

			@Override public void onMenuComing()
			{
				if (!menuReady)
					menuComing = true;
			}
			@Override public void onMenuReady()
			{
				menuReady = true;
				menuComing = false;
			}
			@Override public void onPanelShown()
			{
				panelShown = true;
				if (awaitingButton != null && awaitingButton.get() == SessionActivity.this)
					showButton();
			}
			@Override public void onFrontAndroid(boolean android)
			{
				androidInFront = android;
				applyWindowFocusable();
			}
			@Override public void onFullscreen(boolean fullscreen)
			{
				if (floatingToolbar != null)
					floatingToolbar.setBare(fullscreen);
			}

			@Override public void onPanel(int height, int width, int left)
			{
				panel = height;
				panelButton = width;
				panelButtonLeft = left;
				if (floatingToolbar != null && sessionView != null)
				{
					floatingToolbar.setPanel(Math.round(panel * sessionView.getZoom()),
					                        Math.round(panelButton * sessionView.getZoom()),
					                        Math.round(panelButtonLeft * sessionView.getZoom()));
					// the desktop may not have heard where the button is
					floatingToolbar.reportPlace();
				}
			}
			@Override public void onMenu(android.graphics.Rect button, int icon)
			{
				// the menu stays where it opened: the desktop does not move under it
				boolean open = button != null;
				if (open != menuOpen)
				{
					menuOpen = open;
					applyWindowFocusable();
					applyVerticalPan();
					if (!open && scrollView != null)
						scrollView.post(SessionActivity.this::scrollToTextCaret);
				}
				if (floatingToolbar == null)
					return;
				// the desktop may be shown at another size since the panel's height came
				if (panel > 0 && sessionView != null)
					floatingToolbar.setPanel(Math.round(panel * sessionView.getZoom()),
					                        Math.round(panelButton * sessionView.getZoom()),
					                        Math.round(panelButtonLeft * sessionView.getZoom()));
				// The toolbar, the menu's button, keeps its place and its look: the
				// menu opens under the panel's row, where the button is.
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
		sessionView.setTextSink(new SessionView.TextSink() {
			@Override public void text(int codePoint)
			{
				inputManager.processUnicodeKey(codePoint);
			}
			@Override public void key(KeyEvent event)
			{
				inputManager.onAndroidKeyEvent(event);
			}
		});
		touchPointerView.setTouchPointerListener(inputManager);
		// No pinch-to-zoom of the desktop: it always fills the screen. Two
		// fingers zoom the program under them instead (Ctrl and the wheel),
		// and tap for a right-click; one finger scrolls.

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

	// Android 11 puts the bars' behaviour back to "any touch shows them" with
	// every change of the window's attributes, its flags among them
	// (applyWindowFocusable). The first touch after it then went to Android,
	// which showed the navigation bar with it, and not to the desktop. So it
	// is set again after each.
	@Override public void onWindowAttributesChanged(WindowManager.LayoutParams params)
	{
		super.onWindowAttributesChanged(params);
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || getWindow() == null ||
		    getWindow().peekDecorView() == null)
			return;
		if (ApplicationSettingsActivity.getHideStatusBar(this) ||
		    ApplicationSettingsActivity.getHideNavigationBar(this))
			WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView())
			    .setSystemBarsBehavior(
			        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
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
		directDisplay.start();
		if (session != null)
			LibFreeRDP.setForeground(session.getInstance(), true);
	}

	@Override protected void onRestart()
	{
		super.onRestart();
		Log.v(TAG, "Session.onRestart");
	}

	// A notification of the desktop was tapped (DesktopNotifications): the
	// window of the program that sent it comes to the front. The session
	// script hears it as it connects again: its connection is closed while
	// the desktop is paused, as it is for a moment even when it was in front.
	@Override protected void onNewIntent(Intent intent)
	{
		super.onNewIntent(intent);
		int id = intent.getIntExtra(DesktopNotifications.EXTRA_ID, -1);
		if (id >= 0 && textFocus != null)
			textFocus.sendWhenConnected("open " + id);
	}

	@Override protected void onResume()
	{
		super.onResume();
		Log.v(TAG, "Session.onResume");
		// "Lock screen" may have been ticked or unticked while the desktop was
		// behind the app's settings.
		boolean keepOn = ApplicationSettingsActivity.getKeepScreenOnWhenConnected(this);
		boolean keptOn = (getWindow().getAttributes().flags &
		                  WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
		if (keepOn != keptOn)
		{
			if (keepOn)
				getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			else
				getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
			// A change of window flags resets the bars' behaviour on Android 11.
			hideSystemBars();
		}
		watchingKeyboard = true;
		getWindow().getDecorView().postDelayed(keyboardWatch, 250);
		activeSession = this;
		openSession = this;
		if (menuOnResume)
		{
			menuOnResume = false;
			showMenu();
		}
		sessionView.setTitleBarAsker(new SessionView.TitleBarAsker() {
			@Override public void ask(int id, int x, int y)
			{
				if (textFocus != null)
					textFocus.askTitleBar(id, x, y);
			}
			@Override public boolean askPinch(int id, int x, int y)
			{
				return textFocus != null && textFocus.askPinch(id, x, y);
			}
			@Override public boolean askFinger(int id, int x, int y)
			{
				return textFocus != null && textFocus.askFinger(id, x, y);
			}
			@Override public void touch(String line)
			{
				if (textFocus != null)
					textFocus.sendOnce("touch " + line);
				if (inputManager != null)
					inputManager.noteTouch(line);
			}
			@Override public void lift()
			{
				if (textFocus != null)
					textFocus.sendOnce("lift");
			}
		});
		textFocus.start();
		// Android's quick settings and notifications stay off the desktop
		BarGuard.set(this, true, ApplicationSettingsActivity.getHideNavigationBar(this));
	}

	@Override protected void onPause()
	{
		super.onPause();
		Log.v(TAG, "Session.onPause");
		watchingKeyboard = false;
		getWindow().getDecorView().removeCallbacks(keyboardWatch);
		BarGuard.set(this, false, false);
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
		directDisplay.stop();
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
		if (openSession == this)
			openSession = null;
		if (notifications != null)
			notifications.stop();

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
		final int old_width_dp = config_width_dp;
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
			int old_width = Math.round(old_width_dp * getResources().getDisplayMetrics().density);
			// a turn of the device: another width. A change of the height alone (a
			// split screen, a bar of the system's) shows nothing worth covering.
			final boolean turned = Math.abs(old_width - resize_to_width) > resize_to_width / 7;
			if (turned)
				coverTurn();
			// The layout at the new size can come before this does (on a Fire HD 8, in one
			// start of three or so): no later layout differs from it then, and the desktop
			// kept its size. Known by a view that has the new configuration's width when the
			// old one's was another.
			if (Math.abs(screen_width - resize_to_width) <= resize_to_width / 7 && turned)
			{
				Log.i(TAG, "the session view had its new size before the configuration came");
				resize_from_width = resize_from_height = 0;
				sendPendingResize();
			}
			scrollView.requestLayout();
			scrollView.postDelayed(() -> {
				if (wait == resize_wait)
					resize_from_width = -1;
			}, 5000);
		}
	}

	// Trixie: from a turn of the device until the desktop has settled at its new size, the
	// desktop is covered: Android fades the old screen into the cover (black), and the cover
	// fades away over the settled desktop. Uncovered sooner, the desktop would show at its old
	// size in a corner of the turned screen, and then every step it takes to its new one: the
	// screen's size, the wallpaper, the panel, the windows. The cover goes once three things
	// have happened, and after four seconds without them: xrdp said the desktop has its new
	// size, from which the views take theirs (until then a picture of the new size is drawn
	// squeezed into a view of the old one); when the container sends the picture itself, the
	// first of the new size is on its surface; and the desktop has done. It says when its
	// windows are in their new places ("turned", from trixie-turn-windows), and has done when
	// its picture has not changed for a fifth of a second since, so that no window jumps
	// after the cover has gone. A desktop that does not say so has done when its picture has
	// not changed for half a second. Small changes, as a clock's, do not count.
	private static final int TURN_QUIET_MS = 500;
	// The desktop said its windows are placed ("turned"): what is left is their drawing.
	private static final int TURN_PLACED_QUIET_MS = 200;
	private static final int TURN_POLL_MS = 50;
	private static final int TURN_FADE_MS = 250;
	private static final int TURN_GIVE_UP_MS = 4000;
	private View turnCover;
	private boolean turnLaidOut;
	private boolean turnDrawn;
	// when both of the above were true (uptimeMillis), 0 before
	private long turnReadyAt;
	// when the cover came, and when the desktop had its new size, for the log
	private long turnCoveredAt;
	// when the desktop said its windows are placed, 0 before
	private long turnPlacedAt;
	private long turnLaidOutAt;
	// when xrdp's picture last changed: the container's own says so itself (DirectDisplay)
	private volatile long pictureChangedAt;

	// Trixie: the tricerasplash (session.xml) covers the session from its start until
	// SPLASH_AFTER_MS after the client has opened on the desktop, which is when xrdp's
	// first picture has come. A desktop that opens the session's first Whisker menu says
	// so ("menucoming"): the splash then stays until the menu is open and has stayed so,
	// or will not open ("menuready"), SPLASH_MENU_MOST_MS after the first picture at the
	// latest. A session that was running already (the activity made again) has its
	// picture, and shows at once.
	private static final long SPLASH_AFTER_MS = 1000, SPLASH_MENU_MOST_MS = 30000;
	// the desktop said its first menu is to come, and not yet that it is ready
	private boolean menuComing, menuReady;
	private boolean panelShown; // the desktop said its panel is on the screen
	private static final long SPLASH_FADE_MS = 250;
	private View tricerasplash;
	private volatile long splashPictureAt; // the first picture; 0 before it
	private boolean splashCoversButton;
	private final Runnable splashWatch = new Runnable() {
		@Override public void run()
		{
			if (tricerasplash == null || tricerasplash.getVisibility() != View.VISIBLE)
				return;
			// the client's own button stays under it
			if (!splashCoversButton && floatingToolbar != null)
			{
				splashCoversButton = true;
				floatingToolbar.setCovered(true, 0);
			}
			long now = SystemClock.uptimeMillis();
			long first = splashPictureAt;
			if (first == 0 && directShown)
				first = splashPictureAt = now;
			// Home opened this desktop: its menu, now that a key reaches it
			if (menuWhenThere && panelShown && first != 0)
			{
				menuWhenThere = false;
				showMenu();
			}
			if (first != 0 && now - first >= SPLASH_AFTER_MS &&
			    (!menuComing || now - first >= SPLASH_MENU_MOST_MS))
			{
				tricerasplash.animate().alpha(0f).setDuration(SPLASH_FADE_MS).withEndAction(
				    () -> tricerasplash.setVisibility(View.GONE));
				if (splashCoversButton && floatingToolbar != null)
					floatingToolbar.setCovered(false, SPLASH_FADE_MS);
				return;
			}
			uiHandler.postDelayed(this, 100);
		}
	};
	private final Runnable turnUncover = () ->
	{
		uiHandler.removeCallbacks(this.turnQuiet);
		if (turnCover.getVisibility() != View.VISIBLE)
			return;
		turnCover.animate().alpha(0f).setDuration(TURN_FADE_MS).withEndAction(
		    () -> turnCover.setVisibility(View.GONE));
		if (floatingToolbar != null)
			floatingToolbar.setCovered(false, TURN_FADE_MS);
	};
	private final Runnable turnGiveUp = () ->
	{
		Log.i(TAG, "the turn's cover goes without a settled desktop: size " + turnLaidOut +
		               ", picture " + turnDrawn);
		this.turnUncover.run();
	};
	private final Runnable turnQuiet = new Runnable() {
		@Override public void run()
		{
			long last = Math.max(Math.max(turnReadyAt, pictureChangedAt), turnPlacedAt);
			if (directDisplay != null)
				last = Math.max(last, directDisplay.lastFrameAt());
			int quiet = turnPlacedAt != 0 ? TURN_PLACED_QUIET_MS : TURN_QUIET_MS;
			long left = last + quiet - SystemClock.uptimeMillis();
			if (left > 0)
			{
				uiHandler.postDelayed(this, Math.min(left, TURN_POLL_MS));
				return;
			}
			uiHandler.removeCallbacks(turnGiveUp);
			long now = SystemClock.uptimeMillis();
			Log.i(TAG, "turn: size after " + (turnLaidOutAt - turnCoveredAt) + " ms, its picture " +
			               (turnReadyAt - turnCoveredAt) + ", windows " +
			               (turnPlacedAt != 0 ? turnPlacedAt - turnCoveredAt : -1) + ", still from " +
			               (last - turnCoveredAt) +
			               ", shown " + (now - turnCoveredAt));
			turnUncover.run();
		}
	};

	private void coverTurn()
	{
		uiHandler.removeCallbacks(turnGiveUp);
		uiHandler.removeCallbacks(turnQuiet);
		turnCover.animate().cancel();
		turnCover.setAlpha(1f);
		turnCover.setVisibility(View.VISIBLE);
		if (floatingToolbar != null)
			floatingToolbar.setCovered(true, 0);
		turnLaidOut = turnDrawn = false;
		turnReadyAt = turnPlacedAt = 0;
		turnCoveredAt = SystemClock.uptimeMillis();
		uiHandler.postDelayed(turnGiveUp, TURN_GIVE_UP_MS);
	}

	private void uncoverTurn()
	{
		if (turnCover == null || turnCover.getVisibility() != View.VISIBLE || turnReadyAt != 0)
			return;
		if (!turnLaidOut || (directDisplay != null && directDisplay.isConnected() && !turnDrawn))
			return;
		turnReadyAt = SystemClock.uptimeMillis();
		uiHandler.post(turnQuiet);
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
		sendDesktopSize(desktopWidth(screen_width),
		                desktopHeight(screen_width, heightWithoutKeyboard()), true);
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

	// Trixie: the status bar a swipe from the screen's top brings in goes
	// again REHIDE_STATUS_BAR_MS after the finger is lifted. A finger
	// dragging a window by its title bar, at the top of the desktop, is that
	// swipe, and the bar then stayed over the title bars, taking their
	// touches. Android brings it in by itself and
	// does not tell the app (the window's insets do not change), so the app
	// watches for the swipe as Android does: a finger going down on the
	// bar's strip and moving down by its height. Only the status bar: the
	// navigation bar is the way out.
	private static final long REHIDE_STATUS_BAR_MS = 1000;
	private float swipeFromTopY = -1;
	private boolean statusBarSwiped;

	@Override public boolean dispatchTouchEvent(MotionEvent event)
	{
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
			watchStatusBarSwipe(event);
		if (topFlick(event))
			return true;
		return super.dispatchTouchEvent(event);
	}

	// Trixie: a finger flicked down from the screen's very top line opens
	// Android's quick settings, and does not reach the desktop. Android
	// passes such a flick to the app while the status bar is hidden, and then
	// only brings the bar in. A maximized window's title bar runs along the
	// top too: a finger on it below that line moves the window. A finger that
	// goes down on the line (TOP_LINE_DP high) is held: moved down by the
	// status bar's height, it is the flick; lifted or moved otherwise first,
	// it was a tap or a drag on the desktop's top, and goes to the desktop as
	// it was.
	private static final int TOP_LINE_DP = 6;
	private final java.util.ArrayList<MotionEvent> topHeld = new java.util.ArrayList<>();
	private float topDownY = -1;
	private boolean topFlicked;

	private boolean topFlick(MotionEvent event)
	{
		switch (event.getActionMasked())
		{
			case MotionEvent.ACTION_DOWN:
			{
				releaseTopHeld(false);
				topFlicked = false;
				int strip = statusBarStrip();
				if (strip <= 0 ||
				    event.getRawY() >= TOP_LINE_DP * getResources().getDisplayMetrics().density ||
				    (event.getSource() & android.view.InputDevice.SOURCE_TOUCHSCREEN) !=
				        android.view.InputDevice.SOURCE_TOUCHSCREEN)
					return false;
				topDownY = event.getRawY();
				topHeld.add(MotionEvent.obtain(event));
				return true;
			}
			case MotionEvent.ACTION_MOVE:
				if (topFlicked)
					return true;
				if (topDownY < 0)
					return false;
				topHeld.add(MotionEvent.obtain(event));
				int strip = statusBarStrip();
				float dy = event.getRawY() - topDownY;
				if (event.getPointerCount() == 1 && dy > strip)
				{
					topFlicked = true;
					topDownY = -1;
					releaseTopHeld(false);
					expandQuickSettings();
					return true;
				}
				if (event.getPointerCount() > 1 || dy < -strip ||
				    Math.abs(event.getRawX() - topHeld.get(0).getRawX()) > strip)
					// not a flick down: the desktop's
					releaseTopHeld(true);
				return true;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				if (topFlicked)
				{
					topFlicked = false;
					return true;
				}
				if (topDownY < 0)
					return false;
				topHeld.add(MotionEvent.obtain(event));
				releaseTopHeld(true);
				return true;
			default:
				if (topFlicked)
					return true;
				if (topDownY < 0)
					return false;
				topHeld.add(MotionEvent.obtain(event));
				return true;
		}
	}

	// The held events go to the desktop (SEND), or are dropped.
	private void releaseTopHeld(boolean send)
	{
		topDownY = -1;
		java.util.ArrayList<MotionEvent> held = new java.util.ArrayList<>(topHeld);
		topHeld.clear();
		for (MotionEvent e : held)
		{
			if (send)
				super.dispatchTouchEvent(e);
			e.recycle();
		}
	}

	// the status bar's height, from the top of the screen
	private int statusBarStrip()
	{
		int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
		return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
	}

	private void expandQuickSettings()
	{
		try
		{
			Object bar = getSystemService("statusbar");
			java.lang.reflect.Method m;
			try
			{
				m = bar.getClass().getMethod("expandSettingsPanel");
			}
			catch (NoSuchMethodException e)
			{
				m = bar.getClass().getMethod("expandNotificationsPanel");
			}
			m.invoke(bar);
		}
		catch (Exception e)
		{
			Log.w(TAG, "quick settings: " + e);
		}
	}

	private void watchStatusBarSwipe(MotionEvent event)
	{
		View decor = getWindow().getDecorView();
		switch (event.getActionMasked())
		{
			case MotionEvent.ACTION_DOWN:
			{
				swipeFromTopY = -1;
				WindowInsets insets = decor.getRootWindowInsets();
				int bar = insets == null ? 0
				                         : insets.getInsetsIgnoringVisibility(
				                               WindowInsets.Type.statusBars()).top;
				if (ApplicationSettingsActivity.getHideStatusBar(this) && bar > 0 &&
				    event.getRawY() < bar)
					swipeFromTopY = event.getRawY();
				if (statusBarSwiped)
					decor.removeCallbacks(rehideStatusBar);
				break;
			}
			case MotionEvent.ACTION_MOVE:
			{
				WindowInsets insets = decor.getRootWindowInsets();
				int bar = insets == null ? 0
				                         : insets.getInsetsIgnoringVisibility(
				                               WindowInsets.Type.statusBars()).top;
				if (swipeFromTopY >= 0 && !statusBarSwiped && bar > 0 &&
				    event.getRawY() - swipeFromTopY > bar &&
				    (insets.isVisible(WindowInsets.Type.ime()) == false))
				{
					statusBarSwiped = true;
				}
				break;
			}
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				swipeFromTopY = -1;
				if (statusBarSwiped)
				{
					decor.removeCallbacks(rehideStatusBar);
					decor.postDelayed(rehideStatusBar, REHIDE_STATUS_BAR_MS);
				}
				break;
		}
	}

	private final Runnable rehideStatusBar = new Runnable() {
		@Override public void run()
		{
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !statusBarSwiped)
				return;
			View decor = getWindow().getDecorView();
			// the notifications pulled down over the desktop: once they are closed
			if (!hasWindowFocus())
			{
				decor.postDelayed(this, REHIDE_STATUS_BAR_MS);
				return;
			}
			statusBarSwiped = false;
			if (!ApplicationSettingsActivity.getHideStatusBar(SessionActivity.this))
				return;
			WindowInsetsControllerCompat controller =
			    WindowCompat.getInsetsController(getWindow(), decor);
			controller.setSystemBarsBehavior(
			    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
			// A bar a swipe brought in is shown for a moment while the app
			// still asks for it hidden, so asking again changes nothing:
			// asked for in view first, it is then hidden as asked.
			controller.show(WindowInsetsCompat.Type.statusBars());
			controller.hide(WindowInsetsCompat.Type.statusBars());
		}
	};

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
			// Trixie: never inside the bands left free for a display cutout: the root view
			// clips what is drawn there, so a button dragged to that edge was not seen
			floatingToolbar.setInsets(Math.max(navInsets.left, cutout.left),
			                          hideStatusBar ? cutout.top : insetsTop,
			                          Math.max(navInsets.right, cutout.right),
			                          Math.max(navInsets.bottom, cutout.bottom));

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
		lastInsets = windowInsets;
		if (imeBottom > 0 && statusBarShown)
			suspectKeyboardShowsStatusBar();
		if (keyboardShowsStatusBar && Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
		{
			int inView = keyboardInView();
			imeBottom = (inView == 0 && keyboardHeightTold && keyboardHeight != null)
			                ? 0 : Math.max(imeBottom, inView);
		}
		if (imeBottom > 0 && BarGuard.barPastEdge())
		{
			// The navigation bar is past the screen's edge (BarGuard), and the keyboard's
			// window reaches past it too, by the bar: the insets count that part. What the
			// keyboard leaves of the window in view does not.
			View decor = getWindow().getDecorView();
			android.graphics.Rect inView = new android.graphics.Rect();
			decor.getWindowVisibleDisplayFrame(inView);
			int covered = decor.getHeight() - inView.bottom;
			if (covered > 0 && covered < imeBottom)
				imeBottom = covered;
		}
		lastImeBottom = imeBottom;
		liftToolbar();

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

	// Trixie: the toolbar's button stays above Android's keyboard, and above the row of
	// keys this app puts over it.
	private int lastImeBottom = 0;
	private WindowInsetsCompat lastInsets;

	private void liftToolbar()
	{
		if (floatingToolbar == null)
			return;
		int covered = lastImeBottom;
		View row = findViewById(R.id.extended_keyboard);
		if (row != null && row.getVisibility() == View.VISIBLE && row.getHeight() > 0)
		{
			ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams)row.getLayoutParams();
			covered = Math.max(covered, lp.bottomMargin + row.getHeight());
		}
		floatingToolbar.setKeyboard(covered);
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

	// Another program's window came to the front, and it takes no text: the keyboard closes,
	// whatever opened it, as Android's does for an app that goes to the back.
	private void onDesktopFrontWindowNoText()
	{
		textCaret = null;
		caretIsField = false;
		textField = null;
		keyboardForTextFocus = false;
		if (inputManager != null && inputManager.isKeyboardShown())
			inputManager.hideKeyboards();
	}

	// A window came back to the front that had the keyboard open as it went to the back: the
	// keyboard opens again, as one opened by hand, which stays as the focus leaves text.
	private void onDesktopFrontWindowHadKeyboard()
	{
		if (inputManager == null || hasPhysicalKeyboard())
			return;
		keyboardForTextFocus = false;
		if (!inputManager.isKeyboardShown())
			inputManager.toggleKeyboard();
	}

	// An Android app's window is in front of the desktop: it is shown from a display of its
	// own, which has Android's focus while the app is used. Before Android 14 the displays
	// share one focus: a finger on this window took it from the app's display, the finger
	// passed on to the app took it back, and a button of the app that lost the focus while
	// pressed let go of its press, so taps were lost, the more the longer they lasted. So
	// this window takes no focus meanwhile, unless its keyboard is open: Android gives the
	// keyboard to a window that takes the focus only. From Android 14 on, the app's display
	// has a focus of its own.
	//
	// The keyboard the app asks for comes on this screen, over this window. Android 11 to 13
	// show it only once a window here may have the keyboard, and waited for one for good while
	// this one took no focus: the keyboard never came. FLAG_ALT_FOCUSABLE_IM says that this
	// window may, with no focus.
	//
	// That keyboard is the app's, and what is typed on it goes to the app: as the menu opens,
	// or another program comes to the front, this window takes the focus back, and the
	// keyboard goes with the app's.
	private boolean androidInFront;

	void applyWindowFocusable()
	{
		if (Build.VERSION.SDK_INT >= 34)
			return;
		final boolean keyboard = inputManager != null && inputManager.isKeyboardShown();
		final int flag = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
		                 (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
		                      ? WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
		                      : 0);
		final boolean wanted = androidInFront && !menuOpen && !keyboard;
		final boolean set = (getWindow().getAttributes().flags & flag) != 0;
		if (wanted == set)
			return;
		Log.i(TAG, "the window takes Android's focus: " + !wanted);
		if (wanted)
			getWindow().addFlags(flag);
		else
		{
			getWindow().clearFlags(flag);
			takeFocus();
		}
	}

	// Android's focus goes back to this screen only as it is touched, or as a task here is
	// brought to the front, which this one is already.
	private void takeFocus()
	{
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || activeSession != this || hasWindowFocus())
			return;
		android.app.ActivityManager manager =
		    (android.app.ActivityManager)getSystemService(Context.ACTIVITY_SERVICE);
		for (android.app.ActivityManager.AppTask task : manager.getAppTasks())
		{
			android.app.ActivityManager.RecentTaskInfo info = task.getTaskInfo();
			if (info != null && info.taskId == getTaskId())
				task.moveToFront();
		}
	}

	// A tap in the desktop's focused text field opens the keyboard, as a tap in a text field
	// does in Android: in a field the desktop opens it for by itself after it was closed, and
	// in one it does not open it for, such as the search field of the panel's menu.
	private void onDesktopTap(int x, int y)
	{
		// a field of Chromium's is told as it gets the focus, and the desktop opens
		// the keyboard for it only if it was tapped
		if (textFocus != null)
			textFocus.sendOnce("tap " + x + " " + y);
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
	// Trixie: the bar's panel and the system keyboard take each other's place, and the
	// window is laid out a few times meanwhile, the room it leaves wrong for a moment: the
	// desktop hears the room once they have, if it changed at all.
	private long keyboardRoomHeldUntil;
	private static final long KEYBOARD_SWAP_MS = 600;
	private final Runnable reportHeldRoom = this::reportKeyboardRoom;

	void holdKeyboardRoom()
	{
		keyboardRoomHeldUntil = android.os.SystemClock.uptimeMillis() + KEYBOARD_SWAP_MS;
		scrollView.removeCallbacks(reportHeldRoom);
		scrollView.postDelayed(reportHeldRoom, KEYBOARD_SWAP_MS);
	}

	private void reportKeyboardRoom()
	{
		if (textFocus == null || sessionView == null || inputManager == null || keyboardClosing ||
		    inputManager.isKeyboardComing())
			return;
		if (android.os.SystemClock.uptimeMillis() < keyboardRoomHeldUntil)
			return;
		if (keyboardResizes)
		{
			settleDesktopSize();
			return;
		}
		float zoom = sessionView.getZoom();
		int room = (inputManager.isKeyboardShown() && !inputManager.isKeyboardGoing() && zoom > 0 &&
		            screen_height > 0)
		               ? (int)(screen_height / zoom)
		               : 0;
		if (room == keyboardRoom)
			return;
		keyboardRoom = room;
		textFocus.send("keyboard " + room);
	}

	// Trixie, an experiment: the desktop itself ends at the keyboard. As the keyboard opens the
	// desktop is asked, once, for the size of the room the keyboard leaves, and as it closes,
	// once, for the whole screen's again: Android lays the window out for the keyboard's whole
	// height as the keyboard starts to slide in, and for none as it starts to slide away, so
	// the sizes in between, as it slides, are never asked for. The desktop is not told the
	// room above the keyboard then ("keyboard H"), which had it fit the window in front and
	// the panel's menu there instead: every window ends above the keyboard by itself.
	// On unless the system property debug.trixie.kbresize is 0, read as a session opens.
	private boolean keyboardResizes = keyboardResizesDesktop();
	// the desktop's size last asked for, in its own pixels: 0 before any was
	private int sizedWidth, sizedHeight;
	// the session view's height last seen with no keyboard over it, and its width then
	private int fullHeightSeen, fullHeightWidth;
	// Android's keyboard is on its way, the row of keys above it laid out already: the
	// desktop's size waits for both, this long at most (no keyboard comes while a real one
	// is plugged in)
	private static final long KEYBOARD_SIZE_WAIT_MS = 600;
	private long keyboardSizeBy;
	// from "send the picture again" to the new size, for the keyboard (sendDesktopSize)
	private static final long KEYBOARD_SIZE_AFTER_MS = 40;
	// a desktop lower than this is not asked for
	private static final int KEYBOARD_SIZE_LEAST = 200;

	private static boolean keyboardResizesDesktop()
	{
		try
		{
			Object value = Class.forName("android.os.SystemProperties")
			                   .getMethod("get", String.class, String.class)
			                   .invoke(null, "debug.trixie.kbresize", "1");
			return !"0".equals(value);
		}
		catch (Exception e)
		{
			return true;
		}
	}

	// The session view has been laid out, and no keyboard is on its way in or out: the desktop
	// is asked for the view's size, if it has another.
	private void settleDesktopSize()
	{
		boolean open = inputManager.isKeyboardShown() && !inputManager.isKeyboardGoing();
		// Android's keyboard is asked for and not there yet, or is there and the view has
		// not been laid out above it yet (Android 10 tells its height before that): the row
		// of keys alone is over the desktop, which is not sized for that
		if (open && !inputManager.isPanelOpen() &&
		    (lastImeBottom == 0 ? inputManager.isSoftInputActive() : roomBelowView() < lastImeBottom))
		{
			long now = SystemClock.uptimeMillis();
			if (keyboardSizeBy == 0)
			{
				keyboardSizeBy = now + KEYBOARD_SIZE_WAIT_MS;
				scrollView.postDelayed(reportHeldRoom, KEYBOARD_SIZE_WAIT_MS + 20);
			}
			if (now < keyboardSizeBy)
				return;
		}
		keyboardSizeBy = 0;
		sizeDesktopTo(open ? screen_height : heightWithoutKeyboard());
	}

	// How far above the window's foot the session view ends.
	private int roomBelowView()
	{
		View root = findViewById(R.id.session_root_view);
		if (root == null || scrollView == null)
			return 0;
		int[] rootAt = new int[2], viewAt = new int[2];
		root.getLocationInWindow(rootAt);
		scrollView.getLocationInWindow(viewAt);
		return rootAt[1] + root.getHeight() - viewAt[1] - scrollView.getHeight();
	}

	// xrdp takes one new size at a time, and drops one asked for while it changes to
	// another: the size the desktop has is looked at a while after one was asked for, and
	// the size asked for again if it is another, a few times at most.
	private static final long SIZE_CHECK_MS = 1500;
	private static final int SIZE_ASKS_MOST = 3;
	private int sizeAsks;
	private final Runnable checkDesktopSize = () -> {
		if (!keyboardResizes || session == null || bitmap == null || sizedWidth == 0 ||
		    resize_from_width >= 0)
			return;
		if (bitmap.getWidth() == sizedWidth && bitmap.getHeight() == sizedHeight)
		{
			sizeAsks = 0;
			return;
		}
		if (++sizeAsks > SIZE_ASKS_MOST)
			return;
		Log.i(TAG, "the desktop is " + bitmap.getWidth() + "x" + bitmap.getHeight() + ", asked for " +
		               sizedWidth + "x" + sizedHeight + " again");
		sendDesktopSize(sizedWidth, sizedHeight, false);
	};

	// The keyboard starts to slide away: the desktop is asked for the whole screen now, the
	// height the session view last had with no keyboard over it.
	private void sizeDesktopForNoKeyboard()
	{
		if (fullHeightSeen > 0 && fullHeightWidth == screen_width)
			sizeDesktopTo(fullHeightSeen);
	}

	// Asks for a desktop as high as VIEW_HEIGHT pixels of the session view, unless it was
	// asked for already, or the device has turned and the desktop's size for that is still to
	// be sent (sendPendingResize).
	private void sizeDesktopTo(int viewHeight)
	{
		if (session == null || session.getBookmark() == null || bitmap == null ||
		    screen_width <= 0 || viewHeight <= 0 || resize_from_width >= 0 ||
		    !session.getBookmark().getActiveScreenSettings().isFitScreen())
			return;
		int width = desktopWidth(screen_width);
		int height = desktopHeight(screen_width, viewHeight);
		if (height < KEYBOARD_SIZE_LEAST)
			return;
		if (sizedWidth == 0)
		{
			sizedWidth = bitmap.getWidth();
			sizedHeight = bitmap.getHeight();
		}
		if (width == sizedWidth && height == sizedHeight)
			return;
		Log.i(TAG, "the desktop ends at the keyboard: " + width + "x" + height);
		sizeAsks = 0;
		sendDesktopSize(width, height, false);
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
	// part of it off the screen. Nor while the desktop's menu is open: the menu is to stay
	// where it opened. The desktop goes back in place.
	private void applyVerticalPan()
	{
		if (scrollView != null)
			scrollView.setVerticalPanAllowed(keyboardCovers && !windowFitted && !menuOpen);
	}

	// Scrolls the session so the desktop's text cursor is above the keyboard, with a margin.
	private void scrollToTextCaret()
	{
		if (textCaret == null || scrollView == null || sessionView == null || windowFitted ||
		    menuOpen)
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

	// Trixie: the desktop can have fewer pixels than the screen (Display scale in the app's
	// settings): the container then draws less, and the picture is enlarged to the screen,
	// xrdp's by the session view's zoom and the container's own by the display hardware.
	// The desktop's width is the screen's times the scale; its height is what fills the
	// screen at the zoom that makes that width the screen's, rounded down, so the picture
	// is never higher than the screen and never scrolls.
	private float displayScale = 1.0f;

	private int desktopWidth(int width)
	{
		return displayScale >= 1.0f ? width : Math.max(1, Math.round(width * displayScale));
	}

	private int desktopHeight(int width, int height)
	{
		if (displayScale >= 1.0f || width <= 0)
			return height;
		return Math.max(1, (int)((long)height * desktopWidth(width) / width));
	}

	// The zoom at which the desktop the client has now fills the screen.
	private void applyDisplayZoom()
	{
		float zoom = 1.0f;
		if (displayScale < 1.0f && bitmap != null && bitmap.getWidth() > 0 && screen_width > 0)
			zoom = screen_width / (float)bitmap.getWidth();
		sessionView.setBaseZoom(zoom);
	}

	private void processIntent(Intent intent)
	{
		// get either session instance or create one from a bookmark/uri
		Bundle bundle = intent.getExtras();
		if (bundle != null)
		{
			int percent = bundle.getInt(PARAM_DISPLAY_SCALE, 100);
			displayScale = (percent >= 25 && percent < 100) ? percent / 100.0f : 1.0f;
			sessionView.setFingerScroll(bundle.getBoolean(PARAM_FINGER_SCROLL, false));
		}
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
			// it has its picture: no tricerasplash
			tricerasplash.setVisibility(View.GONE);
			bindSession();
			if (menuWhenThere)
			{
				menuWhenThere = false;
				showMenu();
			}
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
			screenSettings.setHeight(desktopHeight(screen_width, screen_height));
			screenSettings.setWidth(desktopWidth(screen_width));
		}
		// Trixie: the desktop hears the size it is to have
		if (textFocus != null)
			textFocus.sendSize(screenSettings.getWidth(), screenSettings.getHeight());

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

	// Trixie: while the container's own frames reach the screen, the session view draws
	// nothing over them and xrdp sends no picture; otherwise xrdp's picture is shown.
	private void applyDirectDisplay()
	{
		boolean shown = directDisplay != null && directDisplay.isShown();
		directShown = shown;
		sessionView.setDirect(shown);
		// "send it again" only after "send none": it makes xrdp send the whole screen
		if (session == null || session.getInstance() == 0 || (!shown && !pictureSuppressed))
			return;
		long now = SystemClock.uptimeMillis();
		if (shown && now < pictureWantedUntil)
		{
			// the desktop is changing size, which xrdp does only while it sends its picture
			uiHandler.removeCallbacks(directDisplayApply);
			uiHandler.postDelayed(directDisplayApply, pictureWantedUntil - now);
			return;
		}
		if (LibFreeRDP.sendSuppressOutput(session.getInstance(), !shown))
		{
			pictureSuppressed = shown;
			pictureSuppressedAt = now;
		}
	}
	private final Runnable directDisplayApply = this::applyDirectDisplay;
	private boolean pictureSuppressed = false;
	private volatile boolean directShown = false;
	private volatile long pictureSuppressedAt = 0;
	private volatile long pictureWantedUntil = 0;

	// Trixie: asks xrdp for a desktop of a new size. xrdp turns that down while it was told
	// to send no picture, so it is told to send it again first, and to stop once the desktop
	// has its new size.
	// TOLD: the desktop hears the size too ("size W H"), and takes another than it has for a
	// turn of the device; not for the size above the keyboard (keyboardResizes).
	private void sendDesktopSize(final int width, final int height, boolean told)
	{
		final long instance = session.getInstance();
		sizedWidth = width;
		sizedHeight = height;
		if (keyboardResizes)
		{
			uiHandler.removeCallbacks(checkDesktopSize);
			uiHandler.postDelayed(checkDesktopSize, SIZE_CHECK_MS);
		}
		if (told && textFocus != null)
			textFocus.sendSize(width, height);
		if (!pictureSuppressed)
		{
			LibFreeRDP.sendMonitorLayout(instance, width, height);
			return;
		}
		LibFreeRDP.sendSuppressOutput(instance, true);
		pictureSuppressed = false;
		pictureWantedUntil = SystemClock.uptimeMillis() + 3000;
		// xrdp reads the two in the order they were sent. For a turn of the device, which
		// the desktop is covered for, a while is left between them; for the keyboard next
		// to none, and the size is asked for again if xrdp did not take it (checkDesktopSize).
		uiHandler.postDelayed(() -> {
			if (session != null && session.getInstance() == instance)
				LibFreeRDP.sendMonitorLayout(instance, width, height);
		}, told ? 300 : KEYBOARD_SIZE_AFTER_MS);
		uiHandler.removeCallbacks(directDisplayApply);
		uiHandler.postDelayed(directDisplayApply, 3000);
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
		applyDirectDisplay();
		applyDisplayZoom();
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
		// Trixie: Back works on the desktop as in an app: the session's script
		// says what it is to do (backOnDesktop), and only where nothing is left
		// to go back from does Back leave the desktop, as it always did.
		if (session != null && textFocus != null && textFocus.askBack())
			return;
		leaveOnBack();
	}

	// Trixie: what the session's script answered for Back (trixie-text-focus):
	// it did it itself ("done"), Escape closes a menu or a dialog, the
	// keyboard's Browser Back key takes an Android app's window back (its
	// console passes it to the app as BACK), or there is nothing to go back
	// from ("home").
	private static final int VK_ESCAPE = 0x1B;
	private static final int VK_BROWSER_BACK = 0xA6 | 0x100;

	private void backOnDesktop(String action)
	{
		if (session == null)
			return;
		long instance = session.getInstance();
		switch (action)
		{
			case "esc":
				LibFreeRDP.sendKeyEvent(instance, VK_ESCAPE, true);
				LibFreeRDP.sendKeyEvent(instance, VK_ESCAPE, false);
				break;
			case "xback":
				LibFreeRDP.sendKeyEvent(instance, VK_BROWSER_BACK, true);
				LibFreeRDP.sendKeyEvent(instance, VK_BROWSER_BACK, false);
				break;
			case "home":
				leaveOnBack();
				break;
			default:
				break;
		}
	}

	private void leaveOnBack()
	{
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
		// Trixie: xrdp sends its picture although the container's own is on the screen. It
		// was asked to stop before the desktop's X server was connected to it, and so asked
		// nobody; it takes "send none" only after a "send it again". Once a second at most.
		if (directShown)
		{
			long now = SystemClock.uptimeMillis();
			if (now - pictureSuppressedAt > 1000 && now >= pictureWantedUntil)
			{
				pictureSuppressedAt = now;
				LibFreeRDP.sendSuppressOutput(session.getInstance(), true);
				LibFreeRDP.sendSuppressOutput(session.getInstance(), false);
			}
		}

		// a small change, as a clock's or a text cursor's, is not the desktop settling
		if (!directShown && (long)width * height * 100 >= (long)bitmap.getWidth() * bitmap.getHeight())
			pictureChangedAt = SystemClock.uptimeMillis();
		if (splashPictureAt == 0)
			splashPictureAt = SystemClock.uptimeMillis();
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
