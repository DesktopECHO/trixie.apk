/*
   Android Session view

   Copyright 2013 Thincast Technologies GmbH, Author: Martin Fleisz

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.Log;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

import androidx.annotation.NonNull;
import androidx.core.view.ViewConfigurationCompat;

import com.freerdp.freerdpcore.application.SessionState;
import com.freerdp.freerdpcore.utils.DoubleGestureDetector;
import com.freerdp.freerdpcore.utils.GestureDetector;
import com.freerdp.freerdpcore.utils.Mouse;

import java.util.Stack;

public class SessionView extends View
{
	public static final float MAX_SCALE_FACTOR = 3.0f;
	public static final float MIN_SCALE_FACTOR = 0.75f;
	private static final String TAG = "SessionView";
	private static final float SCALE_FACTOR_DELTA = 0.0001f;
	// How far two fingers move, in dp, for one step of the wheel (3 lines in
	// most programs): about 6 mm on any screen, so the page moves a little
	// faster than the fingers. The wheel turns as the fingers move, in tenths
	// of a step, the smallest the server (xorgxrdp) takes: programs that
	// scroll smoothly (GTK, Chromium, Qt) then do.
	private static final float TOUCH_SCROLL_DP = 40.0f;
	private static final int TOUCH_SCROLL_UNIT = Mouse.WHEEL_DELTA / 12;
	private float touchScrollDelta;
	private int width;
	private int height;
	private BitmapDrawable surface;
	private Stack<Rect> invalidRegions;
	private int touchPointerPaddingWidth = 0;
	private int touchPointerPaddingHeight = 0;
	private SessionViewListener sessionViewListener = null;
	private OnZoomChangedListener zoomChangedListener = null;
	private boolean railMode = false;
	private boolean direct = false;
	// helpers for scaling gesture handling
	private float scaleFactor = 1.0f;
	private Matrix scaleMatrix;
	private Matrix invScaleMatrix;
	private RectF invalidRegionF;
	private GestureDetector gestureDetector;
	private SessionState currentSession;

	// Pixels of touchpad travel per wheel notch, and leftover between events.
	private float notchPxX = 1.0f;
	private float notchPxY = 1.0f;
	private float touchpadScrollX = 0;
	private float touchpadScrollY = 0;

	private int[] cursorPixels = null;
	private int cursorWidth = 0;
	private int cursorHeight = 0;
	private int cursorHotX = 0;
	private int cursorHotY = 0;

	// private static final String TAG = "FreeRDP.SessionView";
	private DoubleGestureDetector doubleGestureDetector;
	public SessionView(Context context)
	{
		super(context);
		initSessionView(context);
	}

	public SessionView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		initSessionView(context);
	}

	public SessionView(Context context, AttributeSet attrs, int defStyle)
	{
		super(context, attrs, defStyle);
		initSessionView(context);
	}

	private void initSessionView(Context context)
	{
		touchScrollDelta = TOUCH_SCROLL_DP * context.getResources().getDisplayMetrics().density;
		// Ensure the view is focusable so the soft keyboard can attach to it (required for API 30+)
		setFocusable(true);
		setFocusableInTouchMode(true);
		// Trixie: a key of a physical keyboard takes Android out of touch mode, and
		// Android then draws a pale veil over the view that has the focus: the whole
		// desktop looked washed out from the first key on.
		if (android.os.Build.VERSION.SDK_INT >= 26)
			setDefaultFocusHighlightEnabled(false);

		invalidRegions = new Stack<>();
		gestureListener = new SessionGestureListener(ViewConfiguration.get(context).getScaledTouchSlop());
		gestureDetector = new GestureDetector(context, gestureListener, null, true);
		// Trixie: a long press right-clicks 400 ms after the finger went down (the
		// detector's 100 ms tap wait and this). At 200 ms a finger that rested a moment
		// before dragging a title bar right-clicked it instead, and the drag did nothing.
		gestureDetector.setLongPressTimeout(300);
		ViewConfiguration vc = ViewConfiguration.get(context);
		notchPxX =
		    Math.max(1.0f, ViewConfigurationCompat.getScaledHorizontalScrollFactor(vc, context));
		notchPxY =
		    Math.max(1.0f, ViewConfigurationCompat.getScaledVerticalScrollFactor(vc, context));
		doubleGestureDetector =
		    new DoubleGestureDetector(context, null, new SessionDoubleGestureListener());

		scaleFactor = 1.0f;
		scaleMatrix = new Matrix();
		invScaleMatrix = new Matrix();
		invalidRegionF = new RectF();
	}

	/* External Mouse Hover */
	@Override public boolean onHoverEvent(MotionEvent event)
	{
		if (event.getAction() == MotionEvent.ACTION_HOVER_MOVE)
		{
			// Handle hover move event
			float x = event.getX();
			float y = event.getY();
			// Perform actions based on the hover position (x, y)
			MotionEvent mappedEvent = mapTouchEvent(event);
			lastMouseX = (int)mappedEvent.getX();
			lastMouseY = (int)mappedEvent.getY();
			sessionViewListener.onSessionViewMouseMove(lastMouseX, lastMouseY);
			mappedEvent.recycle();
		}
		// Return true to indicate that you've handled the event
		return true;
	}

	public void setScaleGestureDetector(ScaleGestureDetector scaleGestureDetector)
	{
		doubleGestureDetector.setScaleGestureDetector(scaleGestureDetector);
	}

	public void setSessionViewListener(SessionViewListener sessionViewListener)
	{
		this.sessionViewListener = sessionViewListener;
	}

	public void addInvalidRegion(Rect invalidRegion)
	{
		// correctly transform invalid region depending on current scaling
		invalidRegionF.set(invalidRegion);
		scaleMatrix.mapRect(invalidRegionF);
		invalidRegionF.roundOut(invalidRegion);

		invalidRegions.add(invalidRegion);
	}

	public void invalidateRegion()
	{
		invalidate(invalidRegions.pop());
	}

	public void onSurfaceChange(SessionState session)
	{
		surface = session.getSurface();
		Bitmap bitmap = surface.getBitmap();
		width = bitmap.getWidth();
		height = bitmap.getHeight();
		surface.setBounds(0, 0, width, height);

		setMinimumWidth(width);
		setMinimumHeight(height);

		requestLayout();
		currentSession = session;
	}

	public float getZoom()
	{
		return scaleFactor;
	}

	public void setRailMode(boolean rail)
	{
		if (railMode == rail)
			return;
		railMode = rail;
		invalidate();
	}

	public interface OnZoomChangedListener
	{
		void onZoomChanged(float zoom);
	}

	public void setOnZoomChangedListener(OnZoomChangedListener l)
	{
		zoomChangedListener = l;
	}

	// Trixie: the zoom at which the desktop fills the screen: 1, or more for a desktop of
	// fewer pixels than the screen has (Display scale). "Not zoomed in" is this zoom.
	private float baseZoom = 1.0f;

	public float getBaseZoom()
	{
		return baseZoom;
	}

	public void setBaseZoom(float factor)
	{
		if (factor == baseZoom && factor == scaleFactor)
			return;
		baseZoom = factor;
		setZoom(factor);
	}

	public void setZoom(float factor)
	{
		scaleFactor = factor;
		scaleMatrix.setScale(scaleFactor, scaleFactor);
		invScaleMatrix.setScale(1.0f / scaleFactor, 1.0f / scaleFactor);

		if (cursorPixels != null)
			applyScaledCursor();

		if (zoomChangedListener != null)
			zoomChangedListener.onZoomChanged(scaleFactor);

		requestLayout();
	}

	public boolean isAtMaxZoom()
	{
		return (scaleFactor > (MAX_SCALE_FACTOR - SCALE_FACTOR_DELTA));
	}

	public boolean isAtMinZoom()
	{
		return (scaleFactor < (MIN_SCALE_FACTOR + SCALE_FACTOR_DELTA));
	}

	public boolean zoomIn(float factor)
	{
		boolean res = true;
		scaleFactor += factor;
		if (scaleFactor > (MAX_SCALE_FACTOR - SCALE_FACTOR_DELTA))
		{
			scaleFactor = MAX_SCALE_FACTOR;
			res = false;
		}
		setZoom(scaleFactor);
		return res;
	}

	public boolean zoomOut(float factor)
	{
		boolean res = true;
		scaleFactor -= factor;
		if (scaleFactor < (MIN_SCALE_FACTOR + SCALE_FACTOR_DELTA))
		{
			scaleFactor = MIN_SCALE_FACTOR;
			res = false;
		}
		setZoom(scaleFactor);
		return res;
	}

	public void setTouchPointerPadding(int width, int height)
	{
		touchPointerPaddingWidth = width;
		touchPointerPaddingHeight = height;
		requestLayout();
	}

	public int getTouchPointerPaddingWidth()
	{
		return touchPointerPaddingWidth;
	}

	public int getTouchPointerPaddingHeight()
	{
		return touchPointerPaddingHeight;
	}

	@Override public void onMeasure(int widthMeasureSpec, int heightMeasureSpec)
	{
		Log.v(TAG, width + "x" + height);
		this.setMeasuredDimension((int)(width * scaleFactor) + touchPointerPaddingWidth,
		                          (int)(height * scaleFactor) + touchPointerPaddingHeight);
	}

	// Trixie: the desktop's size on the screen, without the touch pointer's room
	int getScaledWidth()
	{
		return (int)(width * scaleFactor);
	}

	int getScaledHeight()
	{
		return (int)(height * scaleFactor);
	}

	// Trixie: the desktop is drawn on the surface under this view (DirectDisplay),
	// and this view draws nothing over it
	public void setDirect(boolean direct)
	{
		if (this.direct == direct)
			return;
		this.direct = direct;
		invalidate();
	}

	@Override public void onDraw(@NonNull Canvas canvas)
	{
		super.onDraw(canvas);

		if (direct && !railMode)
			return;

		canvas.save();
		canvas.concat(scaleMatrix);
		canvas.drawColor(Color.BLACK);
		if (!railMode && surface != null)
		{
			surface.draw(canvas);
		}
		canvas.restore();
	}

	// perform mapping on the touch event's coordinates according to the current scaling
	private MotionEvent mapTouchEvent(MotionEvent event)
	{
		MotionEvent mappedEvent = MotionEvent.obtain(event);
		float[] coordinates = { mappedEvent.getX(), mappedEvent.getY() };
		invScaleMatrix.mapPoints(coordinates);
		mappedEvent.setLocation(coordinates[0], coordinates[1]);
		return mappedEvent;
	}

	// perform mapping on the double touch event's coordinates according to the current scaling
	private MotionEvent mapDoubleTouchEvent(MotionEvent event)
	{
		MotionEvent mappedEvent = MotionEvent.obtain(event);
		float[] coordinates = { (mappedEvent.getX(0) + mappedEvent.getX(1)) / 2,
			                    (mappedEvent.getY(0) + mappedEvent.getY(1)) / 2 };
		invScaleMatrix.mapPoints(coordinates);
		mappedEvent.setLocation(coordinates[0], coordinates[1]);
		return mappedEvent;
	}

	// The mouse button that went down as a touch (Android 5), 0 for none.
	private int mouseButtonHeld = 0;

	// Where the mouse pointer was last, on the desktop.
	private int lastMouseX = 0;
	private int lastMouseY = 0;

	// The right button of a mouse going down or up, where the pointer is.
	// For Android 5, which gives an app that button as the Back key, with
	// no place (SessionActivity).
	public void mouseRightButton(boolean down)
	{
		mouseButton(MotionEvent.BUTTON_SECONDARY, lastMouseX, lastMouseY, down);
	}

	// One button of a mouse going down or up at a place on the desktop.
	private void mouseButton(int button, int x, int y, boolean down)
	{
		switch (button)
		{
			case MotionEvent.BUTTON_PRIMARY:
				if (down)
					sessionViewListener.onSessionViewBeginTouch();
				sessionViewListener.onSessionViewLeftTouch(x, y, down);
				if (!down)
					sessionViewListener.onSessionViewEndTouch();
				break;
			case MotionEvent.BUTTON_SECONDARY:
				if (down)
					sessionViewListener.onSessionViewBeginTouch();
				sessionViewListener.onSessionViewRightTouch(x, y, down);
				break;
			case MotionEvent.BUTTON_TERTIARY:
				sessionViewListener.onSessionViewMiddleTouch(x, y, down);
				break;
			default:
				break;
		}
	}

	@Override public boolean onTouchEvent(MotionEvent event)
	{
		// Physical mouse events: bypass gesture detector entirely.
		// Buttons are handled in onGenericMotionEvent; hover moves in onHoverEvent.
		// Only ACTION_MOVE with a button held (drag) needs handling here.
		if (event.isFromSource(InputDevice.SOURCE_MOUSE))
		{
			int action = event.getActionMasked();
			// Some ROMs (e.g. HarmonyOS) deliver the wheel as a touch event.
			if (action == MotionEvent.ACTION_SCROLL)
				return onGenericMotionEvent(event);
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
			    event.getClassification() == MotionEvent.CLASSIFICATION_TWO_FINGER_SWIPE)
			{
				handleTouchpadScroll(event);
				return true;
			}
			if (action == MotionEvent.ACTION_MOVE && event.getButtonState() != 0)
			{
				MotionEvent mapped = mapTouchEvent(event);
				lastMouseX = (int)mapped.getX();
				lastMouseY = (int)mapped.getY();
				sessionViewListener.onSessionViewMouseMove(lastMouseX, lastMouseY);
				mapped.recycle();
				return true;
			}
			// Android 5 has no button events (ACTION_BUTTON_PRESS came with
			// Android 6): a mouse button going down and up arrives here, as
			// a touch that says which button is held. Without this, no click
			// of a mouse reached the desktop there.
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M &&
			    (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP ||
			     action == MotionEvent.ACTION_CANCEL))
			{
				MotionEvent mapped = mapTouchEvent(event);
				int x = (int)mapped.getX();
				int y = (int)mapped.getY();
				mapped.recycle();
				lastMouseX = x;
				lastMouseY = y;
				if (action == MotionEvent.ACTION_DOWN)
				{
					int state = event.getButtonState();
					if ((state & MotionEvent.BUTTON_SECONDARY) != 0)
						mouseButtonHeld = MotionEvent.BUTTON_SECONDARY;
					else if ((state & MotionEvent.BUTTON_TERTIARY) != 0)
						mouseButtonHeld = MotionEvent.BUTTON_TERTIARY;
					else
						mouseButtonHeld = MotionEvent.BUTTON_PRIMARY;
					mouseButton(mouseButtonHeld, x, y, true);
				}
				else if (mouseButtonHeld != 0)
				{
					mouseButton(mouseButtonHeld, x, y, false);
					mouseButtonHeld = 0;
				}
				return true;
			}
			return true;
		}

		// A drag ends when Android takes the touch back, and when a second
		// finger comes (two fingers scroll).
		int touchAction = event.getActionMasked();
		if (touchAction == MotionEvent.ACTION_CANCEL ||
		    touchAction == MotionEvent.ACTION_POINTER_DOWN)
			gestureListener.endDrag(event);

		boolean res = gestureDetector.onTouchEvent(event);
		res |= doubleGestureDetector.onTouchEvent(event);
		return res;
	}

	// Handle physical touchpad two-finger scroll gesture.
	private void handleTouchpadScroll(MotionEvent event)
	{
		if (event.getActionMasked() != MotionEvent.ACTION_MOVE)
		{
			touchpadScrollX = 0;
			touchpadScrollY = 0;
			return;
		}

		touchpadScrollY += gestureDistance(event, MotionEvent.AXIS_GESTURE_SCROLL_Y_DISTANCE);
		while (Math.abs(touchpadScrollY) >= notchPxY)
		{
			final boolean down = touchpadScrollY > 0;
			touchpadScrollY += down ? -notchPxY : notchPxY;
			sessionViewListener.onSessionViewScroll(down);
		}

		touchpadScrollX += gestureDistance(event, MotionEvent.AXIS_GESTURE_SCROLL_X_DISTANCE);
		while (Math.abs(touchpadScrollX) >= notchPxX)
		{
			final boolean right = touchpadScrollX > 0;
			touchpadScrollX += right ? -notchPxX : notchPxX;
			sessionViewListener.onSessionViewHScroll(right);
		}
	}

	// Sum batched historical and current sample deltas for a gesture axis.
	private static float gestureDistance(MotionEvent event, int axis)
	{
		float distance = 0;
		for (int i = 0; i < event.getHistorySize(); i++)
			distance += event.getHistoricalAxisValue(axis, 0, i);
		return distance + event.getAxisValue(axis);
	}

	// Handle all physical mouse buttons here; finger taps come via onSingleTapUp.
	@Override public boolean onGenericMotionEvent(MotionEvent event)
	{
		final boolean isPointer = event.isFromSource(InputDevice.SOURCE_CLASS_POINTER);
		if (!isPointer)
			return false;

		final boolean isMouse = event.isFromSource(InputDevice.SOURCE_MOUSE);
		int action = event.getActionMasked();

		// Button events of a mouse: Android 6 and newer
		if (isMouse && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
		    (action == MotionEvent.ACTION_BUTTON_PRESS ||
		     action == MotionEvent.ACTION_BUTTON_RELEASE))
		{
			boolean down = action == MotionEvent.ACTION_BUTTON_PRESS;
			MotionEvent mapped = mapTouchEvent(event);
			int x = (int)mapped.getX();
			int y = (int)mapped.getY();
			mapped.recycle();

			switch (event.getActionButton())
			{
				case MotionEvent.BUTTON_PRIMARY:
					if (down)
						sessionViewListener.onSessionViewBeginTouch();
					sessionViewListener.onSessionViewLeftTouch(x, y, down);
					if (!down)
						sessionViewListener.onSessionViewEndTouch();
					return true;
				case MotionEvent.BUTTON_SECONDARY:
					if (down)
						sessionViewListener.onSessionViewBeginTouch();
					sessionViewListener.onSessionViewRightTouch(x, y, down);
					return true;
				case MotionEvent.BUTTON_TERTIARY:
					sessionViewListener.onSessionViewMiddleTouch(x, y, down);
					return true;
				default:
					return true; // consume unknown buttons silently
			}
		}

		if (action == MotionEvent.ACTION_SCROLL)
		{
			float vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
			float hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
			if (vScroll != 0)
				sessionViewListener.onSessionViewScroll(vScroll > 0);
			if (hScroll != 0)
				sessionViewListener.onSessionViewHScroll(hScroll > 0);
			return true;
		}

		return false;
	}

	public interface SessionViewListener
	{
		void onSessionViewBeginTouch();

		void onSessionViewEndTouch();

		void onSessionViewLeftTouch(int x, int y, boolean down);

		void onSessionViewMiddleTouch(int x, int y, boolean down);

		void onSessionViewRightTouch(int x, int y, boolean down);

		void onSessionViewMove(int x, int y);

		void onSessionViewMouseMove(int x, int y);

		void onSessionViewScroll(boolean down);

		// AMOUNT in the wheel's units, 120 a step; negative scrolls down.
		void onSessionViewScrollAmount(int amount);

		void onSessionViewHScroll(boolean right);
	}

	public void setRemoteCursor(int[] pixels, int width, int height, int hotX, int hotY)
	{
		if (pixels == null || width == 0 || height == 0)
		{
			cursorPixels = null;
			// Pointer icons are Android 7 and newer; before that the system
			// shows its own arrow for a mouse.
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
				setPointerIcon(PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_NULL));
			return;
		}
		cursorPixels = pixels;
		cursorWidth = width;
		cursorHeight = height;
		cursorHotX = hotX;
		cursorHotY = hotY;
		applyScaledCursor();
	}

	private void applyScaledCursor()
	{
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N)
			return;
		int scaledWidth = Math.max(1, (int)(cursorWidth * scaleFactor));
		int scaledHeight = Math.max(1, (int)(cursorHeight * scaleFactor));
		Bitmap bm =
		    Bitmap.createBitmap(cursorPixels, cursorWidth, cursorHeight, Bitmap.Config.ARGB_8888);
		Bitmap scaled = Bitmap.createScaledBitmap(bm, scaledWidth, scaledHeight, true);
		PointerIcon icon =
		    PointerIcon.create(scaled, cursorHotX * scaleFactor, cursorHotY * scaleFactor);
		setPointerIcon(icon);
	}

	public void setDefaultCursor()
	{
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
			setPointerIcon(PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_ARROW));
	}

	private SessionGestureListener gestureListener;

	private class SessionGestureListener extends GestureDetector.SimpleOnGestureListener
	{
		boolean longPressInProgress = false;
		// A finger dragging with the left button held, as a mouse drags:
		// windows move by their title bars, text is selected, sliders slide.
		// Only while the desktop is not zoomed in, as a zoomed-in view pans.
		boolean dragInProgress = false;
		private final int touchSlopSquare;

		SessionGestureListener(int touchSlop)
		{
			touchSlopSquare = touchSlop * touchSlop;
		}

		public boolean onDown(MotionEvent e)
		{
			// A long press whose touch Android cancelled had no up.
			longPressInProgress = false;
			return true;
		}

		public boolean onUp(MotionEvent e)
		{
			endDrag(e);
			sessionViewListener.onSessionViewEndTouch();
			return true;
		}

		void endDrag(MotionEvent e)
		{
			if (!dragInProgress)
				return;
			dragInProgress = false;
			MotionEvent mappedEvent = mapTouchEvent(e);
			sessionViewListener.onSessionViewLeftTouch((int)mappedEvent.getX(),
			                                           (int)mappedEvent.getY(), false);
			mappedEvent.recycle();
			sessionViewListener.onSessionViewEndTouch();
		}

		// A long press right-clicks where the finger rests: the context menu
		// opens while the finger is still down. Dragging is a one-finger drag (onScroll). The rest of the
		// touch does nothing, so the finger can be lifted or moved off.
		public void onLongPress(MotionEvent e)
		{
			MotionEvent mappedEvent = mapTouchEvent(e);
			sessionViewListener.onSessionViewBeginTouch();
			sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
			                                            (int)mappedEvent.getY(), true);
			sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
			                                            (int)mappedEvent.getY(), false);
			mappedEvent.recycle();
			performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
			longPressInProgress = true;
		}

		public void onLongPressUp(MotionEvent e)
		{
			longPressInProgress = false;
			sessionViewListener.onSessionViewEndTouch();
		}

		public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY)
		{
			// After a long press's right-click the finger moves nothing.
			if (longPressInProgress)
				return true;

			if (dragInProgress)
			{
				MotionEvent mappedEvent = mapTouchEvent(e2);
				sessionViewListener.onSessionViewMove((int)mappedEvent.getX(),
				                                      (int)mappedEvent.getY());
				return true;
			}

			// A drag starts once the finger has left the tap's area, where
			// it went down: the button goes down there, then follows.
			float dx = e2.getX() - e1.getX();
			float dy = e2.getY() - e1.getY();
			if (getZoom() <= baseZoom * 1.01f && e2.getPointerCount() == 1 &&
			    dx * dx + dy * dy > touchSlopSquare)
			{
				dragInProgress = true;
				sessionViewListener.onSessionViewBeginTouch();
				MotionEvent start = mapTouchEvent(e1);
				sessionViewListener.onSessionViewLeftTouch((int)start.getX(), (int)start.getY(),
				                                           true);
				start.recycle();
				MotionEvent mappedEvent = mapTouchEvent(e2);
				sessionViewListener.onSessionViewMove((int)mappedEvent.getX(),
				                                      (int)mappedEvent.getY());
				return true;
			}

			return false;
		}

		public boolean onDoubleTap(MotionEvent e)
		{
			// send 2nd click for double click
			MotionEvent mappedEvent = mapTouchEvent(e);
			sessionViewListener.onSessionViewLeftTouch((int)mappedEvent.getX(),
			                                           (int)mappedEvent.getY(), true);
			sessionViewListener.onSessionViewLeftTouch((int)mappedEvent.getX(),
			                                           (int)mappedEvent.getY(), false);
			return true;
		}

		public boolean onSingleTapUp(MotionEvent e)
		{
			// Physical mouse buttons are handled via ACTION_BUTTON_PRESS in onGenericMotionEvent.
			// If buttonState is non-zero this event came from a physical mouse button
			if (e.getButtonState() != 0)
				return false;

			// Finger touch -> left click
			MotionEvent mappedEvent = mapTouchEvent(e);
			sessionViewListener.onSessionViewBeginTouch();
			sessionViewListener.onSessionViewLeftTouch((int)mappedEvent.getX(),
			                                           (int)mappedEvent.getY(), true);
			sessionViewListener.onSessionViewLeftTouch((int)mappedEvent.getX(),
			                                           (int)mappedEvent.getY(), false);
			sessionViewListener.onSessionViewEndTouch();
			return true;
		}
	}

	private class SessionDoubleGestureListener
	    implements DoubleGestureDetector.OnDoubleGestureListener
	{
		private MotionEvent prevEvent = null;
		// The fingers' last height, and the wheel's turn not yet sent.
		private float lastScrollY;
		private float scrollUnits;

		public boolean onDoubleTouchDown(MotionEvent e)
		{
			sessionViewListener.onSessionViewBeginTouch();
			// The wheel turns where the pointer is, as a mouse's does: the
			// pointer goes between the fingers first, so the page under them
			// scrolls, not the window the last tap was in.
			if (e.getPointerCount() >= 2)
			{
				MotionEvent mappedEvent = mapDoubleTouchEvent(e);
				sessionViewListener.onSessionViewMouseMove((int)mappedEvent.getX(),
				                                           (int)mappedEvent.getY());
				mappedEvent.recycle();
			}
			prevEvent = MotionEvent.obtain(e);
			lastScrollY = e.getY();
			scrollUnits = 0;
			return true;
		}

		public boolean onDoubleTouchUp(MotionEvent e)
		{
			if (prevEvent != null)
			{
				prevEvent.recycle();
				prevEvent = null;
			}
			sessionViewListener.onSessionViewEndTouch();
			return true;
		}

		public boolean onDoubleTouchScroll(MotionEvent e1, MotionEvent e2)
		{
			// Fingers moving down turn the wheel down, as they always did here:
			// a step (120) per touchScrollDelta, sent as it adds up to tenths.
			float y = e2.getY();
			scrollUnits -= (y - lastScrollY) / touchScrollDelta * Mouse.WHEEL_DELTA;
			lastScrollY = y;
			int amount = (int)(scrollUnits / TOUCH_SCROLL_UNIT) * TOUCH_SCROLL_UNIT;
			// The wheel's field holds at most 255 a time.
			while (amount != 0)
			{
				int part = Math.max(-240, Math.min(240, amount));
				sessionViewListener.onSessionViewScrollAmount(part);
				scrollUnits -= part;
				amount -= part;
			}
			return true;
		}

		public boolean onDoubleTouchSingleTap(MotionEvent e)
		{
			// send single click
			MotionEvent mappedEvent = mapDoubleTouchEvent(e);
			sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
			                                            (int)mappedEvent.getY(), true);
			sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
			                                            (int)mappedEvent.getY(), false);
			return true;
		}
	}

	@Override public InputConnection onCreateInputConnection(EditorInfo outAttrs)
	{
		outAttrs.actionLabel = null;
		outAttrs.inputType = InputType.TYPE_NULL;
		outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI |
		                      EditorInfo.IME_FLAG_NO_FULLSCREEN;
		return new BaseInputConnection(this, false);
	}
}
