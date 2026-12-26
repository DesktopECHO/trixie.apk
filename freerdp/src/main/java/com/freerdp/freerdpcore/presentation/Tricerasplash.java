package com.freerdp.freerdpcore.presentation;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.freerdp.freerdpcore.R;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Trixie: the tricerasplash. The blue triceratops on black, in the top third of the
 * screen, and under it, in the middle of the screen's width, what the app's console says as the container starts: white on
 * black with the console's marks in their colours, no frame, in the console's font and
 * size, from its top line down, and its last lines once they no longer fit.
 *
 * It is on the screen from the start of the container until the desktop has appeared:
 * over the app's own screen while the container starts (MainActivity), as Trixie
 * Launcher's home screen (HomeActivity), and over the desktop's client until the desktop
 * is there (SessionActivity.splashWatch). The app's Logger gives it the console's text
 * (setConsole), which every one on the screen shows.
 */
public class Tricerasplash extends FrameLayout
{
	private static final Handler ui = new Handler(Looper.getMainLooper());
	private static final List<WeakReference<Tricerasplash>> shown = new ArrayList<>();
	private static CharSequence console = "";
	private static float consoleSp = 12f;
	private static boolean consoleShown;
	// the whole console, not only what follows FIRST_AFTER: as the container stops
	private static boolean wholeConsole;
	// the console is shown from the line after the last one that has this
	private static final String FIRST_AFTER = "core/net";
	// the line the app's console opens a stop with, not shown as it stops
	private static final String STOP_MARK = ">>> stop";
	// the line the app's console opens a start with, not shown as it starts
	private static final String START_MARK = ">>> start";
	// the line the app's console closes a start with, not shown
	private static final String START_END = "<<< start";

	private final FrameLayout content;
	private final ImageView logo;
	private final TextView text;
	private final int logoSize, gap;

	public Tricerasplash(Context context)
	{
		this(context, null);
	}

