/*
   Trixie: a drop of water where a finger touches the desktop

   This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0.
   If a copy of the MPL was not distributed with this file, You can obtain one at
   http://mozilla.org/MPL/2.0/.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.freerdp.freerdpcore.R;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Shows where a finger touched the desktop: a tiny drop of water that lands there, a
 * bead with a ring spreading from it, gone in a third of a second. It stays where the
 * finger went down and does not follow a drag.
 * It lies over the desktop (session.xml) and takes no touches: it hears them from the
 * session view through a listener that leaves them to the view, so taps, drags and
 * scrolling work as before. A mouse, a touchpad and a stylus get none; the touch pointer
 * (TouchPointerView), which covers the desktop when it is on, is its own mark.
 */
public class TapFeedbackView extends View
{
	private static final long LIFE = 350;         // milliseconds a drop is seen
	private static final float BEAD_DP = 2.5f;    // the bead's radius as it lands
	private static final float RING_DP = 9;       // the ring's radius as it goes
	private static final float LINE_DP = 1.25f;   // the ring's width as it starts
	private static final int WATER = 0xCCBFE3FF;  // pale blue, 80%
	private static final int GLINT = 0xE6FFFFFF;  // the light on the bead
	private static final int EDGE = 0x66002040;   // a dark edge, seen on white

	private static final class Drop
	{
		final long start;
		final float x, y;

		Drop(long start, float x, float y)
		{
			this.start = start;
			this.x = x;
			this.y = y;
		}
	}

	private final ArrayList<Drop> drops = new ArrayList<>();
	private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final int[] here = new int[2];
	private final int[] there = new int[2];
	private final float density;

	public TapFeedbackView(Context context)
	{
		this(context, null);
	}

	public TapFeedbackView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		density = context.getResources().getDisplayMetrics().density;
		fill.setStyle(Paint.Style.FILL);
		ring.setStyle(Paint.Style.STROKE);
		setClickable(false);
		setFocusable(false);
		setWillNotDraw(false);
	}

	@Override protected void onAttachedToWindow()
	{
		super.onAttachedToWindow();
		View session = getRootView().findViewById(R.id.sessionView);
		if (session != null)
			session.setOnTouchListener((view, event) -> {
				touched(view, event);
				return false;
			});
	}

	@Override protected void onDetachedFromWindow()
	{
		View session = getRootView().findViewById(R.id.sessionView);
		if (session != null)
			session.setOnTouchListener(null);
		drops.clear();
		super.onDetachedFromWindow();
	}

	private void touched(View view, MotionEvent event)
	{
		int action = event.getActionMasked();
		if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN)
			return;
		int index = event.getActionIndex();
		// a finger; older Android and some touch screens say "unknown" for one
		int tool = event.getToolType(index);
		if (tool != MotionEvent.TOOL_TYPE_FINGER && tool != MotionEvent.TOOL_TYPE_UNKNOWN)
			return;
		// the session view is scaled and scrolled: where the finger is on the screen, from
		// where the view is on it, then where that is on this view
		view.getLocationOnScreen(there);
		getLocationOnScreen(here);
		drops.add(new Drop(SystemClock.uptimeMillis(),
		                   there[0] - here[0] + event.getX(index) * view.getScaleX(),
		                   there[1] - here[1] + event.getY(index) * view.getScaleY()));
		postInvalidateOnAnimation();
	}

	@Override protected void onDraw(Canvas canvas)
	{
		super.onDraw(canvas);
		long now = SystemClock.uptimeMillis();
		for (Iterator<Drop> i = drops.iterator(); i.hasNext();)
		{
			Drop drop = i.next();
			float t = (now - drop.start) / (float)LIFE;
			if (t >= 1)
			{
				i.remove();
				continue;
			}
			// the ring: fast at first, then slowing, thinner and fainter as it spreads
			float out = 1 - (1 - t) * (1 - t);
			float radius = (BEAD_DP + (RING_DP - BEAD_DP) * out) * density;
			float width = LINE_DP * (1 - 0.6f * t) * density;
			ring.setStrokeWidth(width + density);
			ring.setColor(withAlpha(EDGE, 1 - t));
			canvas.drawCircle(drop.x, drop.y, radius, ring);
			ring.setStrokeWidth(width);
			ring.setColor(withAlpha(WATER, 1 - t));
			canvas.drawCircle(drop.x, drop.y, radius, ring);
			// the bead: it sinks in the first half, a point of light up and left of its middle
			float bead = Math.max(0, 1 - 2 * t);
			if (bead > 0)
			{
				float r = BEAD_DP * (0.6f + 0.4f * bead) * density;
				fill.setColor(withAlpha(EDGE, bead));
				canvas.drawCircle(drop.x, drop.y, r + 0.5f * density, fill);
				fill.setColor(withAlpha(WATER, bead));
				canvas.drawCircle(drop.x, drop.y, r, fill);
				fill.setColor(withAlpha(GLINT, bead));
				canvas.drawCircle(drop.x - r * 0.3f, drop.y - r * 0.3f, r * 0.3f, fill);
			}
		}
		if (!drops.isEmpty())
			postInvalidateOnAnimation();
	}

	private static int withAlpha(int color, float part)
	{
		int alpha = Math.round((color >>> 24) * part);
		return (alpha << 24) | (color & 0xFFFFFF);
	}
}
