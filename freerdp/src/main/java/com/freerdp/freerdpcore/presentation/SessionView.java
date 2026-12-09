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
import android.view.VelocityTracker;
import android.view.PointerIcon;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.OverScroller;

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
	// Two fingers twice as far apart zoom in as three steps of Ctrl and the
	// wheel do (Chromium: about 1.5 times), the console's Android apps as far
	// as the fingers themselves.
	private static final int PINCH_UNITS_PER_DOUBLING = 3 * Mouse.WHEEL_DELTA;
	// The wheel turns as a finger moves, in the smallest parts RDP has, 1/120
	// of a step, which the container's mouse driver (contrib/xorgxrdp) passes
	// on as they are: programs that scroll smoothly (GTK, Chromium, Qt) then
	// do, a pixel or two at a time.
	private static final int TOUCH_SCROLL_UNIT = 1;
	// One finger moves the page as far as itself (in Chromium and GTK, whose
	// step of the wheel is about 82 dp of the screen at the desktop's scale):
	// a step per FINGER_SCROLL_DP.
	private static final float FINGER_SCROLL_DP = 82.0f;
	private float fingerScrollDelta;
	// A finger dragging (a window by its title bar) this close to the top or
	// a side of the screen, in dp, puts the pointer on that edge, as a mouse
	// reaches it: the window manager then maximizes the window or gives it
	// half the screen. A finger cannot reach the screen's last row of pixels.
	private static final float DRAG_EDGE_DP = 24.0f;
	private float dragEdge;
	// One-finger scrolling (Trixie.apk asks for it): a finger dragged scrolls what is
	// under it, the page following the finger as on a phone, and a flick
	// carries on, slowing down, until it stops or a finger touches. A finger
	// held still first (a long press) drags instead, as a mouse does, or,
	// lifted without moving, right-clicks.
	private boolean fingerScroll = false;
	// One-finger scrolling: a finger that went down on a window's title bar
	// drags the window at once, as a mouse does, where anywhere else it
	// scrolls. Only the desktop knows where title bars are, so it is asked as
	// the finger goes down (TextFocusListener), and has answered long before
	// the finger has left the tap's area; unanswered, the finger scrolls.
	// A maximized window's title bar dragged takes the window out of
	// maximize first, to 3/4 of the desktop under the finger (the desktop's
	// tear), as a title bar pushed to the top maximizes it: the button goes
	// down once the desktop has answered, or after TEAR_WAIT_MS.
	public interface TitleBarAsker {
		void ask(int id, int x, int y);
		void tear(int id, int x, int y);
		// Asks whether the window at that place takes touches: onPinch
		// answers. False when nothing can answer (no session script).
		boolean askPinch(int id, int x, int y);
		// "d ID X Y", "m ID X Y" or "u ID": a finger for the desktop's
		// touch screen
		void touch(String line);
	}
	private static final long TEAR_WAIT_MS = 250;
	private TitleBarAsker titleBarAsker;
	private int titleBarAsked;
	private boolean downOnTitleBar;
	private boolean downMaximized;

	public void setTitleBarAsker(TitleBarAsker asker)
	{
		titleBarAsker = asker;
	}

	/** The desktop's answer to question ID: the finger is on a title bar, or not,
	 * of a maximized window, or not. */
	/** The desktop's answer to pinch question ID (-1: no answer will
	 * come): the window there takes touches, or not. */
	public void onPinch(int id, boolean touch)
	{
		doubleListener.onPinchAnswer(id, touch);
	}

	public void onTitleBar(int id, boolean titleBar, boolean maximized)
	{
		if (id == titleBarAsked)
		{
			downOnTitleBar = titleBar;
			downMaximized = maximized;
			titleBarAnswered = true;
		}
	}

	// The desktop has answered the question asked as the finger went down. A
	// finger that moves off at once is neither scrolling nor dragging until it
	// has, or TITLE_WAIT_MS have gone: taken for scrolling before the answer,
	// a finger on a title bar turned the wheel there for the whole drag, and
	// the window stayed where it was.
	private boolean titleBarAnswered = true;
	private static final long TITLE_WAIT_MS = 250;

	/** The desktop's answer to tear ID: the window is out of maximize. */
	public void onTorn(int id)
	{
		if (id == titleBarAsked)
			gestureListener.startTornDrag();
	}
	private float fingerUnitsX;
	private float fingerUnitsY;
	// One-finger scrolling keeps to the way a drag starts, as on a phone: one
	// that starts clearly up or down scrolls only up and down, one that starts
	// clearly sideways only sideways (its flick too), so a finger's wobble does
	// not move the page the other way; one that starts slanting goes both ways.
	// Clearly: RAIL times as far one way as the other.
	private static final float RAIL = 2.0f;
	private boolean railX;
	private boolean railY;
	private VelocityTracker fingerVelocity;
	private OverScroller flinger;
	private int flingX;
	private int flingY;
	private int minFling;
	private int maxFling;
	private final Runnable flingStep = new Runnable() {
		@Override public void run()
		{
			if (flinger == null || !flinger.computeScrollOffset())
				return;
			int x = flinger.getCurrX();
			int y = flinger.getCurrY();
			fingerScrollBy(x - flingX, y - flingY);
			flingX = x;
			flingY = y;
			if (flinger.isFinished())
				return;
			postOnAnimation(this);
		}
	};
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
	private SessionDoubleGestureListener doubleListener;
	private int touchSlop;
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
		fingerScrollDelta = FINGER_SCROLL_DP * context.getResources().getDisplayMetrics().density;
		dragEdge = DRAG_EDGE_DP * context.getResources().getDisplayMetrics().density;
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
		doubleListener = new SessionDoubleGestureListener();
		doubleGestureDetector = new DoubleGestureDetector(context, null, doubleListener);
		touchSlop = vc.getScaledTouchSlop();
		flinger = new OverScroller(context);
		minFling = vc.getScaledMinimumFlingVelocity();
		maxFling = vc.getScaledMaximumFlingVelocity();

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

	// Whether the finger is on the desktop's picture. The glass around it, as
	// beside the camera, is not the desktop: a touch that starts there is
	// ignored, and a drag that goes there stays where it left the picture.
	private boolean onPicture(MotionEvent event)
	{
		MotionEvent mappedEvent = mapTouchEvent(event);
		float x = mappedEvent.getX();
		float y = mappedEvent.getY();
		mappedEvent.recycle();
		return x >= 0 && y >= 0 && x < width && y < height;
	}

	private boolean touchOutside;
	private float lastDragX, lastDragY;
	private boolean lastDragKnown;

	// A dragging finger's place on the desktop, on its top or side edge
	// when the finger is near it (DRAG_EDGE_DP), and where it was last on
	// the picture while it is off it.
	private MotionEvent mapDragEvent(MotionEvent event)
	{
		MotionEvent mappedEvent = mapTouchEvent(event);
		if (lastDragKnown && (mappedEvent.getX() < 0 || mappedEvent.getY() < 0 ||
		                      mappedEvent.getX() >= width || mappedEvent.getY() >= height))
		{
			mappedEvent.setLocation(lastDragX, lastDragY);
			return mappedEvent;
		}
		float[] edge = { dragEdge, dragEdge };
		invScaleMatrix.mapVectors(edge);
		float x = mappedEvent.getX();
		float y = mappedEvent.getY();
		if (x < edge[0])
			x = 0;
		else if (x > width - 1 - edge[0])
			x = width - 1;
		if (y < edge[1])
			y = 0;
		lastDragX = x;
		lastDragY = y;
		lastDragKnown = true;
		mappedEvent.setLocation(x, y);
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
		if (touchAction == MotionEvent.ACTION_DOWN)
		{
			touchOutside = !onPicture(event);
			lastDragKnown = false;
		}
		// a touch that starts off the desktop's picture: none of it is used
		if (touchOutside)
			return true;
		if (touchAction == MotionEvent.ACTION_CANCEL ||
		    touchAction == MotionEvent.ACTION_POINTER_DOWN)
			gestureListener.endDrag(event);

		if (fingerScroll)
		{
			if (touchAction == MotionEvent.ACTION_DOWN)
			{
				stopFling();
				if (fingerVelocity == null)
					fingerVelocity = VelocityTracker.obtain();
				fingerVelocity.clear();
				downOnTitleBar = false;
				downMaximized = false;
				gestureListener.cancelTear();
				titleBarAsked++;
				titleBarAnswered = true;
				if (titleBarAsker != null && event.getPointerCount() == 1)
				{
					titleBarAnswered = false;
					MotionEvent mappedEvent = mapTouchEvent(event);
					titleBarAsker.ask(titleBarAsked, (int)mappedEvent.getX(),
					                  (int)mappedEvent.getY());
					mappedEvent.recycle();
				}
			}
			if (fingerVelocity != null)
				fingerVelocity.addMovement(event);
		}

		boolean res = gestureDetector.onTouchEvent(event);
		res |= doubleGestureDetector.onTouchEvent(event);
		if (touchAction == MotionEvent.ACTION_UP || touchAction == MotionEvent.ACTION_CANCEL)
		{
			sessionViewListener.onSessionViewZoomEnd();
			doubleListener.liftTouches();
		}

		if (fingerScroll && fingerVelocity != null &&
		    (touchAction == MotionEvent.ACTION_UP || touchAction == MotionEvent.ACTION_CANCEL ||
		     touchAction == MotionEvent.ACTION_POINTER_DOWN))
		{
			// A flick: the page carries on as the finger left it.
			if (touchAction == MotionEvent.ACTION_UP && gestureListener.scrollInProgress)
			{
				fingerVelocity.computeCurrentVelocity(1000, maxFling);
				// along the drag's rail
				int vx = railY ? 0 : (int)fingerVelocity.getXVelocity();
				int vy = railX ? 0 : (int)fingerVelocity.getYVelocity();
				if (Math.abs(vx) >= minFling || Math.abs(vy) >= minFling)
				{
					flingX = 0;
					flingY = 0;
					flinger.fling(0, 0, vx, vy, Integer.MIN_VALUE, Integer.MAX_VALUE,
					              Integer.MIN_VALUE, Integer.MAX_VALUE);
					postOnAnimation(flingStep);
				}
			}
			gestureListener.scrollInProgress = false;
			fingerVelocity.recycle();
			fingerVelocity = null;
		}
		return res;
	}

	/** One-finger scrolling on or off. */
	public void setFingerScroll(boolean on)
	{
		fingerScroll = on;
		if (!on)
			stopFling();
	}

	private void stopFling()
	{
		if (flinger != null)
			flinger.forceFinished(true);
		removeCallbacks(flingStep);
	}

	// A finger (or a flick) moved this far, in the view's pixels: the wheel
	// turns so the page follows it (fingerScrollDelta a step), up and down and
	// sideways alike, in parts as small as two fingers turn it, along the
	// drag's rail.
	private void fingerScrollBy(float dx, float dy)
	{
		if (!railX)
		{
			fingerUnitsY -= dy / fingerScrollDelta * Mouse.WHEEL_DELTA;
			fingerUnitsY = sendWheel(fingerUnitsY, false);
		}
		if (!railY)
		{
			fingerUnitsX += dx / fingerScrollDelta * Mouse.WHEEL_DELTA;
			fingerUnitsX = sendWheel(fingerUnitsX, true);
		}
	}

	// Turns the wheel (sideways, or up and down) by the whole units of UNITS;
	// gives back what is left.
	private float sendWheel(float units, boolean sideways)
	{
		int amount = (int)(units / TOUCH_SCROLL_UNIT) * TOUCH_SCROLL_UNIT;
		// The wheel's field holds at most 255 a time.
		while (amount != 0)
		{
			int part = Math.max(-240, Math.min(240, amount));
			if (sideways)
				sessionViewListener.onSessionViewHScrollAmount(part);
			else
				sessionViewListener.onSessionViewScrollAmount(part);
			units -= part;
			amount -= part;
		}
		return units;
	}

	@Override protected void onDetachedFromWindow()
	{
		stopFling();
		super.onDetachedFromWindow();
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

		// AMOUNT in the wheel's units, 120 a step; positive scrolls right.
		void onSessionViewHScrollAmount(int amount);

		// Ctrl and the wheel: AMOUNT in the wheel's units, 120 a step;
		// positive zooms in. Ctrl is held until onSessionViewZoomEnd.
		void onSessionViewZoom(int amount);

		// The pinch is over: Ctrl goes up, if a zoom held it.
		void onSessionViewZoomEnd();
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
		// One-finger scrolling: the finger scrolls; or it was held still
		// first (a long press), and drags, or right-clicks when lifted.
		boolean scrollInProgress = false;
		boolean heldForDrag = false;
		private float scrollLastX;
		private float scrollLastY;
		private final int touchSlopSquare;

		SessionGestureListener(int touchSlop)
		{
			touchSlopSquare = touchSlop * touchSlop;
		}

		public boolean onDown(MotionEvent e)
		{
			// A long press whose touch Android cancelled had no up.
			longPressInProgress = false;
			heldForDrag = false;
			scrollInProgress = false;
			return true;
		}

		public boolean onUp(MotionEvent e)
		{
			cancelTear();
			endDrag(e);
			sessionViewListener.onSessionViewEndTouch();
			return true;
		}

		// A drag of a maximized window's title bar, waiting for the desktop
		// to take the window out of maximize: where the finger went down,
		// on the desktop, and where it is now.
		boolean tearPending = false;
		private int tearX;
		private int tearY;
		private MotionEvent tearLast;
		private final Runnable tearTimeout = this::startTornDrag;

		void cancelTear()
		{
			if (!tearPending)
				return;
			tearPending = false;
			removeCallbacks(tearTimeout);
			if (tearLast != null)
				tearLast.recycle();
			tearLast = null;
		}

		// The window is out of maximize (or the desktop did not answer in
		// time): the button goes down where the finger went down, on its
		// title bar still, and the window follows the finger from there.
		void startTornDrag()
		{
			if (!tearPending)
				return;
			MotionEvent last = tearLast;
			tearLast = null;
			cancelTear();
			dragInProgress = true;
			sessionViewListener.onSessionViewBeginTouch();
			sessionViewListener.onSessionViewLeftTouch(tearX, tearY, true);
			MotionEvent mappedEvent = mapDragEvent(last);
			sessionViewListener.onSessionViewMove((int)mappedEvent.getX(),
			                                      (int)mappedEvent.getY());
			mappedEvent.recycle();
			last.recycle();
		}

		void endDrag(MotionEvent e)
		{
			cancelTear();
			if (!dragInProgress)
				return;
			dragInProgress = false;
			MotionEvent mappedEvent = mapDragEvent(e);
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
			if (fingerScroll)
			{
				// One-finger scrolling: the finger now drags, or right-clicks
				// when it is lifted without moving (onLongPressUp).
				performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
				heldForDrag = true;
				return;
			}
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
			if (heldForDrag && !dragInProgress)
			{
				MotionEvent mappedEvent = mapTouchEvent(e);
				sessionViewListener.onSessionViewBeginTouch();
				sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
				                                            (int)mappedEvent.getY(), true);
				sessionViewListener.onSessionViewRightTouch((int)mappedEvent.getX(),
				                                            (int)mappedEvent.getY(), false);
				mappedEvent.recycle();
			}
			heldForDrag = false;
			longPressInProgress = false;
			sessionViewListener.onSessionViewEndTouch();
		}

		public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY)
		{
			// After a long press's right-click the finger moves nothing.
			if (longPressInProgress)
				return true;

			if (tearPending)
			{
				tearLast.recycle();
				tearLast = MotionEvent.obtain(e2);
				return true;
			}

			if (dragInProgress)
			{
				MotionEvent mappedEvent = mapDragEvent(e2);
				sessionViewListener.onSessionViewMove((int)mappedEvent.getX(),
				                                      (int)mappedEvent.getY());
				return true;
			}

			if (scrollInProgress)
			{
				fingerScrollBy(e2.getX() - scrollLastX, e2.getY() - scrollLastY);
				scrollLastX = e2.getX();
				scrollLastY = e2.getY();
				return true;
			}

			// A drag starts once the finger has left the tap's area, where
			// it went down: the button goes down there, then follows.
			float dx = e2.getX() - e1.getX();
			float dy = e2.getY() - e1.getY();
			if (fingerScroll && !titleBarAnswered && !heldForDrag &&
			    e2.getEventTime() - e1.getEventTime() < TITLE_WAIT_MS)
				return true;
			if (getZoom() <= baseZoom * 1.01f && e2.getPointerCount() == 1 &&
			    dx * dx + dy * dy > touchSlopSquare && fingerScroll && !heldForDrag &&
			    !downOnTitleBar)
			{
				// One-finger scrolling: the wheel turns where the finger
				// went down, as a mouse's turns where the pointer is.
				scrollInProgress = true;
				fingerUnitsX = 0;
				fingerUnitsY = 0;
				railY = Math.abs(dy) > RAIL * Math.abs(dx);
				railX = Math.abs(dx) > RAIL * Math.abs(dy);
				sessionViewListener.onSessionViewBeginTouch();
				MotionEvent start = mapTouchEvent(e1);
				sessionViewListener.onSessionViewMouseMove((int)start.getX(), (int)start.getY());
				start.recycle();
				// From here: the way to the tap's edge moves nothing, as a
				// finger left after two lifted would otherwise jump.
				scrollLastX = e2.getX();
				scrollLastY = e2.getY();
				return true;
			}
			if (getZoom() <= baseZoom * 1.01f && e2.getPointerCount() == 1 &&
			    dx * dx + dy * dy > touchSlopSquare)
			{
				if (fingerScroll && downOnTitleBar && downMaximized && titleBarAsker != null)
				{
					MotionEvent start = mapTouchEvent(e1);
					tearX = (int)start.getX();
					tearY = (int)start.getY();
					start.recycle();
					tearPending = true;
					tearLast = MotionEvent.obtain(e2);
					titleBarAsker.tear(titleBarAsked, tearX, tearY);
					postDelayed(tearTimeout, TEAR_WAIT_MS);
					return true;
				}
				dragInProgress = true;
				sessionViewListener.onSessionViewBeginTouch();
				MotionEvent start = mapTouchEvent(e1);
				sessionViewListener.onSessionViewLeftTouch((int)start.getX(), (int)start.getY(),
				                                           true);
				start.recycle();
				MotionEvent mappedEvent = mapDragEvent(e2);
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

	// Two fingers pinch. Where the window under them takes touches (Chromium,
	// an Android app's: the desktop answers askPinch), they go to the
	// desktop's touch screen as they are, once they have moved, and the page
	// or app pinches smoothly around them, as on a phone, and pans with them.
	// Elsewhere Ctrl and the wheel zoom, as the fingers move apart or
	// together. Until the desktop has answered, they wait: nothing is lost,
	// as the wheel turns from where they went down and touches start where
	// the fingers are.
	private class SessionDoubleGestureListener
	    implements DoubleGestureDetector.OnDoubleGestureListener
	{
		private static final int PINCH_ASKED = 0;
		private static final int PINCH_TOUCH = 1;
		private static final int PINCH_WHEEL = 2;

		private MotionEvent prevEvent = null;
		// The fingers' last distance apart, and the zoom not yet sent.
		private float lastSpan;
		private float pinchUnits;
		private int pinchAsked;
		private int pinchMode = PINCH_WHEEL;
		private boolean fingersDown;
		// the fingers, in the view's pixels: where they went down and are now
		private final float[] downX = new float[2], downY = new float[2];
		private final float[] nowX = new float[2], nowY = new float[2];
		// whether they are touches on the desktop's touch screen
		private boolean touching;

		public boolean onDoubleTouchDown(MotionEvent e)
		{
			sessionViewListener.onSessionViewBeginTouch();
			liftTouches();
			fingersDown = e.getPointerCount() >= 2;
			pinchMode = PINCH_WHEEL;
			if (fingersDown)
			{
				for (int i = 0; i < 2; i++)
				{
					downX[i] = nowX[i] = e.getX(i);
					downY[i] = nowY[i] = e.getY(i);
				}
				// A pinch zooms where the pointer is, as Ctrl and a mouse's wheel
				// do: the pointer goes between the fingers first, so the page under
				// them zooms, not the window the last tap was in.
				MotionEvent mappedEvent = mapDoubleTouchEvent(e);
				int x = (int)mappedEvent.getX(), y = (int)mappedEvent.getY();
				mappedEvent.recycle();
				sessionViewListener.onSessionViewMouseMove(x, y);
				if (titleBarAsker != null &&
				    titleBarAsker.askPinch(++pinchAsked, Math.max(0, x), Math.max(0, y)))
					pinchMode = PINCH_ASKED;
			}
			prevEvent = MotionEvent.obtain(e);
			lastSpan = span(e);
			pinchUnits = 0;
			return true;
		}

		public boolean onDoubleTouchUp(MotionEvent e)
		{
			if (prevEvent != null)
			{
				prevEvent.recycle();
				prevEvent = null;
			}
			fingersDown = false;
			liftTouches();
			sessionViewListener.onSessionViewZoomEnd();
			sessionViewListener.onSessionViewEndTouch();
			return true;
		}

		void onPinchAnswer(int id, boolean touch)
		{
			if (pinchMode != PINCH_ASKED || (id != pinchAsked && id != -1))
				return;
			pinchMode = touch ? PINCH_TOUCH : PINCH_WHEEL;
			if (touch && fingersDown && moved())
				startTouches();
		}

		// Whether the fingers have moved since they went down.
		private boolean moved()
		{
			for (int i = 0; i < 2; i++)
				if (Math.hypot(nowX[i] - downX[i], nowY[i] - downY[i]) > touchSlop)
					return true;
			return false;
		}

		private String place(int i)
		{
			float[] point = { nowX[i], nowY[i] };
			invScaleMatrix.mapPoints(point);
			return i + " " + Math.max(0, (int)point[0]) + " " + Math.max(0, (int)point[1]);
		}

		private void startTouches()
		{
			touching = true;
			for (int i = 0; i < 2; i++)
				titleBarAsker.touch("d " + place(i));
		}

		void liftTouches()
		{
			if (!touching)
				return;
			touching = false;
			for (int i = 0; i < 2; i++)
				titleBarAsker.touch("u " + i);
		}

		// How far apart the first two fingers are, in the view's pixels.
		private float span(MotionEvent e)
		{
			if (e.getPointerCount() < 2)
				return 0;
			return (float)Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
		}

		public boolean onDoubleTouchMove(MotionEvent e, boolean pinching)
		{
			if (e.getPointerCount() < 2)
				return touching;
			for (int i = 0; i < 2; i++)
			{
				nowX[i] = e.getX(i);
				nowY[i] = e.getY(i);
			}
			if (pinchMode == PINCH_TOUCH)
			{
				if (!touching && moved())
					startTouches();
				else if (touching)
					for (int i = 0; i < 2; i++)
						titleBarAsker.touch("m " + place(i));
				return touching;
			}
			if (pinchMode != PINCH_WHEEL || !pinching)
				return false;
			// Ctrl and the wheel zoom (GTK, Qt, Firefox): PINCH_UNITS_PER_DOUBLING
			// (360, three steps) as the fingers get twice as far apart, the
			// other way as half as far, sent as they add up to whole units of
			// the wheel.
			float span = span(e);
			if (span <= 0 || lastSpan <= 0)
			{
				lastSpan = span;
				return true;
			}
			pinchUnits += (float)(Math.log(span / lastSpan) / Math.log(2)) *
			              PINCH_UNITS_PER_DOUBLING;
			lastSpan = span;
			int amount = (int)pinchUnits;
			// The wheel's field holds at most 255 a time.
			while (amount != 0)
			{
				int part = Math.max(-240, Math.min(240, amount));
				sessionViewListener.onSessionViewZoom(part);
				pinchUnits -= part;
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

	// Trixie: while the key bar, and with it Android's keyboard, is open, this view counts as
	// a text editor. Each touch reaches this window and goes on through the desktop to an
	// Android app's window there, whose display Android then gives the focus; the next touch
	// gives it back to this window. Android closes the keyboard of a window that gets the
	// focus back without a text editor in it, so a tap in an app's window closed the keyboard
	// as the user typed in it. A text editor keeps it, as an app's own text field would. With
	// the keyboard closed it is no text editor, so Android does not open one by itself.
	private View keyBar;

	void setKeyBar(View keyBar)
	{
		this.keyBar = keyBar;
	}

	@Override public boolean onCheckIsTextEditor()
	{
		return keyBar != null && keyBar.getVisibility() == View.VISIBLE;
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