	public Tricerasplash(Context context, AttributeSet attrs)
	{
		super(context, attrs);
		setBackgroundColor(Color.BLACK);
		// nothing under it is touched
		setClickable(true);
		float dp = getResources().getDisplayMetrics().density;

		content = new FrameLayout(context);
		addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

		// the triceratops a centimetre above the middle of the screen's top third; the console's text
		// at the foot of the screen, in the room from just under the triceratops
		// down, its block in the middle of the screen's width
		// (place(), as the screen's size and this view's place are known)
		logo = new ImageView(context);
		logo.setImageResource(R.drawable.tricerasplash);
		logo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
		logoSize = Math.round(96 * dp);
		content.addView(logo, new LayoutParams(logoSize, logoSize, Gravity.CENTER_HORIZONTAL | Gravity.TOP));

		text = new TextView(context);
		text.setTypeface(Typeface.MONOSPACE);
		text.setTextColor(Color.WHITE);
		text.setTextSize(TypedValue.COMPLEX_UNIT_SP, consoleSp);
		// a line too long for the screen is cut at its edge, not folded
		text.setHorizontallyScrolling(true);
		// its lines at the foot of its room: the last line stays where it is, at
		// the foot of the screen, and the lines before it go up as more come
		text.setGravity(Gravity.BOTTOM);
		int pad = Math.round(10 * dp);
		// room under it: the text ends above the screen's rounded corners and a
		// navigation bar that shows over it
		text.setPadding(pad, 0, pad, Math.round(6.4f * dp));
		gap = Math.round(12 * dp);
		content.addView(text, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT,
		                                       Gravity.CENTER_HORIZONTAL | Gravity.TOP));
	}

	// The triceratops is at one place on the screen, whichever activity shows
	// this and whatever that one leaves for it: under a title bar, beside or
	// under Android's bars, or on the whole screen. So its place is told from
	// the whole screen's size, and from where this view is on the screen.
	private void place()
	{
		android.graphics.Point screen = new android.graphics.Point();
		((android.view.WindowManager)getContext().getSystemService(Context.WINDOW_SERVICE))
		    .getDefaultDisplay()
		    .getRealSize(screen);
		int[] here = new int[2];
		getLocationOnScreen(here);
		// a centimetre above the middle of the screen's top third
		int up = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, 10,
		                                              getResources().getDisplayMetrics()));
		int top = Math.max(Math.max(screen.y / 6 - logoSize / 2 - up, gap) - here[1], 0);
		// the middle of the screen's width
		float aside = screen.x / 2f - (here[0] + getWidth() / 2f);
		if (logo.getTranslationX() != aside)
			logo.setTranslationX(aside);
		LayoutParams at = (LayoutParams)logo.getLayoutParams();
		if (at.topMargin == top && placed)
			return;
		placed = true;
		at.topMargin = top;
		logo.setLayoutParams(at);
		at = (LayoutParams)text.getLayoutParams();
		at.topMargin = top + logoSize + gap;
		text.setLayoutParams(at);
		post(this::fill);
	}

	private boolean placed;

	/** The triceratops and the console's text, or the black alone. */
	public void setContentShown(boolean on)
	{
		content.setVisibility(on ? VISIBLE : INVISIBLE);
	}

	/**
	 * The console's text, with its marks in colour as the app's console has them, from any
	 * thread: every tricerasplash on the screen shows it.
	 */
	public static void setConsole(final CharSequence log)
	{
		ui.post(() -> {
			console = log == null ? "" : log;
			for (Iterator<WeakReference<Tricerasplash>> i = shown.iterator(); i.hasNext();)
			{
				Tricerasplash splash = i.next().get();
				if (splash == null)
					i.remove();
				else
					splash.fill();
			}
		});
	}

	/**
	 * Whether the console's text is shown: from the start of the container until the
	 * desktop's client opens (SessionActivity), whose splash is the triceratops alone.
	 */
	public static void setConsoleShown(final boolean on)
	{
		ui.removeCallbacks(hideConsole);
		ui.post(() -> {
			consoleShown = on;
			wholeConsole = false;
			for (WeakReference<Tricerasplash> each : shown)
			{
				Tricerasplash splash = each.get();
				if (splash != null)
					splash.fill();
			}
		});
	}

	private static final Runnable hideConsole = () -> setConsoleShown(false);

	/**
	 * The console's text is shown from its first line, not from the start's "core/net"
	 * line: as the container stops before Android powers off or restarts (PowerActivity),
	 * with the console cleared first.
	 */
	public static void showWholeConsole()
	{
		ui.removeCallbacks(hideConsole);
		ui.post(() -> {
			consoleShown = true;
			wholeConsole = true;
			for (WeakReference<Tricerasplash> each : shown)
			{
				Tricerasplash splash = each.get();
				if (splash != null)
					splash.fill();
			}
		});
	}

	/**
	 * The console's text goes ms from now, unless the client has opened by then and taken
	 * it away (a start that did not open the desktop), or a new start shows it again.
	 */
	public static void hideConsoleAfter(long ms)
	{
		ui.removeCallbacks(hideConsole);
		ui.postDelayed(hideConsole, ms);
	}

	// shown only with Trixie.apk Launcher (the app sets it from its setting)
	private static volatile boolean enabled;

	/**
	 * Whether the tricerasplash is shown at all: only while Trixie.apk is
	 * Android's home screen (Trixie.apk Launcher). Without it the app's
	 * screen, the desktop's client and a power-off show none.
	 */
	public static void setWanted(boolean on)
	{
		enabled = on;
	}

	public static boolean isWanted()
	{
		return enabled;
	}

	/** The console's text size, in sp, for the ones made after this. */
	public static void setConsoleSize(float sp)
	{
		consoleSp = sp;
	}

	// the last lines, as many as there is room for
	private void fill()
	{
		// The lines start at the console's top and go down, as the container
		// starts and as it stops.
		int gravity = Gravity.TOP;
		if (text.getGravity() != (gravity | Gravity.START))
			text.setGravity(gravity);
		int room = text.getHeight() - text.getPaddingBottom();
		int line = text.getLineHeight();
		if (room <= 0 || line <= 0 || !consoleShown)
		{
			text.setText("");
			return;
		}
		// one line fewer than fit: the last one is never cut by the screen's edge
		int lines = Math.max(room / line - 1, 1);
		int end = console.length();
		while (end > 0 && console.charAt(end - 1) == '\n')
			end--;
		// the start's closing "<<< start" line is not shown
		if (!wholeConsole)
		{
			int last = console.subSequence(0, end).toString().lastIndexOf('\n') + 1;
			if (console.subSequence(last, end).toString().contains(START_END))
			{
				end = last;
				while (end > 0 && console.charAt(end - 1) == '\n')
					end--;
			}
		}
		String log = console.subSequence(0, end).toString();
		// From the line after the console's first one, the stop's ">>> stop"
		// or the start's ">>> start": the console is cleared before either.
		// A start on a console that was not cleared (the boot's) shows from
		// the line after its "core/net" one.
		int first = -1;
		// its first line, with the time before it when the console shows it
		int nl = log.indexOf('\n');
		String opens = nl < 0 ? log : log.substring(0, nl);
		if (opens.contains(STOP_MARK) || opens.contains(START_MARK))
		{
			if (nl < 0)
			{
				text.setText("");
				return;
			}
			first = nl;
		}
		else if (!wholeConsole)
		{
			first = log.lastIndexOf(FIRST_AFTER);
			first = first < 0 ? -1 : log.indexOf('\n', first);
			if (first < 0)
			{
				text.setText("");
				return;
			}
		}
		int from = end;
		for (int n = 0; n < lines && from > first; n++)
			from = log.lastIndexOf('\n', from - 1);
		from = Math.max(from, first);
		text.setText(from + 1 >= end ? "" : console.subSequence(from + 1, end));
	}

	@Override protected void onAttachedToWindow()
	{
		super.onAttachedToWindow();
		shown.add(new WeakReference<>(this));
	}

	@Override protected void onDetachedFromWindow()
	{
		for (Iterator<WeakReference<Tricerasplash>> i = shown.iterator(); i.hasNext();)
		{
			Tricerasplash splash = i.next().get();
			if (splash == null || splash == this)
				i.remove();
		}
		super.onDetachedFromWindow();
	}

	@Override protected void onLayout(boolean changed, int left, int top, int right, int bottom)
	{
		super.onLayout(changed, left, top, right, bottom);
		// after this layout: where the view is on the screen is known then,
		// and place() asks for another only when the place changed
		post(this::place);
	}
}
