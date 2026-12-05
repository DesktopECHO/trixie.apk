/*
   Trixie: the surface DirectDisplay draws the desktop on

   It lies under the session view and has its size: the desktop's, times the
   zoom. Its buffer has the desktop's own size, and Android scales it.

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
		    getMeasuredHeight() != sessionView.getScaledHeight())
			requestLayout();
	}

	@Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec)
	{
		if (sessionView == null)
			setMeasuredDimension(0, 0);
		else
			setMeasuredDimension(sessionView.getScaledWidth(), sessionView.getScaledHeight());
	}
}
