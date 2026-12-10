/*
   Android Session Input Manager

   Copyright 2026 Ibrahim Sevinc <ibrahim.sevinc.mail@gmail.com>

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.NonNull;

import com.freerdp.freerdpcore.services.LibFreeRDP;
import com.freerdp.freerdpcore.utils.KeyboardMapper;
import com.freerdp.freerdpcore.utils.Mouse;

public class SessionInputManager
    implements SessionView.SessionViewListener, TouchPointerView.TouchPointerListener,
               KeyboardMapper.KeyProcessingListener, ExtendedKeyboardView.Listener
{
	private static final String TAG = "FreeRDP.SessionInputManager";

	private static final int MOVE_EVENT_THROTTLE_MS = 16;

	private static final int MSG_SEND_MOVE_EVENT = 1;

	private final Context context;
	private final KeyboardMapper keyboardMapper;
	private final ScrollView2D scrollView;
	private final SessionView sessionView;
	private final TouchPointerView touchPointerView;
	private final ExtendedKeyboardView keyboard;
	private final PinchZoomListener pinchZoomListener = new PinchZoomListener();

	// Native FreeRDP instance handle. 0 until attachSession() is called (i.e. before connect).
	private long instance = 0;
	private Bitmap bitmap;
	// Trixie: told of every left click a tap makes, in desktop coordinates
	public interface TapListener {
		void onDesktopTap(int x, int y);
	}
	private TapListener tapListener;
	private int leftDownX = -1, leftDownY = -1;

	public void setTapListener(TapListener listener)
	{
		tapListener = listener;
	}

	// A press and a release at one point make a tap; a drag ends elsewhere.
	private void noteLeftButton(int x, int y, boolean down)
	{
		if (down)
		{
			leftDownX = x;
			leftDownY = y;
			return;
		}
		boolean tap = x == leftDownX && y == leftDownY;
		leftDownX = leftDownY = -1;
		if (tap && tapListener != null)
			tapListener.onDesktopTap(x, y);
	}

	private int screenWidth;
	private int screenHeight;
	private long lastMoveSentTime = 0;
	// we asked the IME to show; the window has not necessarily animated it in yet
	private boolean softInputRequested = false;
	// the IME reported a non-zero inset, i.e. it really is on screen
	private boolean softInputVisible = false;
	// Trixie: the IME has gone and the key bar waits to see whether it goes too (imeGoneCheck)
	private boolean imeGoing = false;
	// Trixie: the bar's panel has closed for the IME, which is not on screen yet
	private boolean imeComing = false;

	private final Handler handler;

	public SessionInputManager(Context context, ScrollView2D scrollView, SessionView sessionView,
	                           TouchPointerView touchPointerView, ExtendedKeyboardView keyboard)
	{
		this.context = context;
		this.scrollView = scrollView;
		this.sessionView = sessionView;
		this.touchPointerView = touchPointerView;
		this.keyboard = keyboard;
		this.handler = new InputHandler();

		this.keyboardMapper = new KeyboardMapper();
		this.keyboardMapper.init(context);

		keyboard.setListener(this);
		sessionView.setKeyBar(keyboard);
	}

	// Binds this manager to a live FreeRDP session. Until called, all input events are dropped.
	public void attachSession(long instance, Bitmap surface)
	{
		this.instance = instance;
		this.bitmap = surface;
		this.lastMoveSentTime = 0;
		keyboardMapper.reset(this);
	}

	// Called when the session bitmap is created or replaced (OnSettingsChanged / OnGraphicsResize).
	public void setBitmap(Bitmap bitmap)
	{
		this.bitmap = bitmap;
	}

	// Returns a listener that can be wired into a ScaleGestureDetector for pinch-to-zoom.
	public ScaleGestureDetector.OnScaleGestureListener getPinchZoomListener()
	{
		return pinchZoomListener;
	}

	// Called once the screen dimensions are known (onGlobalLayout) and on bindSession.
	public void setScreenSize(int width, int height)
	{
		this.screenWidth = width;
		this.screenHeight = height;
	}

	// True while the key bar, and with it the system IME, is on screen.
	public boolean isKeyboardShown()
	{
		return keyboard.getVisibility() == View.VISIBLE;
	}

	// Trixie: the IME has gone, and the key bar is about to go with it unless its own panel
	// took the IME's place: the desktop counts no keyboard meanwhile, so that the windows
	// fitted above it do not shrink to the key bar for a moment and grow back.
	public boolean isKeyboardGoing()
	{
		return imeGoing && !keyboard.isExpanded();
	}

	// Trixie: the bar's panel has closed and the IME takes its place, which it has not yet:
	// the desktop keeps the room it had, as the IME takes the panel's room, so that the
	// windows fitted above the keyboard do not change size for a moment and back.
	public boolean isKeyboardComing()
	{
		return imeComing;
	}

	// Trixie: the key bar is on screen with its panel open, in the system keyboard's place
	public boolean isPanelOpen()
	{
		return keyboard.getVisibility() == View.VISIBLE && keyboard.isExpanded();
	}

	// Shows or hides the key bar together with the system IME.
	public void toggleKeyboard()
	{
		if (keyboard.getVisibility() == View.VISIBLE)
		{
			hideKeyboards();
		}
		else
		{
			keyboard.setExpanded(false, false);
			keyboard.setVisibility(View.VISIBLE);
			setSoftInputState(true);
		}
	}

	// Called from onPause and back-press handling.
	public void hideKeyboards()
	{
		keyboard.setExpanded(false, false);
		keyboard.setVisibility(View.GONE);
		setSoftInputState(false);
		keyboardMapper.clearlAllModifiers();
		// the IME dismiss animation may re-show the nav bar after the refresh above
		scrollView.post(this::refreshSystemBars);
	}

	// Returns true if the back press was consumed by the keyboard.
	public boolean handleKeyboardBack()
	{
		if (keyboard.getVisibility() != View.VISIBLE)
			return false;

		if (keyboard.isExpanded())
		{
			keyboard.setExpanded(false, false);
			// deliberately no IME here, so the next back press hides the bar as well
			refreshSystemBars();
			scrollView.requestApplyInsets();
			return true;
		}

		hideKeyboards();
		return true;
	}

	// True if the system soft keyboard (IME) is up or on its way up.
	public boolean isSoftInputActive()
	{
		return keyboard.getVisibility() == View.VISIBLE && (softInputRequested || softInputVisible);
	}

	// Fed from the window insets listener. The IME only counts as gone once it has been seen on
	// screen: the insets pass right after showSoftInput() still reports a zero inset.
	public void onImeVisibilityChanged(boolean visible)
	{
		if (visible == softInputVisible)
			return;
		softInputVisible = visible;
		scrollView.removeCallbacks(imeGoneCheck);
		imeGoing = false;
		if (visible && imeComing)
		{
			imeComing = false;
			relayout();
		}
		if (visible && keyboard.getVisibility() != View.VISIBLE && sessionView.hasFocus())
		{
			// Trixie: Android showed the IME again by itself, as it does once the device has
			// turned, after it was gone long enough for the key bar to go: the key bar comes
			// back with it, so the keyboard counts as open again and the desktop makes room.
			softInputRequested = true;
			keyboard.setVisibility(View.VISIBLE);
			scrollView.requestApplyInsets();
		}
		if (!visible)
		{
			// The IME went away (its own hide key, back, a rotation): the key bar goes with
			// it, unless the bar's own panel took the IME's place. Not at once: while the
			// IME comes up or the window is laid out again, it can be reported gone for a
			// moment.
			imeGoing = true;
			scrollView.postDelayed(imeGoneCheck, IME_GONE_DELAY_MS);
		}
		refreshSystemBars();
	}

	private static final long IME_GONE_DELAY_MS = 400;

	private void relayout()
	{
		scrollView.requestLayout();
	}
	private final Runnable imeGoneCheck = () -> {
		imeGoing = false;
		// the desktop hears the keyboard's room again: the key bar may stay, with its panel
		relayout();
		if (softInputVisible)
			return;
		softInputRequested = false;
		hideKeyBarWithoutIme();
		refreshSystemBars();
	};

	// Hides the key bar when it is on screen without the IME and without its own panel.
	private void hideKeyBarWithoutIme()
	{
		if (keyboard.getVisibility() != View.VISIBLE || keyboard.isExpanded() || softInputVisible)
			return;
		keyboard.setVisibility(View.GONE);
		keyboardMapper.clearlAllModifiers();
		scrollView.requestApplyInsets();
		if (context instanceof SessionActivity)
			((SessionActivity)context).applyWindowFocusable();
	}

	// Android may refuse to show the IME (shown only for a moment, or not at all): the key bar
	// does not stay on screen alone. Long enough for a slow device to bring the IME up.
	private static final long IME_SHOW_TIMEOUT_MS = 3000;
	private final Runnable imeShowCheck = () -> {
		if (imeComing)
		{
			imeComing = false;
			relayout();
		}
		if (softInputRequested && !softInputVisible)
		{
			softInputRequested = false;
			forgetImeShown();
			hideKeyBarWithoutIme();
			refreshSystemBars();
		}
	};

	// The keyboard was asked for and did not come: this window's record of it must not
	// stay "shown", or Android takes the next request for one already met (Android 11 and
	// newer, where the window keeps such a record).
	private void forgetImeShown()
	{
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
			return;
		android.view.WindowInsetsController controller = sessionView.getWindowInsetsController();
		if (controller != null)
			controller.hide(android.view.WindowInsets.Type.ime());
	}

	private void refreshSystemBars()
	{
		if (context instanceof SessionActivity)
			((SessionActivity)context).hideSystemBars();
	}

	private void setSoftInputState(boolean state)
	{
		final boolean wasVisible = softInputVisible;
		softInputRequested = state;
		// before the keyboard is asked for: the window takes the focus again, if it did not
		if (context instanceof SessionActivity)
			((SessionActivity)context).applyWindowFocusable();
		scrollView.removeCallbacks(imeGoneCheck);
		imeGoing = false;
		imeComing = false;
		if (!state)
			softInputVisible = false;
		InputMethodManager mgr =
		    (InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE);

		if (state)
		{
			sessionView.requestFocus();
			if (!imeAtOnce(true, wasVisible))
				mgr.showSoftInput(sessionView, InputMethodManager.SHOW_IMPLICIT);
			scrollView.removeCallbacks(imeShowCheck);
			scrollView.postDelayed(imeShowCheck, IME_SHOW_TIMEOUT_MS);
		}
		else if (!imeAtOnce(false, wasVisible))
		{
			mgr.hideSoftInputFromWindow(sessionView.getWindowToken(), 0);
		}
		refreshSystemBars();
		scrollView.requestApplyInsets();
	}

	// Trixie: the keyboard opens and closes at once, without sliding (Android 11 and newer):
	// the app takes over the keyboard's animation and ends it straight away. Should Android
	// refuse it, or not answer within IME_AT_ONCE_WAIT_MS, the keyboard is opened or closed as
	// before: a take-over Android leaves unanswered (as one asked to close a keyboard that had
	// gone already) holds back every later one, and the keyboard would open no more. A keyboard
	// that is not on the screen is closed as before. False before Android 11.
	private static final long IME_AT_ONCE_WAIT_MS = 300;

	private boolean imeAtOnce(boolean show, boolean visible)
	{
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
			return false;
		if (!show && !visible)
			return false;
		android.view.WindowInsetsController controller = sessionView.getWindowInsetsController();
		if (controller == null)
			return false;
		final android.os.CancellationSignal cancel = new android.os.CancellationSignal();
		// answered by Android, or given up on: the keyboard is opened or closed once
		final boolean[] settled = { false };
		final Runnable asBefore = () -> {
			if (softInputRequested != show)
				return;
			InputMethodManager mgr =
			    (InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE);
			if (show)
				mgr.showSoftInput(sessionView, InputMethodManager.SHOW_IMPLICIT);
			else
				mgr.hideSoftInputFromWindow(sessionView.getWindowToken(), 0);
		};
		final Runnable unanswered = () -> {
			if (settled[0])
				return;
			settled[0] = true;
			cancel.cancel();
			asBefore.run();
		};
		controller.controlWindowInsetsAnimation(
		    android.view.WindowInsets.Type.ime(), 0, null, cancel,
		    new android.view.WindowInsetsAnimationControlListener() {
			    @Override
			    public void onReady(@NonNull android.view.WindowInsetsAnimationController animation,
			                        int types)
			    {
				    scrollView.removeCallbacks(unanswered);
				    if (settled[0])
					    return;
				    settled[0] = true;
				    animation.finish(show);
				    // Android answers a take-over at once, without asking the keyboard to
				    // come, when this window's own record says the keyboard is shown
				    // already. That record can be wrong (seen on Android 11: shown in the
				    // window's record, with no keyboard on the screen), and then no
				    // keyboard came however often it was asked for. So the keyboard is
				    // asked for as well, which changes nothing when it is coming or there.
				    if (show && softInputRequested && !softInputVisible)
					    asBefore.run();
			    }

			    @Override
			    public void onFinished(@NonNull android.view.WindowInsetsAnimationController animation)
			    {
			    }

			    @Override
			    public void onCancelled(android.view.WindowInsetsAnimationController animation)
			    {
				    scrollView.removeCallbacks(unanswered);
				    // not taken over (as when the keyboard is already moving): as before
				    if (settled[0] || animation != null)
					    return;
				    settled[0] = true;
				    asBefore.run();
			    }
		    });
		scrollView.postDelayed(unanswered, IME_AT_ONCE_WAIT_MS);
		return true;
	}

	// Cancels any pending delayed-move events; called on connection failure / disconnect.
	public void cancelPendingEvents()
	{
		handler.removeMessages(MSG_SEND_MOVE_EVENT);
	}

	// Forwards a physical-mouse scroll event (e.g. external mouse wheel) into the session.
	public boolean onGenericMotionEvent(MotionEvent e)
	{
		if (instance == 0)
			return false;
		if (e.getAction() != MotionEvent.ACTION_SCROLL)
			return false;

		final float vScroll = e.getAxisValue(MotionEvent.AXIS_VSCROLL);
		final float hScroll = e.getAxisValue(MotionEvent.AXIS_HSCROLL);
		if (vScroll != 0)
			onSessionViewScroll(vScroll > 0);
		if (hScroll != 0)
			onSessionViewHScroll(hScroll > 0);
		return true;
	}

	// Forwards an Android hardware-keyboard event into the session.
	public boolean onAndroidKeyEvent(KeyEvent event)
	{
		if (instance == 0)
			return false;
		// Read on every key, so a change in the settings applies without reconnecting.
		keyboardMapper.setPhysicalKeyboardDeviceLayout(
		    ApplicationSettingsActivity.getPhysicalKeyboardDeviceLayout(context));
		return keyboardMapper.processAndroidKeyEvent(event);
	}

	// Handles a long-press on the BACK key by disconnecting the active session.
	// Returns true if the event was consumed.
	public boolean onAndroidKeyLongPress(int keyCode)
	{
		if (instance == 0)
			return false;
		if (keyCode == KeyEvent.KEYCODE_BACK)
		{
			LibFreeRDP.disconnect(instance);
			return true;
		}
		return false;
	}

	// If the "use back as Alt+F4" preference is enabled, sends Alt+F4 and returns true.
	public boolean handleBackAsAltF4()
	{
		if (instance == 0)
			return false;
		if (!ApplicationSettingsActivity.getUseBackAsAltf4(context))
			return false;
		keyboardMapper.sendAltF4();
		return true;
	}

	// Toggles touch-pointer overlay visibility (driven by the menu).
	public void toggleTouchPointer()
	{
		// Trixie: no room is made beyond the desktop for the pointer, which reaches every
		// edge by itself (TouchPointerView), so the desktop never moves for it.
		if (touchPointerView.getVisibility() == View.VISIBLE)
			touchPointerView.setVisibility(View.INVISIBLE);
		else
			touchPointerView.setVisibility(View.VISIBLE);
	}

	// ****************************************************************************
	// Private helpers

	private void sendDelayedMoveEvent(int x, int y)
	{
		final long now = SystemClock.uptimeMillis();
		final long elapsed = now - lastMoveSentTime;

		cancelDelayedMoveEvent();
		if (elapsed >= MOVE_EVENT_THROTTLE_MS)
		{
			lastMoveSentTime = now;
			LibFreeRDP.sendCursorEvent(instance, x, y, Mouse.getMoveEvent());
		}
		else
		{
			final long delay = MOVE_EVENT_THROTTLE_MS - elapsed;
			handler.sendMessageDelayed(Message.obtain(null, MSG_SEND_MOVE_EVENT, x, y), delay);
		}
	}

	private void cancelDelayedMoveEvent()
	{
		handler.removeMessages(MSG_SEND_MOVE_EVENT);
	}

	// Trixie: a position on the desktop, kept inside it. Android keeps sending a touch's moves to
	// the view it started on after the finger leaves it, as into the strip at the top of the
	// screen: a negative position then reached the desktop as a very large one (RDP's are
	// unsigned), and X put the pointer at the far edge, so a window dragged to the top of the
	// screen ended at its bottom.
	private int insideX(int x)
	{
		return Math.max(0, bitmap != null ? Math.min(x, bitmap.getWidth() - 1) : x);
	}

	private int insideY(int y)
	{
		return Math.max(0, bitmap != null ? Math.min(y, bitmap.getHeight() - 1) : y);
	}

	private Point mapScreenCoordToSessionCoord(int x, int y)
	{
		View container = scrollView.getChildCount() > 0 ? scrollView.getChildAt(0) : sessionView;
		int mappedX = (int)((float)(x - container.getLeft() + scrollView.getScrollX()) /
		                    sessionView.getZoom());
		int mappedY = (int)((float)(y - container.getTop() + scrollView.getScrollY()) /
		                    sessionView.getZoom());
		if (bitmap != null)
		{
			if (mappedX < 0)
				mappedX = 0;
			if (mappedY < 0)
				mappedY = 0;
			if (mappedX > bitmap.getWidth() - 1)
				mappedX = bitmap.getWidth() - 1;
			if (mappedY > bitmap.getHeight() - 1)
				mappedY = bitmap.getHeight() - 1;
		}
		return new Point(mappedX, mappedY);
	}

	// ****************************************************************************
	// SessionView.SessionViewListener

	@Override public void onSessionViewBeginTouch()
	{
		scrollView.setScrollEnabled(false);
	}

	@Override public void onSessionViewEndTouch()
	{
		scrollView.setScrollEnabled(true);
	}

	// Where each finger sent to the desktop as a touch last was, and how
	// many are down.
	private final int[][] touchAt = new int[10][2];
	private final boolean[] touchDown = new boolean[10];

	/** A finger went to the desktop as a touch ("d ID X Y", "m ID X Y" or
	 *  "u ID"). X moves its pointer with a touch, which the desktop's mouse
	 *  does not learn: it leaves out a move to where it last put the pointer
	 *  itself, so a press there after a touch landed where the touch ended
	 *  (a window's title bar, dragged twice from one place, did not move the
	 *  second time). As the last finger lifts, the mouse is moved to where
	 *  it was, which is where the pointer is. */
	public void noteTouch(String line)
	{
		String[] word = line.split(" ");
		int id;
		try
		{
			id = Integer.parseInt(word[1]);
			if (id < 0 || id >= touchDown.length)
				return;
			if (word.length == 4)
			{
				touchAt[id][0] = Integer.parseInt(word[2]);
				touchAt[id][1] = Integer.parseInt(word[3]);
				touchDown[id] = true;
				return;
			}
		}
		catch (RuntimeException e)
		{
			return;
		}
		touchDown[id] = false;
		for (boolean down : touchDown)
			if (down)
				return;
		if (instance != 0)
			LibFreeRDP.sendCursorEvent(instance, insideX(touchAt[id][0]), insideY(touchAt[id][1]),
			                           Mouse.getMoveEvent());
	}

	@Override public void onSessionViewLeftTouch(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		cancelDelayedMoveEvent();
		x = insideX(x);
		y = insideY(y);
		LibFreeRDP.sendCursorEvent(instance, x, y, Mouse.getLeftButtonEvent(context, down));
		noteLeftButton(x, y, down);
	}

	@Override public void onSessionViewMiddleTouch(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		cancelDelayedMoveEvent();
		LibFreeRDP.sendCursorEvent(instance, insideX(x), insideY(y), Mouse.getMiddleButtonEvent(down));
	}

	@Override public void onSessionViewRightTouch(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		cancelDelayedMoveEvent();
		LibFreeRDP.sendCursorEvent(instance, insideX(x), insideY(y),
		                           Mouse.getRightButtonEvent(context, down));
	}

	@Override public void onSessionViewMove(int x, int y)
	{
		if (instance == 0)
			return;
		sendDelayedMoveEvent(insideX(x), insideY(y));
	}

	@Override public void onSessionViewMouseMove(int x, int y)
	{
		if (instance == 0)
			return;
		pointerX = insideX(x);
		pointerY = insideY(y);
		LibFreeRDP.sendCursorEvent(instance, pointerX, pointerY, Mouse.getMoveEvent());
	}

	// Where onSessionViewMouseMove put the pointer last, and whether a pinch
	// holds Ctrl.
	private int pointerX, pointerY;
	private boolean zoomCtrl;
	private static final int VK_LCONTROL = 0xA2;

	@Override public void onSessionViewZoom(int amount)
	{
		if (instance == 0)
			return;
		if (!zoomCtrl)
		{
			zoomCtrl = true;
			LibFreeRDP.sendKeyEvent(instance, VK_LCONTROL, true);
		}
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getZoomEvent(amount));
	}

	@Override public void onSessionViewZoomEnd()
	{
		if (!zoomCtrl)
			return;
		zoomCtrl = false;
		if (instance == 0)
			return;
		LibFreeRDP.sendKeyEvent(instance, VK_LCONTROL, false);
		// The pointer moves a pixel and back: the window under it learns that
		// Ctrl is up even without the keyboard's focus, as X tells a window
		// the keys held with each move. The console lifts an Android app's
		// two fingers then.
		int nudgeX = pointerX > 0 ? pointerX - 1 : pointerX + 1;
		LibFreeRDP.sendCursorEvent(instance, nudgeX, pointerY, Mouse.getMoveEvent());
		LibFreeRDP.sendCursorEvent(instance, pointerX, pointerY, Mouse.getMoveEvent());
	}

	@Override public void onSessionViewScroll(boolean down)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getScrollEvent(context, down));
	}

	@Override public void onSessionViewScrollAmount(int amount)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getScrollEvent(context, amount));
	}

	@Override public void onSessionViewHScroll(boolean right)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getHScrollEvent(context, right));
	}

	@Override public void onSessionViewHScrollAmount(int amount)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getHScrollEvent(context, amount));
	}

	// ****************************************************************************
	// TouchPointerView.TouchPointerListener

	@Override public void onTouchPointerClose()
	{
		touchPointerView.setVisibility(View.INVISIBLE);
		sessionView.setTouchPointerPadding(0, 0);
	}

	@Override public void onTouchPointerLeftClick(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		Point p = mapScreenCoordToSessionCoord(x, y);
		LibFreeRDP.sendCursorEvent(instance, p.x, p.y, Mouse.getLeftButtonEvent(context, down));
		noteLeftButton(p.x, p.y, down);
	}

	@Override public void onTouchPointerRightClick(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		Point p = mapScreenCoordToSessionCoord(x, y);
		LibFreeRDP.sendCursorEvent(instance, p.x, p.y, Mouse.getRightButtonEvent(context, down));
	}

	@Override public void onTouchPointerMiddleClick(int x, int y, boolean down)
	{
		if (instance == 0)
			return;
		Point p = mapScreenCoordToSessionCoord(x, y);
		LibFreeRDP.sendCursorEvent(instance, p.x, p.y, Mouse.getMiddleButtonEvent(down));
	}

	@Override public void onTouchPointerMove(int x, int y)
	{
		if (instance == 0)
			return;
		Point p = mapScreenCoordToSessionCoord(x, y);
		LibFreeRDP.sendCursorEvent(instance, p.x, p.y, Mouse.getMoveEvent());
	}

	@Override public void onTouchPointerMoveEnd()
	{
	}

	@Override public void onTouchPointerScroll(int amount)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getScrollEvent(context, amount));
	}

	@Override public void onTouchPointerHScroll(int amount)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendCursorEvent(instance, 0, 0, Mouse.getHScrollEvent(context, amount));
	}

	@Override public void onTouchPointerToggleKeyboard()
	{
		toggleKeyboard();
	}

	@Override public void onTouchPointerResetScrollZoom()
	{
		sessionView.setZoom(sessionView.getBaseZoom());
		scrollView.scrollTo(0, 0);
	}

	// ****************************************************************************
	// KeyboardMapper.KeyProcessingListener

	@Override public void processVirtualKey(int virtualKeyCode, boolean down)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendKeyEvent(instance, virtualKeyCode, down);
	}

	@Override public void processUnicodeKey(int unicodeKey)
	{
		if (instance == 0)
			return;
		if (LibFreeRDP.isUnicodeInputSupported(instance))
		{
			LibFreeRDP.sendUnicodeKeyEvent(instance, unicodeKey, true);
			LibFreeRDP.sendUnicodeKeyEvent(instance, unicodeKey, false);
		}
		else
			keyboardMapper.processUnicodeFallback(unicodeKey);
	}

	@Override public boolean isUnicodeInputSupported()
	{
		return instance != 0 && LibFreeRDP.isUnicodeInputSupported(instance);
	}

	@Override public void processKeyAsUnicode(int virtualKeyCode, int unicodeKey, int modmask)
	{
		if (instance == 0)
			return;
		LibFreeRDP.sendKeyAsUnicodeEvent(instance, virtualKeyCode, unicodeKey, modmask, true);
		LibFreeRDP.sendKeyAsUnicodeEvent(instance, virtualKeyCode, unicodeKey, modmask, false);
	}

	@Override public void switchKeyboard(int keyboardType)
	{
		switch (keyboardType)
		{
			case KeyboardMapper.KEYBOARD_TYPE_FUNCTIONKEYS:
				keyboard.selectPage(ExtendedKeyboardView.PAGE_SPECIAL);
				break;

			case KeyboardMapper.KEYBOARD_TYPE_NUMPAD:
				keyboard.selectPage(ExtendedKeyboardView.PAGE_NUM);
				break;

			default:
				break;
		}
	}

	@Override public void modifiersChanged()
	{
		keyboard.refreshModifiers();
	}

	// ****************************************************************************
	// ExtendedKeyboardView.Listener

	@Override public void onKey(int keycode)
	{
		keyboardMapper.processCustomKeyEvent(keycode);
	}

	@Override public void onKeyLock(int keycode)
	{
		keyboardMapper.processCustomKeyLock(keycode);
	}

	@Override public int getModifierState(int keycode)
	{
		return keyboardMapper.getModifierState(keycode);
	}

	@Override public void onExpandedChanged(boolean expanded)
	{
		// the expanded panel replaces the system IME; collapsing brings it back
		if (context instanceof SessionActivity)
			((SessionActivity)context).holdKeyboardRoom();
		setSoftInputState(!expanded);
		imeComing = !expanded && !softInputVisible;
	}

	// ****************************************************************************
	// Internal delayed-event handler

	private class InputHandler extends Handler
	{
		InputHandler()
		{
			super(Looper.getMainLooper());
		}

		@Override public void handleMessage(Message msg)
		{
			switch (msg.what)
			{
				case MSG_SEND_MOVE_EVENT:
					if (instance == 0)
						break;
					lastMoveSentTime = SystemClock.uptimeMillis();
					LibFreeRDP.sendCursorEvent(instance, msg.arg1, msg.arg2, Mouse.getMoveEvent());
					break;

			}
		}
	}

	// ****************************************************************************
	// Pinch-to-zoom listener (wired into SessionView's ScaleGestureDetector)

	private class PinchZoomListener extends ScaleGestureDetector.SimpleOnScaleGestureListener
	{
		private float scaleFactor = 1.0f;

		@Override public boolean onScaleBegin(ScaleGestureDetector detector)
		{
			scrollView.setScrollEnabled(false);
			return true;
		}

		@Override public boolean onScale(ScaleGestureDetector detector)
		{
			// calc scale factor
			scaleFactor *= detector.getScaleFactor();
			scaleFactor = Math.max(SessionView.MIN_SCALE_FACTOR,
			                       Math.min(scaleFactor, SessionView.MAX_SCALE_FACTOR));
			sessionView.setZoom(scaleFactor);

			if (!sessionView.isAtMinZoom() && !sessionView.isAtMaxZoom())
			{
				// transform scroll origin to the new zoom space
				float transOriginX = scrollView.getScrollX() * detector.getScaleFactor();
				float transOriginY = scrollView.getScrollY() * detector.getScaleFactor();

				// transform center point to the zoomed space
				float transCenterX =
				    (scrollView.getScrollX() + detector.getFocusX()) * detector.getScaleFactor();
				float transCenterY =
				    (scrollView.getScrollY() + detector.getFocusY()) * detector.getScaleFactor();

				// scroll by the difference between the distance of the
				// transformed center/origin point and their old distance
				// (focusX/Y)
				scrollView.scrollBy((int)((transCenterX - transOriginX) - detector.getFocusX()),
				                    (int)((transCenterY - transOriginY) - detector.getFocusY()));
			}

			return true;
		}

		@Override public void onScaleEnd(ScaleGestureDetector de)
		{
			scrollView.setScrollEnabled(true);
		}
	}
}
