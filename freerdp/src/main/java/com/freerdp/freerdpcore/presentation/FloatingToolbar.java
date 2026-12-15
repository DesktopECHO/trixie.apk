/*
   Floating toolbar for RDP session controls

   Copyright 2026 Ibrahim Sevinc <ibrahim.sevinc.mail@gmail.com>

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.app.Activity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;

import com.freerdp.freerdpcore.R;

public class FloatingToolbar
{
	// The toolbar is one button: a tap opens or closes the desktop's menu, a
	// long press opens or closes Android's keyboard, and a drag moves it
	// along the screen's edges.
	public interface Listener
	{
		void onToggleKeyboard();
		void onMenu();
		// the button's own place: the edge it is at ("left", "top", "right"
		// or "bottom") and its left and top in the toolbar's parent
		void onPlace(String edge, float x, float y);
		// the button starts to be moved
		void onDrag();
	}

	private enum Edge
	{
		LEFT,
		RIGHT,
		TOP,
		BOTTOM
	}

	private final LinearLayout container;
	private final LinearLayout buttons;
	private int insetLeft = 0, insetTop = 0, insetRight = 0, insetBottom = 0;
	// how much of the screen's foot Android's keyboard covers, 0 while it is closed
	private int keyboardBottom = 0;
	// where the toolbar covers the menu's first button while the desktop's menu
	// is open, and what it looked like before
	private android.graphics.Rect menuPlace;
	// the colour of the menu's pane of categories: the image's theme with its
	// rule for that pane (skel's gtk.css), 5% from the window's colour to white
	private static final int MENU_COLOR = 0xFF2D2D31;
	private android.graphics.drawable.Drawable ownBackground;
	private int ownPadding, ownButton, ownButtonWidth;
	// where the panel's menu button starts from the screen's left
	private int buttonLeft;
	// the toolbar is getting its own size back, and then its place
	private boolean restoring;
	private android.widget.ImageView keyboardButton;
	private android.widget.ImageView.ScaleType ownScale;
	private int[] ownKeyPadding;
	private Edge snappedEdge = Edge.LEFT;
	private float snappedFraction = 0.4f;

	/**
	 * Keeps the button out of sight for MS milliseconds from now, or shows it
	 * now with 0 or less, as a new desktop session starts; it keeps its place
	 * and size meanwhile, and nothing waits for it.
	 */
	public void hideFor(long ms)
	{
		container.removeCallbacks(reshow);
		if (ms <= 0)
		{
			reshow.run();
			return;
		}
		container.setVisibility(View.INVISIBLE);
		container.postDelayed(reshow, ms);
	}

	/**
	 * The button goes with the desktop while a turn of the device covers it,
	 * and comes back with it, in MS milliseconds.
	 */
	public void setCovered(boolean covered, long ms)
	{
		container.animate().cancel();
		if (covered)
			container.setAlpha(0f);
		else
			container.animate().alpha(1f).setDuration(ms).start();
	}

	private final Runnable reshow = new Runnable() {
		@Override public void run()
		{
			container.setVisibility(View.VISIBLE);
		}
	};

	public void setInsets(int left, int top, int right, int bottom)
	{
		insetLeft = left;
		insetTop = top;
		insetRight = right;
		insetBottom = bottom;
	}

	/**
	 * Android's keyboard opened, closed or changed its height. The button
	 * moves up to stay above it, and back to its place when it closes.
	 */
	public void setKeyboard(int bottom)
	{
		if (bottom == keyboardBottom)
			return;
		keyboardBottom = bottom;
		resnapToSameEdge();
	}

	/**
	 * The desktop's panel is HEIGHT pixels high in the toolbar's parent, and
	 * its menu button WIDTH wide (0 or less: as wide as it is high), LEFT from
	 * the screen's left, after what the panel has before it: the button is as
	 * high and as wide and starts there, so that it covers the panel's
	 * exactly. Its icon is in the middle of LEFT and WIDTH together, which
	 * is the middle of the menu's column of categories, over their icons.
	 */
	public void setPanel(int height, int width, int left)
	{
		if (height <= 0)
			return;
		if (width <= 0)
			width = height;
		left = Math.max(0, left);
		if (kept.getInt(KEPT_SIZE, 0) != height || kept.getInt(KEPT_WIDTH, 0) != width ||
		    kept.getInt(KEPT_LEFT, 0) != left)
			kept.edit().putInt(KEPT_SIZE, height).putInt(KEPT_WIDTH, width)
			    .putInt(KEPT_LEFT, left).apply();
		boolean moved = left != buttonLeft;
		buttonLeft = left;
		// a tenth of it around the icon, as the panel leaves around its own
		int border = Math.max(1, Math.round(height * 0.1f));
		if (menuPlace != null)
		{
			// the size it gets back as the menu closes
			ownButton = height;
			ownButtonWidth = width;
			ownKeyPadding = new int[] { border, border, border + left, border };
			return;
		}
		if (!moved && keyboardButton.getLayoutParams().width == width &&
		    keyboardButton.getLayoutParams().height == height)
			return;
		size(keyboardButton, width, height);
		// LEFT more room at the right: the icon's middle is LEFT/2 left of the
		// button's, which is the middle of the column under it
		keyboardButton.setPadding(border, border, border + left, border);
		resnapToSameEdge();
	}

	/**
	 * The desktop's menu opened, and the first of its category buttons is at
	 * PLACE in the toolbar's parent: the toolbar covers that button exactly,
	 * opaque, and a tap on it closes the menu. Its icon is ICON pixels wide
	 * and high in the button's middle, as the menu draws its categories'
	 * icons. With null the menu closed: the toolbar gets its size,
	 * its look and its place back.
	 */
	public void setMenuButton(android.graphics.Rect place, int icon)
	{
		if (place == null && menuPlace == null)
			return;
		boolean was = menuPlace != null;
		menuPlace = place;
		if (!was)
		{
			ownBackground = container.getBackground();
			ownPadding = container.getPaddingLeft();
			ownButton = keyboardButton.getLayoutParams().height;
			ownButtonWidth = keyboardButton.getLayoutParams().width;
			ownScale = keyboardButton.getScaleType();
			ownKeyPadding = new int[] { keyboardButton.getPaddingLeft(), keyboardButton.getPaddingTop(),
				                        keyboardButton.getPaddingRight(),
				                        keyboardButton.getPaddingBottom() };
		}
		container.animate().cancel();
		if (place != null)
		{
			container.setBackgroundColor(MENU_COLOR);
			container.setPadding(0, 0, 0, 0);
			size(container, place.width(), place.height());
			size(buttons, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
			size(keyboardButton, ViewGroup.LayoutParams.MATCH_PARENT,
			     ViewGroup.LayoutParams.MATCH_PARENT);
			// the icon in the button's middle, as GTK puts one there: what is
			// left over is halved, and an odd pixel goes right and below
			icon = Math.max(1, Math.min(icon, Math.min(place.width(), place.height())));
			int left = (place.width() - icon) / 2, top = (place.height() - icon) / 2;
			keyboardButton.setScaleType(android.widget.ImageView.ScaleType.FIT_XY);
			keyboardButton.setPadding(left, top, place.width() - icon - left,
			                          place.height() - icon - top);
			// and to its place once it has that size (below): where a view is
			// counts from where its parent lays it out, which follows its size
			container.setX(place.left);
			container.setY(place.top);
		}
		else
		{
			restoring = true;
			container.setBackground(ownBackground);
			container.setPadding(ownPadding, ownPadding, ownPadding, ownPadding);
			size(container, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			size(buttons, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			size(keyboardButton, ownButtonWidth, ownButton);
			keyboardButton.setScaleType(ownScale);
			keyboardButton.setPadding(ownKeyPadding[0], ownKeyPadding[1], ownKeyPadding[2],
			                          ownKeyPadding[3]);
			// should its size not change, as when it never got the other
			container.postDelayed(() -> {
				if (restoring)
				{
					restoring = false;
					resnapToSameEdge();
				}
			}, 100);
		}
	}

	private static void size(View view, int width, int height)
	{
		ViewGroup.LayoutParams lp = view.getLayoutParams();
		lp.width = width;
		lp.height = height;
		view.setLayoutParams(lp);
	}

	// The room kept free at the screen's foot.
	private int bottom()
	{
		return Math.max(insetBottom, keyboardBottom);
	}

	// The button's place is kept, so it is where it was left the next time.
	private static final String KEPT_EDGE = "trixie.toolbar_edge";
	private static final String KEPT_FRACTION = "trixie.toolbar_fraction";
	// And its size: the panel's height, which the desktop tells only once
	// its session runs; till then the button was its own size, and grew or
	// shrank as the desktop showed.
	private static final String KEPT_SIZE = "trixie.toolbar_size";
	private static final String KEPT_WIDTH = "trixie.toolbar_width";
	private static final String KEPT_LEFT = "trixie.toolbar_left";
	private final Listener listener;
	private final android.content.SharedPreferences kept;

	// Where the button belongs by its edge and how far along it is, whatever
	// Android's keyboard covers: { left, top } in its parent, or null.
	private float[] home()
	{
		View parent = (View)container.getParent();
		if (parent == null || menuPlace != null || container.getWidth() == 0)
			return null;
		float pw = parent.getWidth(), ph = parent.getHeight();
		float w = container.getWidth(), h = container.getHeight();
		float along = (snappedEdge == Edge.LEFT || snappedEdge == Edge.RIGHT)
		                  ? insetTop + snappedFraction * (ph - insetTop - insetBottom - h)
		                  : insetLeft + snappedFraction * (pw - insetLeft - insetRight - w);
		float x, y;
		switch (snappedEdge)
		{
			case LEFT:
				x = insetLeft;
				y = along;
				break;
			case RIGHT:
				x = pw - w - insetRight;
				y = along;
				break;
			case TOP:
				x = along;
				y = insetTop;
				break;
			default:
				x = along;
				y = ph - h - insetBottom;
				break;
		}
		x = Math.max(insetLeft, Math.min(x, pw - w - insetRight));
		y = Math.max(insetTop, Math.min(y, ph - h - insetBottom));
		return new float[] { overButton(x, w, pw), y };
	}

	// The panel is put where the toolbar says it is (reportPlace), and its menu
	// button starts after what the panel has before it: the toolbar is that
	// far to the right of the place it reports, where there is room.
	private float overButton(float x, float w, float pw)
	{
		return x + buttonLeft <= pw - w - insetRight ? x + buttonLeft : x;
	}

	/** Tells the listener the button's own place. */
	public void reportPlace()
	{
		float[] at = home();
		View parent = (View)container.getParent();
		if (at == null || parent == null)
			return;
		// the place without what overButton added
		float x = at[0] - buttonLeft;
		if (overButton(x, container.getWidth(), parent.getWidth()) != at[0])
			x = at[0];
		listener.onPlace(snappedEdge.name().toLowerCase(java.util.Locale.ROOT), x, at[1]);
	}

	public FloatingToolbar(Activity activity, Listener listener)
	{
		this.listener = listener;
		kept = androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity);
		container = activity.findViewById(R.id.floating_toolbar_container);
		buttons = activity.findViewById(R.id.floating_toolbar_buttons);
		View.OnTouchListener dragListener = buildDragListener(activity);
		container.setOnTouchListener(dragListener);
		for (int i = 0; i < buttons.getChildCount(); i++)
			buttons.getChildAt(i).setOnTouchListener(dragListener);

		// Android 6 and newer say a mouse button's press and release twice: as
		// a touch, which the listener above takes, and as these, which went on
		// to the desktop below. The menu button of its panel is right there:
		// one click opened the menu and closed it again.
		container.setOnGenericMotionListener((v, e) ->
		    e.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS ||
		    e.getActionMasked() == MotionEvent.ACTION_BUTTON_RELEASE);

		android.widget.ImageView keyboard =
		    activity.findViewById(R.id.floating_toolbar_sys_keyboard);
		keyboardButton = keyboard;
		// the app's own icon, as the desktop's panel has it on its menu button
		keyboard.setImageDrawable(
		    activity.getApplicationInfo().loadIcon(activity.getPackageManager()));
		keyboard.setOnClickListener(ignored -> listener.onMenu());
		// the size it had last, before the desktop says (setPanel)
		int size = kept.getInt(KEPT_SIZE, 0);
		if (size > 0)
		{
			int border = Math.max(1, Math.round(size * 0.1f));
			int width = kept.getInt(KEPT_WIDTH, 0);
			buttonLeft = kept.getInt(KEPT_LEFT, 0);
			size(keyboard, width > 0 ? width : size, size);
			keyboard.setPadding(border, border, border + buttonLeft, border);
		}
		// A long press handled here shows no tooltip, so the button has none.
		keyboard.setOnLongClickListener(ignored -> {
			listener.onToggleKeyboard();
			return true;
		});

		// The toolbar was given another size, over the menu's button or its own
		// again: it is put in its place at that size.
		container.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop,
		                                     oldRight, oldBottom) -> {
			if (menuPlace != null)
			{
				container.setX(menuPlace.left);
				container.setY(menuPlace.top);
			}
			else if (restoring)
			{
				restoring = false;
				resnapToSameEdge();
			}
		});

		ViewTreeObserver vto = container.getViewTreeObserver();
		vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
			@Override public void onGlobalLayout()
			{
				container.getViewTreeObserver().removeOnGlobalLayoutListener(this);
				View parent = (View)container.getParent();
				if (parent == null)
					return;
				positionInitial(parent);
				// the menu was open already as the session came to the screen
				if (menuPlace != null)
				{
					container.setX(menuPlace.left);
					container.setY(menuPlace.top);
				}
				parent.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop,
				                                  oldRight, oldBottom) -> {
					if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop)
						resnapToSameEdge();
				});
			}
		});
	}

	private void positionInitial(View parent)
	{
		// where it was left; the first time, where the image has the panel:
		// at the left end of the top edge
		try
		{
			snappedEdge = Edge.valueOf(kept.getString(KEPT_EDGE, Edge.TOP.name()));
		}
		catch (IllegalArgumentException e)
		{
			snappedEdge = Edge.TOP;
		}
		snappedFraction = Math.max(0f, Math.min(1f, kept.getFloat(KEPT_FRACTION, 0f)));
		int orientation = (snappedEdge == Edge.LEFT || snappedEdge == Edge.RIGHT)
		                      ? LinearLayout.VERTICAL
		                      : LinearLayout.HORIZONTAL;
		container.setOrientation(orientation);
		buttons.setOrientation(orientation);
		float[] at = home();
		if (at != null)
		{
			container.setX(at[0]);
			container.setY(at[1]);
		}
		reportPlace();
	}

	private void resnapToSameEdge()
	{
		View parent = (View)container.getParent();
		if (parent == null)
			return;

		int orientation = (snappedEdge == Edge.LEFT || snappedEdge == Edge.RIGHT)
		                      ? LinearLayout.VERTICAL
		                      : LinearLayout.HORIZONTAL;
		container.setOrientation(orientation);
		buttons.setOrientation(orientation);

		container.post(() -> {
			// over the menu's first button while the menu is open
			if (menuPlace != null)
			{
				container.animate().cancel();
				container.setX(menuPlace.left);
				container.setY(menuPlace.top);
				return;
			}
			float pw = parent.getWidth(), ph = parent.getHeight();
			float w = container.getWidth(), h = container.getHeight();
			float tx, ty;
			switch (snappedEdge)
			{
				case LEFT:
					tx = insetLeft;
					ty = insetTop + snappedFraction * (ph - insetTop - insetBottom - h);
					break;
				case RIGHT:
					tx = pw - w - insetRight;
					ty = insetTop + snappedFraction * (ph - insetTop - insetBottom - h);
					break;
				case TOP:
					tx = insetLeft + snappedFraction * (pw - insetLeft - insetRight - w);
					ty = insetTop;
					break;
				default:
					tx = insetLeft + snappedFraction * (pw - insetLeft - insetRight - w);
					ty = ph - h - bottom();
					break;
			}
			tx = Math.max(insetLeft, Math.min(tx, pw - w - insetRight));
			// its own place, or just above Android's keyboard when that covers it
			ty = Math.max(insetTop, Math.min(ty, ph - h - bottom()));
			container.animate().x(overButton(tx, w, pw)).y(ty).setDuration(250).start();
			reportPlace();
		});
	}

	private View.OnTouchListener buildDragListener(Activity activity)
	{
		int touchSlop = android.view.ViewConfiguration.get(activity).getScaledTouchSlop();
		return new View.OnTouchListener() {
			private float startX, startY, offsetX, offsetY;
			private boolean dragging;

			@Override public boolean onTouch(View v, MotionEvent e)
			{
				switch (e.getActionMasked())
				{
					case MotionEvent.ACTION_DOWN:
						startX = e.getRawX();
						startY = e.getRawY();
						offsetX = container.getX() - startX;
						offsetY = container.getY() - startY;
						dragging = false;
						v.onTouchEvent(e);
						break;
					case MotionEvent.ACTION_MOVE:
						// it is not moved while the menu is open
						if (!dragging && menuPlace == null &&
						    (Math.abs(e.getRawX() - startX) > touchSlop ||
						     Math.abs(e.getRawY() - startY) > touchSlop))
						{
							dragging = true;
							listener.onDrag();
							MotionEvent cancel = MotionEvent.obtain(e);
							cancel.setAction(MotionEvent.ACTION_CANCEL);
							v.onTouchEvent(cancel);
							cancel.recycle();
						}
						if (dragging)
							container.animate()
							    .x(e.getRawX() + offsetX)
							    .y(e.getRawY() + offsetY)
							    .setDuration(0)
							    .start();
						else
							v.onTouchEvent(e);
						break;
					case MotionEvent.ACTION_UP:
					case MotionEvent.ACTION_CANCEL:
						// A tap leaves the button where it is: above Android's
						// keyboard, that is not the place it goes back to.
						if (!dragging)
							v.onTouchEvent(e);
						else
							snap();
						break;
				}
				return true;
			}
		};
	}

	private void snap()
	{
		View parent = (View)container.getParent();
		if (parent == null)
			return;

		float px = container.getX(), py = container.getY();
		float pw = parent.getWidth(), ph = parent.getHeight();
		float cw = container.getWidth(), ch = container.getHeight();

		float dLeft = px - insetLeft;
		float dRight = Math.max(0, pw - px - cw - insetRight);
		float dTop = py - insetTop;
		float dBottom = Math.max(0, ph - py - ch - insetBottom);
		float min = Math.min(Math.min(dLeft, dRight), Math.min(dTop, dBottom));

		if (min == dLeft)
			snappedEdge = Edge.LEFT;
		else if (min == dRight)
			snappedEdge = Edge.RIGHT;
		else if (min == dTop)
			snappedEdge = Edge.TOP;
		else
			snappedEdge = Edge.BOTTOM;

		int orientation = (snappedEdge == Edge.LEFT || snappedEdge == Edge.RIGHT)
		                      ? LinearLayout.VERTICAL
		                      : LinearLayout.HORIZONTAL;
		container.setOrientation(orientation);
		buttons.setOrientation(orientation);

		container.post(() -> {
			float w = container.getWidth(), h = container.getHeight();
			// where it was let go, without what overButton adds again
			float tx = Math.max(insetLeft, container.getX() - buttonLeft), ty = container.getY();
			switch (snappedEdge)
			{
				case LEFT:
					tx = insetLeft;
					break;
				case RIGHT:
					tx = pw - w - insetRight;
					break;
				case TOP:
					ty = insetTop;
					break;
				case BOTTOM:
					ty = ph - h - bottom();
					break;
			}
			tx = Math.max(insetLeft, Math.min(tx, pw - w - insetRight));
			ty = Math.max(insetTop, Math.min(ty, ph - h - bottom()));
			if (snappedEdge == Edge.LEFT || snappedEdge == Edge.RIGHT)
			{
				float available = ph - insetTop - insetBottom - h;
				snappedFraction =
				    available > 0 ? Math.max(0f, Math.min(1f, (ty - insetTop) / available)) : 0.5f;
			}
			else
			{
				float available = pw - insetLeft - insetRight - w;
				snappedFraction =
				    available > 0 ? Math.max(0f, Math.min(1f, (tx - insetLeft) / available)) : 0.5f;
			}
			container.animate().x(overButton(tx, w, pw)).y(ty).setDuration(250).start();
			kept.edit()
			    .putString(KEPT_EDGE, snappedEdge.name())
			    .putFloat(KEPT_FRACTION, snappedFraction)
			    .apply();
			reportPlace();
		});
	}
}
