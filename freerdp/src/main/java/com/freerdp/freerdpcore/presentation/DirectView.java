/*
   Trixie: the surface DirectDisplay draws the desktop on

   It lies under the session view and has its size, the desktop's times the
   zoom, or is higher: its buffer has the desktop's own size, and Android
   scales it by the zoom.

   Higher while the desktop is less high than it was at the same width, as it
   is while Android's keyboard is open and the desktop ends at it. The
   library then draws the desktop at the top of buffers of the size before
   (the canvas, contrib/fb/trixie-fb.c) and this view keeps that size, times
   the zoom. The desktop's new size reaches the session view, from xrdp, and
   the picture of that size reaches the library at different moments: were
   the view the session view's size and the buffer the picture's, Android
   would stretch the one to the other between the two. As it is neither
   changes size. The part under the session view is laid out but not
   measured, so the views around it are placed as without it; the keyboard is
   over it.

   Android measures a view again only when the view asks or its parent offers
   another size, and this view's size comes from neither: so it asks whenever
   the session view's place changes, as it does when the desktop takes another
   size (a rotation) or the zoom changes.
*/

package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.util.AttributeSet;
import android.view.SurfaceView;

public class DirectView extends SurfaceView
{
	private SessionView sessionView;

	public DirectView(Context context, AttributeSet attrs)
	{
		super(context, attrs);
	}

	void setSessionView(SessionView sessionView)
	{
		this.sessionView = sessionView;
		sessionView.addOnLayoutChangeListener(
		    (v, l, t, r, b, ol, ot, or, ob) -> post(this::followSessionView));
	}

	private void followSessionView()
	{
		if (getMeasuredWidth() != sessionView.getScaledWidth() ||
		    getMeasuredHeight() != sessionView.getScaledHeight() ||
		    (canvasWidth > 0 &&
		     (getWidth() != scaled(canvasWidth) || getHeight() != scaled(canvasHeight))))
			requestLayout();
	}

	// the size of the buffers the library draws on, in the desktop's pixels: 0 before it
	// said
	private int canvasWidth, canvasHeight;

	void setCanvas(int width, int height)
	{
		if (width == canvasWidth && height == canvasHeight)
			return;
		canvasWidth = width;
		canvasHeight = height;
		requestLayout();
	}

	private int scaled(int length)
	{
		return (int)(length * sessionView.getZoom());
	}

	@Override public void layout(int l, int t, int r, int b)
	{
		if (sessionView != null && canvasWidth > 0)
			super.layout(l, t, l + scaled(canvasWidth), t + scaled(canvasHeight));
		else
			super.layout(l, t, r, b);
	}

	@Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec)
	{
		if (sessionView == null)
			setMeasuredDimension(0, 0);
		else
			setMeasuredDimension(sessionView.getScaledWidth(), sessionView.getScaledHeight());
	}
}
