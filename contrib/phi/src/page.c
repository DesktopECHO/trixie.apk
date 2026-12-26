/* SPDX-License-Identifier: GPL-3.0-only
 * The menu's page for one or two Pi-holes: a switch and pauses for the
 * blocking, the totals, the last 24 hours, who and what, and the latest
 * queries. What it shows and what it calls it are from Pi-hole's own web pages.
 *
 * Copyright (C) 2026 DesktopECHO */

#include "page.h"

#include <gio/gdesktopappinfo.h>
#include <string.h>

/* as wide as this it has the room for things side by side */
#define WIDE 640
/* a bar of the chart, in pixels, and the empty part of it */
#define BAR 7
#define BAR_GAP 1

#define PERMITTED "#4c9f64"
#define BLOCKED "#e0584f"
#define DEVICES "#4a90d2"
#define SHARE "#dba03c"

/* no colours of its own for text and grounds: the theme may be light */
static const char css[] =
    ".phi-card { background-color: alpha(@theme_fg_color, 0.07); border: 1px solid alpha(@theme_fg_color, 0.08);"
    "  border-radius: 9px; padding: 10px 13px; }"
    ".phi-state { font-size: 1.4em; font-weight: bold; }"
    ".phi-number { font-size: 1.7em; font-weight: bold; }"
    ".phi-heading { font-weight: bold; }"
    ".phi-small { font-size: 0.88em; opacity: 0.7; }"
    ".phi-problem { font-size: 1.15em; }"
    ".phi-page button { padding: 7px 10px; }"
    /* the switch about 1.8 times the theme's (28 by 50 pixels there) */
    ".phi-toggle { padding: 6px; border-radius: 25px; }"
    ".phi-toggle slider { min-width: 36px; min-height: 36px; }"
    /* the Pi-hole not shown, of the two */
    ".phi-page .linked button:not(:checked) { opacity: 0.45; }";

enum
{
  QUERIES,
  REFUSED,
  PERCENT,
  DOMAINS,
  N_TILES
};

static const struct
{
  const char *name, *colour;
} tiles[N_TILES] = {
  { "Total queries", DEVICES },
  { "Queries blocked", BLOCKED },
  { "Percentage blocked", SHARE },
  { "Domains on lists", PERMITTED },
};

static const struct
{
  const char *name;
  int seconds;
} pauses[] = { { "5 min", 300 }, { "30 min", 1800 }, { "2 hours", 7200 } };

/* one of the five most */
typedef struct
{
  GtkWidget *name, *bar, *count;
  double part;
  const char *colour;
} Top;

typedef struct
{
  GtkWidget *mark, *domain, *client, *time;
} Line;

struct _Page
{
  PageCalls calls;
  Pihole *piholes[2];
  int count, shown;
  gboolean sensors;
  gboolean updating;
  gboolean recent; /* the latest queries show */
  gboolean wide;
  guint arrange, clock, measure;

  GtkWidget *scroll, *box;
  GtkWidget *chooser, *names[2];
  GtkWidget *problem, *trouble;
  GtkWidget *numbers, *head, *toggle, *state, *about;
  GtkWidget *pause, *resume;
  GtkWidget *totals, *tile[N_TILES], *total[N_TILES];
  GtkWidget *chart, *unit;
  GtkWidget *tops, *cards[2];
  Top top[2][PIHOLE_TOPS];
  GtkWidget *none[2];
  GtkWidget *actions, *action[4];
  GtkWidget *queries, *lines, *no_queries;
  GPtrArray *line; /* of Line */
};

static Pihole *
current (Page *page)
{
  return page->piholes[page->shown];
}

/* Small things */

static void
add_class (GtkWidget *widget, const char *name)
{
  gtk_style_context_add_class (gtk_widget_get_style_context (widget), name);
}

static GtkWidget *
label_new (const char *text, float align, const char *class)
{
  GtkWidget *label = gtk_label_new (text);
  gtk_label_set_xalign (GTK_LABEL (label), align);
  if (class)
    add_class (label, class);
  return label;
}

/* the keyboard stays with the menu's search field */
static GtkWidget *
button_new (const char *text, GCallback clicked, gpointer data)
{
  GtkWidget *button = gtk_button_new_with_label (text);
  gtk_widget_set_focus_on_click (button, FALSE);
  gtk_label_set_ellipsize (GTK_LABEL (gtk_bin_get_child (GTK_BIN (button))), PANGO_ELLIPSIZE_END);
  if (clicked)
    g_signal_connect_swapped (button, "clicked", clicked, data);
  return button;
}

static GtkWidget *
card_new (int spacing)
{
  GtkWidget *card = gtk_box_new (GTK_ORIENTATION_VERTICAL, spacing);
  add_class (card, "phi-card");
  return card;
}

static GtkWidget *
grid_new (int spacing)
{
  GtkWidget *grid = gtk_grid_new ();
  g_object_set (grid, "column-spacing", spacing, "row-spacing", spacing, NULL);
  return grid;
}

/* a widget of a grid that is moved as the page is wide or narrow */
static void
place (GtkWidget *grid, GtkWidget *child, int left, int top, int width)
{
  gtk_container_child_set (GTK_CONTAINER (grid), child, "left-attach", left, "top-attach", top, "width", width, NULL);
}

/* 12345 as 12,345; other text as it is */
static char *
grouped (const char *text)
{
  GString *s = g_string_new (text);

  if (*text && strspn (text, "0123456789") == s->len)
    for (gssize at = (gssize) s->len - 3; at > 0; at -= 3)
      g_string_insert_c (s, at, ',');
  return g_string_free (s, FALSE);
}

static char *
grouped_number (gint64 number)
{
  g_autofree char *text = g_strdup_printf ("%" G_GINT64_FORMAT, number);
  return grouped (text);
}

static char *
clock_time (gint64 time, const char *format)
{
  g_autoptr (GDateTime) local = g_date_time_new_from_unix_local (time);
  return local ? g_date_time_format (local, format) : g_strdup ("");
}

static void
set_colour (cairo_t *cr, const char *name)
{
  GdkRGBA colour;
  gdk_rgba_parse (&colour, name);
  gdk_cairo_set_source_rgba (cr, &colour);
}

/* The last 24 hours */

/* As many of Pi-hole's ten minutes to a bar as leave it its width: a number
 * that an hour can be divided by. */
static int
spans_per_bar (int spans, int width)
{
  static const int each[] = { 1, 2, 3, 6, 12 };
  for (guint i = 0; i < G_N_ELEMENTS (each); i++)
    if (spans <= each[i] * (width / BAR))
      return each[i];
  return 24;
}

static const GArray *
history (Page *page)
{
  const PiholeDetails *details = page->count ? pihole_details (current (page)) : NULL;
  return details && details->history->len ? details->history : NULL;
}

/* bar number i: spans from the newest one back */
static PiholeSpan
sum (const GArray *spans, int each, int i)
{
  PiholeSpan all = { 0 };
  int end = (int) spans->len - i * each;

  for (int s = MAX (end - each, 0); s < end; s++)
    {
      PiholeSpan *span = &g_array_index (spans, PiholeSpan, s);
      if (!all.time)
        all.time = span->time;
      all.total += span->total;
      all.blocked += span->blocked;
    }
  return all;
}

/* where the chart's parts are: the numbers on its left, the hours below */
typedef struct
{
  int left, top, width, height; /* of the bars */
  int each, bars;               /* Pi-hole's ten minutes to a bar, and the bars */
  int step, steps;              /* the numbers: 0, step, ... steps * step */
} Plot;

/* round numbers, at most five of them, that end at or above the highest bar */
static void
scale (Plot *plot, int most)
{
  static const int rounds[] = { 1, 2, 5 };

  plot->step = 1;
  for (int ten = 1, i = 0; most > 4 * plot->step && ten < 100000000; i++)
    {
      if (i == 3)
        {
          i = 0;
          ten *= 10;
        }
      plot->step = rounds[i] * ten;
    }
  plot->steps = MAX ((most + plot->step - 1) / plot->step, 1);
}

static Plot
lay_out (GtkWidget *area, PangoLayout *layout, const GArray *spans)
{
  Plot plot = { 0 };
  int width = gtk_widget_get_allocated_width (area), text_width, text_height, most = 0;
  g_autofree char *highest = NULL;

  /* a bar is as many minutes with the numbers beside it as without */
  plot.each = spans ? spans_per_bar (spans->len, width) : 1;
  plot.bars = spans ? (spans->len + plot.each - 1) / plot.each : 0;
  for (int i = 0; i < plot.bars; i++)
    most = MAX (most, sum (spans, plot.each, i).total);
  scale (&plot, most);
  highest = grouped_number ((gint64) plot.step * plot.steps);
  pango_layout_set_text (layout, highest, -1);
  pango_layout_get_pixel_size (layout, &text_width, &text_height);
  plot.left = text_width + 8;
  plot.top = text_height / 2;
  plot.width = MAX (width - plot.left, 1);
  plot.height = MAX (gtk_widget_get_allocated_height (area) - plot.top - text_height - 4, 1);
  return plot;
}

static void
draw_hours (cairo_t *cr, PangoLayout *layout, const Plot *plot, const GArray *spans)
{
  gint64 first = g_array_index (spans, PiholeSpan, 0).time;
  gint64 last = g_array_index (spans, PiholeSpan, spans->len - 1).time + 600;
  int text_width, hours, y = plot->top + plot->height + 4;
  double now;

  pango_layout_set_text (layout, "00:00", -1);
  pango_layout_get_pixel_size (layout, &text_width, NULL);
  hours = plot->width / 8 > text_width * 3 / 2 ? 3 : 6;
  pango_layout_set_text (layout, "now", -1);
  pango_layout_get_pixel_size (layout, &text_width, NULL);
  now = plot->left + plot->width - text_width;
  cairo_move_to (cr, now, y);
  pango_cairo_show_layout (cr, layout);
  for (guint i = 0; i < spans->len; i++)
    {
      gint64 time = g_array_index (spans, PiholeSpan, i).time;
      g_autoptr (GDateTime) local = g_date_time_new_from_unix_local (time);
      g_autofree char *text = NULL;
      double x;
      if (!local || last <= first || g_date_time_get_hour (local) % hours || g_date_time_get_minute (local) >= 10)
        continue;
      text = g_date_time_format (local, "%H:%M");
      pango_layout_set_text (layout, text, -1);
      pango_layout_get_pixel_size (layout, &text_width, NULL);
      x = plot->left + (double) (time - first) / (last - first) * plot->width - text_width / 2.0;
      if (x < plot->left || x + text_width + 6 > now)
        continue;
      cairo_move_to (cr, x, y);
      pango_cairo_show_layout (cr, layout);
    }
}

static gboolean
draw_chart (GtkWidget *area, cairo_t *cr, Page *page)
{
  const GArray *spans = history (page);
  GtkStyleContext *style = gtk_widget_get_style_context (area);
  g_autoptr (PangoLayout) layout = gtk_widget_create_pango_layout (area, NULL);
  Plot plot = lay_out (area, layout, spans);
  double bar = plot.bars ? (double) plot.width / plot.bars : 0, unit = (double) plot.height / (plot.step * plot.steps);
  int bottom = plot.top + plot.height;
  GdkRGBA ink;

  gtk_style_context_get_color (style, gtk_style_context_get_state (style), &ink);
  for (int i = 0; i <= plot.steps; i++)
    {
      int y = bottom - plot.height * i / plot.steps;
      ink.alpha = i ? 0.12 : 0.35;
      gdk_cairo_set_source_rgba (cr, &ink);
      cairo_rectangle (cr, plot.left, y, plot.width, 1);
      cairo_fill (cr);
      if (spans)
        {
          g_autofree char *text = grouped_number ((gint64) plot.step * i);
          int text_width, text_height;
          pango_layout_set_text (layout, text, -1);
          pango_layout_get_pixel_size (layout, &text_width, &text_height);
          ink.alpha = 0.7;
          gdk_cairo_set_source_rgba (cr, &ink);
          cairo_move_to (cr, plot.left - 8 - text_width, y - text_height / 2);
          pango_cairo_show_layout (cr, layout);
        }
    }
  if (!spans)
    return FALSE;

  draw_hours (cr, layout, &plot, spans);
  for (int i = 0; i < plot.bars; i++)
    {
      PiholeSpan all = sum (spans, plot.each, i);
      double left = plot.left + plot.width - (i + 1) * bar;
      double full = all.total * unit, blocked = MIN (all.blocked, all.total) * unit;

      /* one query among thousands still shows */
      if (all.total)
        full = MAX (full, 1);
      if (all.blocked)
        blocked = CLAMP (blocked, 1, full);
      set_colour (cr, PERMITTED);
      cairo_rectangle (cr, left, bottom - full + blocked, bar - BAR_GAP, full - blocked);
      cairo_fill (cr);
      set_colour (cr, BLOCKED);
      cairo_rectangle (cr, left, bottom - full, bar - BAR_GAP, blocked);
      cairo_fill (cr);
    }
  return FALSE;
}

static gboolean
chart_tip (GtkWidget *area, int x, int y, gboolean keyboard, GtkTooltip *tip, Page *page)
{
  const GArray *spans = history (page);
  g_autoptr (PangoLayout) layout = gtk_widget_create_pango_layout (area, NULL);
  Plot plot = lay_out (area, layout, spans);
  g_autofree char *from = NULL, *to = NULL, *text = NULL;
  PiholeSpan all;

  x -= plot.left;
  if (!spans || keyboard || x < 0 || x >= plot.width)
    return FALSE;
  all = sum (spans, plot.each, (int) ((double) (plot.width - 1 - x) * plot.bars / plot.width));
  from = clock_time (all.time, "%H:%M");
  to = clock_time (all.time + plot.each * 600, "%H:%M");
  text = g_strdup_printf ("%s to %s\n%d permitted, %d blocked", from, to, MAX (all.total - all.blocked, 0), all.blocked);
  gtk_tooltip_set_text (tip, text);
  return TRUE;
}

/* what the chart counts: a bar is more minutes on a narrow screen */
static void
show_unit (Page *page)
{
  const GArray *spans = history (page);
  int minutes = 10 * (spans ? spans_per_bar (spans->len, gtk_widget_get_allocated_width (page->chart)) : 1);
  g_autofree char *text = minutes < 60    ? g_strdup_printf ("Queries per %d minutes", minutes)
                          : minutes == 60 ? g_strdup ("Queries per hour")
                                          : g_strdup_printf ("Queries per %d hours", minutes / 60);
  gtk_label_set_text (GTK_LABEL (page->unit), text);
}

static gboolean
unit_later (gpointer data)
{
  Page *page = data;
  page->measure = 0;
  show_unit (page);
  return G_SOURCE_REMOVE;
}

/* a label is not changed while the page is laid out */
static void
chart_sized (Page *page)
{
  if (!page->measure)
    page->measure = g_idle_add (unit_later, page);
}

/* The five most */

static gboolean
draw_bar (GtkWidget *area, cairo_t *cr, Top *top)
{
  int width = gtk_widget_get_allocated_width (area), y = gtk_widget_get_allocated_height (area) / 2;
  GtkStyleContext *style = gtk_widget_get_style_context (area);
  GdkRGBA ink;

  gtk_style_context_get_color (style, gtk_style_context_get_state (style), &ink);
  ink.alpha = 0.12;
  cairo_set_line_width (cr, 6);
  cairo_set_line_cap (cr, CAIRO_LINE_CAP_ROUND);
  gdk_cairo_set_source_rgba (cr, &ink);
  cairo_move_to (cr, 3, y);
  cairo_line_to (cr, width - 3, y);
  cairo_stroke (cr);
  set_colour (cr, top->colour);
  cairo_move_to (cr, 3, y);
  cairo_line_to (cr, 3 + (width - 6) * top->part, y);
  cairo_stroke (cr);
  return FALSE;
}

static GtkWidget *
tops_new (Page *page, int which, const char *title, const char *colour)
{
  GtkWidget *card = card_new (6), *grid = grid_new (7);

  gtk_container_add (GTK_CONTAINER (card), label_new (title, 0, "phi-heading"));
  page->none[which] = label_new ("None yet", 0, "phi-small");
  gtk_container_add (GTK_CONTAINER (card), page->none[which]);
  g_object_set (grid, "column-spacing", 12, NULL);
  for (int i = 0; i < PIHOLE_TOPS; i++)
    {
      Top *top = &page->top[which][i];
      top->colour = colour;
      top->name = label_new (NULL, 0, NULL);
      g_object_set (top->name, "ellipsize", PANGO_ELLIPSIZE_MIDDLE, "width-chars", 19, "max-width-chars", 19, NULL);
      top->bar = gtk_drawing_area_new ();
      gtk_widget_set_hexpand (top->bar, TRUE);
      gtk_widget_set_size_request (top->bar, 24, -1);
      g_signal_connect (top->bar, "draw", G_CALLBACK (draw_bar), top);
      top->count = label_new (NULL, 1, NULL);
      gtk_label_set_width_chars (GTK_LABEL (top->count), 5);
      gtk_grid_attach (GTK_GRID (grid), top->name, 0, i, 1, 1);
      gtk_grid_attach (GTK_GRID (grid), top->bar, 1, i, 1, 1);
      gtk_grid_attach (GTK_GRID (grid), top->count, 2, i, 1, 1);
    }
  gtk_container_add (GTK_CONTAINER (card), grid);
  gtk_widget_set_hexpand (card, TRUE);
  return card;
}

static void
show_tops (Page *page, int which, const PiholeTop *tops)
{
  for (int i = 0; i < PIHOLE_TOPS; i++)
    {
      Top *top = &page->top[which][i];
      gboolean there = tops && tops[i].name;
      if (there)
        {
          g_autofree char *count = grouped_number (tops[i].count);
          gtk_label_set_text (GTK_LABEL (top->name), tops[i].name);
          gtk_widget_set_tooltip_text (top->name, tops[i].name);
          gtk_label_set_text (GTK_LABEL (top->count), count);
          top->part = tops[0].count ? (double) tops[i].count / tops[0].count : 0;
          gtk_widget_queue_draw (top->bar);
        }
      gtk_widget_set_visible (top->name, there);
      gtk_widget_set_visible (top->bar, there);
      gtk_widget_set_visible (top->count, there);
    }
  gtk_widget_set_visible (page->none[which], tops && !tops[0].name);
}

/* The latest queries */

static Line *
line_new (Page *page, int i)
{
  Line *line = g_new0 (Line, 1);
  GtkWidget *text = gtk_box_new (GTK_ORIENTATION_VERTICAL, 0);

  line->mark = label_new (NULL, 0, "phi-small");
  line->domain = label_new (NULL, 0, NULL);
  line->client = label_new (NULL, 0, "phi-small");
  line->time = label_new (NULL, 1, "phi-small");
  g_object_set (line->domain, "ellipsize", PANGO_ELLIPSIZE_MIDDLE, "hexpand", TRUE, NULL);
  g_object_set (line->client, "ellipsize", PANGO_ELLIPSIZE_END, NULL);
  gtk_container_add (GTK_CONTAINER (text), line->domain);
  gtk_container_add (GTK_CONTAINER (text), line->client);
  gtk_grid_attach (GTK_GRID (page->lines), text, 0, i, 1, 1);
  gtk_grid_attach (GTK_GRID (page->lines), line->mark, 1, i, 1, 1);
  gtk_grid_attach (GTK_GRID (page->lines), line->time, 2, i, 1, 1);
  gtk_widget_show_all (text);
  gtk_widget_show (line->mark);
  gtk_widget_show (line->time);
  return line;
}

static void
show_queries (Page *page)
{
  GPtrArray *queries = pihole_queries (current (page));
  guint count = queries ? queries->len : 0;

  while (page->line->len < count)
    g_ptr_array_add (page->line, line_new (page, page->line->len));
  for (guint i = 0; i < page->line->len; i++)
    {
      Line *line = g_ptr_array_index (page->line, i);
      GtkWidget *text = gtk_widget_get_parent (line->domain);
      if (i < count)
        {
          PiholeQuery *q = g_ptr_array_index (queries, i);
          g_autofree char *time = clock_time (q->time, "%H:%M:%S");
          gtk_label_set_text (GTK_LABEL (line->domain), q->domain ? q->domain : "");
          gtk_widget_set_tooltip_text (line->domain, q->domain);
          gtk_label_set_text (GTK_LABEL (line->client), q->client ? q->client : "");
          gtk_label_set_markup (GTK_LABEL (line->mark), q->blocked ? "<span foreground=\"" BLOCKED "\">●</span> Blocked"
                                                                   : "<span foreground=\"" PERMITTED "\">●</span> Permitted");
          gtk_label_set_text (GTK_LABEL (line->time), time);
        }
      gtk_widget_set_visible (text, i < count);
      gtk_widget_set_visible (line->mark, i < count);
      gtk_widget_set_visible (line->time, i < count);
    }
  gtk_label_set_text (GTK_LABEL (page->no_queries), queries ? "None yet" : "Asking Pi-hole…");
  gtk_widget_set_visible (page->no_queries, !count);
}

/* What it says */

static void
show_state (Page *page)
{
  const PiholeStats *s = pihole_stats (current (page));
  int left = pihole_paused (current (page));
  gboolean on = s && s->blocking;
  g_autoptr (GString) about = g_string_new (NULL);

  page->updating = TRUE;
  gtk_switch_set_active (GTK_SWITCH (page->toggle), on);
  page->updating = FALSE;
  gtk_widget_set_sensitive (page->toggle, s && !s->broken);
  gtk_label_set_text (GTK_LABEL (page->state), !s         ? "Asking Pi-hole…"
                                               : s->broken ? "DNS is not running"
                                               : on        ? "Blocking is on"
                                               : left      ? "Blocking is paused"
                                                           : "Blocking is off");
  if (s && !on && left)
    {
      if (left >= 3600)
        g_string_printf (about, "On again in %d:%02d:%02d", left / 3600, left / 60 % 60, left % 60);
      else
        g_string_printf (about, "On again in %d:%02d", left / 60, left % 60);
    }
  else if (s)
    {
      const PiholeConfig *config = pihole_config (current (page));
      g_string_printf (about, "Pi-hole %s, ", s->version ? s->version : "");
      if (config->kind == PIHOLE_LOCAL)
        g_string_append (about, "this device");
      else
        {
          g_autofree char *url = pihole_base_url (config->address);
          g_string_append (about, strstr (url, "://") + 3);
        }
      if (s->update)
        g_string_append (about, ", update available");
    }
  if (s && page->sensors && s->cpu)
    {
      g_string_append_printf (about, "\nCPU %s, memory %s", s->cpu, s->memory);
      if (g_strcmp0 (s->temperature, "n/a") != 0) /* some devices have no such sensor */
        g_string_append_printf (about, ", %s", s->temperature);
    }
  gtk_label_set_text (GTK_LABEL (page->about), about->str);
  gtk_widget_set_visible (page->pause, !s || on);
  gtk_widget_set_visible (page->resume, s && !on && !s->broken);
  gtk_widget_set_sensitive (page->pause, on);
}

static gboolean
second (gpointer data)
{
  Page *page = data;

  if (page->count && gtk_widget_get_mapped (page->scroll) && pihole_paused (current (page)))
    {
      show_state (page);
      if (pihole_paused (current (page)) > 1)
        return G_SOURCE_CONTINUE;
      page->calls.refresh (page->calls.data);
    }
  page->clock = 0;
  return G_SOURCE_REMOVE;
}

void
page_show (Page *page, const char *trouble)
{
  const PiholeStats *s;
  const PiholeDetails *d;
  PiholeLists lists;

  if (!page->count)
    return;
  s = pihole_stats (current (page));
  d = pihole_details (current (page));
  /* the other one may be well */
  if (!trouble)
    trouble = pihole_error (current (page));
  gtk_label_set_text (GTK_LABEL (page->trouble), trouble ? trouble : "");
  gtk_widget_set_visible (page->problem, trouble != NULL);
  gtk_widget_set_visible (page->numbers, !trouble && !page->recent);
  gtk_widget_set_visible (page->queries, !trouble && page->recent);
  if (trouble)
    return;

  show_state (page);
  for (int i = 0; i < N_TILES; i++)
    {
      const char *value = !s ? "…" : i == QUERIES ? s->queries : i == REFUSED ? s->blocked : i == PERCENT ? s->percent : s->domains;
      g_autofree char *text = grouped (value ? value : "n/a");
      gtk_label_set_text (GTK_LABEL (page->total[i]), text);
    }
  gtk_widget_queue_draw (page->chart);
  show_unit (page);
  show_tops (page, 0, d ? d->blocked : NULL);
  show_tops (page, 1, d ? d->clients : NULL);
  lists = pihole_lists (current (page));
  gtk_button_set_label (GTK_BUTTON (page->action[1]), lists == LISTS_UPDATING     ? "Updating lists…"
                                                      : lists == LISTS_FAILED      ? "Lists not updated"
                                                      : lists == LISTS_NOT_ALLOWED ? "Not allowed"
                                                                                   : "Update lists");
  gtk_widget_set_tooltip_text (page->action[1], lists == LISTS_NOT_ALLOWED
                                                    ? "Pi-hole doesn't let an app password do this" : NULL);
  gtk_widget_set_sensitive (page->action[1], lists != LISTS_UPDATING);
  if (page->recent)
    show_queries (page);
  if (!page->clock && gtk_widget_get_mapped (page->scroll) && pihole_paused (current (page)))
    page->clock = g_timeout_add_seconds (1, second, page);
}

void
page_fetch (Page *page, int i)
{
  gboolean shown = i == page->shown && gtk_widget_get_mapped (page->scroll);

  pihole_fetch (page->piholes[i], shown && !page->recent);
  if (shown && page->recent)
    pihole_fetch_queries (page->piholes[i]);
}

/* What is used */

/* blocking is turned on, off or paused on every Pi-hole at once */
static void
set_blocking (Page *page, gboolean on, int seconds)
{
  for (int i = 0; i < page->count; i++)
    pihole_set_blocking (page->piholes[i], on, seconds);
}

static void
toggled (GObject *toggle, GParamSpec *property, Page *page)
{
  if (!page->updating)
    set_blocking (page, gtk_switch_get_active (GTK_SWITCH (toggle)), 0);
}

static void
pause_clicked (GtkButton *button, Page *page)
{
  set_blocking (page, FALSE, GPOINTER_TO_INT (g_object_get_data (G_OBJECT (button), "seconds")));
}

static void
resume_clicked (Page *page)
{
  set_blocking (page, TRUE, 0);
}

static void
settings_clicked (Page *page)
{
  page->calls.settings (page->calls.data);
}

static void
lists_clicked (Page *page)
{
  pihole_update_lists (current (page));
}

static void
show_recent (Page *page, gboolean recent)
{
  page->recent = recent;
  gtk_adjustment_set_value (gtk_scrolled_window_get_vadjustment (GTK_SCROLLED_WINDOW (page->scroll)), 0);
  page_show (page, NULL);
  page->calls.refresh (page->calls.data);
}

static void
recent_clicked (Page *page)
{
  show_recent (page, TRUE);
}

static void
back_clicked (Page *page)
{
  show_recent (page, FALSE);
}

/* the image's own entry for this device's Pi-hole knows its port */
static void
admin_clicked (Page *page)
{
  const PiholeConfig *config = pihole_config (current (page));
  g_autoptr (GdkAppLaunchContext) context = gdk_display_get_app_launch_context (gtk_widget_get_display (page->scroll));
  g_autoptr (GDesktopAppInfo) app = config->kind == PIHOLE_LOCAL ? g_desktop_app_info_new ("pi-hole.desktop") : NULL;
  g_autofree char *base = pihole_base_url (config->kind == PIHOLE_LOCAL ? "http://localhost" : config->address);
  g_autofree char *url = g_strconcat (base, "/admin", NULL);

  gdk_app_launch_context_set_timestamp (context, gtk_get_current_event_time ());
  if (app)
    g_app_info_launch (G_APP_INFO (app), NULL, G_APP_LAUNCH_CONTEXT (context), NULL);
  else
    g_app_info_launch_default_for_uri (url, G_APP_LAUNCH_CONTEXT (context), NULL);
}

static void
name_clicked (GtkToggleButton *button, Page *page)
{
  if (page->updating)
    return;
  page->shown = GTK_WIDGET (button) == page->names[1];
  page->updating = TRUE;
  for (int i = 0; i < 2; i++)
    gtk_toggle_button_set_active (GTK_TOGGLE_BUTTON (page->names[i]), i == page->shown);
  page->updating = FALSE;
  page_show (page, NULL);
  page->calls.refresh (page->calls.data);
}

/* How it is laid out */

static gboolean
arrange (gpointer data)
{
  Page *page = data;
  gboolean wide = page->wide;

  page->arrange = 0;
  gtk_container_set_border_width (GTK_CONTAINER (page->box), wide ? 18 : 12);
  place (page->head, page->pause, wide ? 2 : 0, wide ? 0 : 1, wide ? 1 : 2);
  place (page->head, page->resume, wide ? 2 : 0, wide ? 0 : 1, wide ? 1 : 2);
  for (int i = 0; i < N_TILES; i++)
    place (page->totals, page->tile[i], wide ? i : i % 2, wide ? 0 : i / 2, 1);
  for (int i = 0; i < 2; i++)
    {
      place (page->tops, page->cards[i], wide ? i : 0, wide ? 0 : i, 1);
      for (int t = 0; t < PIHOLE_TOPS; t++)
        g_object_set (page->top[i][t].name, "width-chars", wide ? 30 : 19, "max-width-chars", wide ? 30 : 19, NULL);
    }
  for (int i = 0; i < 4; i++)
    place (page->actions, page->action[i], wide ? i : i % 2, wide ? 0 : i / 2, 1);
  return G_SOURCE_REMOVE;
}

static void
sized (Page *page)
{
  gboolean wide = gtk_widget_get_allocated_width (page->scroll) >= WIDE;

  if (wide == page->wide)
    return;
  page->wide = wide;
  if (!page->arrange)
    page->arrange = g_idle_add (arrange, page);
}

static GtkWidget *
numbers_new (Page *page)
{
  GtkWidget *box = gtk_box_new (GTK_ORIENTATION_VERTICAL, 12);
  GtkWidget *text = gtk_box_new (GTK_ORIENTATION_VERTICAL, 0), *card, *title, *legend;

  page->head = grid_new (12);
  page->toggle = gtk_switch_new ();
  gtk_widget_set_valign (page->toggle, GTK_ALIGN_CENTER);
  /* room around the switch: from the page's edge, its text and the pauses */
  gtk_widget_set_margin_start (page->toggle, 6);
  gtk_widget_set_margin_end (page->toggle, 16);
  gtk_widget_set_margin_top (page->toggle, 6);
  gtk_widget_set_margin_bottom (page->toggle, 6);
  gtk_widget_set_focus_on_click (page->toggle, FALSE);
  add_class (page->toggle, "phi-toggle");
  g_signal_connect (page->toggle, "notify::active", G_CALLBACK (toggled), page);
  page->state = label_new (NULL, 0, "phi-state");
  page->about = label_new (NULL, 0, "phi-small");
  g_object_set (page->state, "ellipsize", PANGO_ELLIPSIZE_END, NULL);
  g_object_set (page->about, "ellipsize", PANGO_ELLIPSIZE_END, NULL);
  gtk_container_add (GTK_CONTAINER (text), page->state);
  gtk_container_add (GTK_CONTAINER (text), page->about);
  gtk_widget_set_hexpand (text, TRUE);
  page->pause = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 8);
  gtk_widget_set_valign (page->pause, GTK_ALIGN_CENTER);
  gtk_box_pack_start (GTK_BOX (page->pause), label_new ("Pause for", 0, "phi-small"), FALSE, FALSE, 0);
  for (guint i = 0; i < G_N_ELEMENTS (pauses); i++)
    {
      GtkWidget *button = button_new (pauses[i].name, NULL, NULL);
      g_object_set_data (G_OBJECT (button), "seconds", GINT_TO_POINTER (pauses[i].seconds));
      g_signal_connect (button, "clicked", G_CALLBACK (pause_clicked), page);
      gtk_box_pack_start (GTK_BOX (page->pause), button, TRUE, TRUE, 0);
    }
  page->resume = button_new ("Turn on now", G_CALLBACK (resume_clicked), page);
  gtk_widget_set_valign (page->resume, GTK_ALIGN_CENTER);
  add_class (page->resume, "suggested-action");
  gtk_grid_attach (GTK_GRID (page->head), page->toggle, 0, 0, 1, 1);
  gtk_grid_attach (GTK_GRID (page->head), text, 1, 0, 1, 1);
  gtk_grid_attach (GTK_GRID (page->head), page->pause, 0, 1, 2, 1);
  gtk_grid_attach (GTK_GRID (page->head), page->resume, 0, 1, 2, 1);
  gtk_container_add (GTK_CONTAINER (box), page->head);

  page->totals = grid_new (10);
  gtk_grid_set_column_homogeneous (GTK_GRID (page->totals), TRUE);
  for (int i = 0; i < N_TILES; i++)
    {
      g_autofree char *name = g_strdup_printf ("<span foreground=\"%s\">●</span> %s", tiles[i].colour, tiles[i].name);
      GtkWidget *label = label_new (NULL, 0, NULL);
      page->tile[i] = card_new (0);
      gtk_label_set_markup (GTK_LABEL (label), name);
      gtk_label_set_ellipsize (GTK_LABEL (label), PANGO_ELLIPSIZE_END);
      page->total[i] = label_new (NULL, 0, "phi-number");
      gtk_container_add (GTK_CONTAINER (page->tile[i]), label);
      gtk_container_add (GTK_CONTAINER (page->tile[i]), page->total[i]);
      gtk_grid_attach (GTK_GRID (page->totals), page->tile[i], i % 2, i / 2, 1, 1);
    }
  gtk_container_add (GTK_CONTAINER (box), page->totals);

  card = card_new (8);
  title = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 8);
  legend = label_new (NULL, 1, "phi-small");
  gtk_label_set_markup (GTK_LABEL (legend), "<span foreground=\"" PERMITTED "\">●</span> Permitted   "
                                            "<span foreground=\"" BLOCKED "\">●</span> Blocked");
  page->unit = label_new (NULL, 0, "phi-small");
  gtk_label_set_ellipsize (GTK_LABEL (page->unit), PANGO_ELLIPSIZE_END);
  gtk_box_pack_start (GTK_BOX (title), label_new ("Last 24 hours", 0, "phi-heading"), FALSE, FALSE, 0);
  gtk_box_pack_end (GTK_BOX (title), legend, FALSE, FALSE, 0);
  page->chart = gtk_drawing_area_new ();
  gtk_widget_set_size_request (page->chart, -1, 130);
  gtk_widget_set_has_tooltip (page->chart, TRUE);
  add_class (page->chart, "phi-chart");
  g_signal_connect (page->chart, "draw", G_CALLBACK (draw_chart), page);
  g_signal_connect (page->chart, "query-tooltip", G_CALLBACK (chart_tip), page);
  gtk_box_pack_start (GTK_BOX (card), title, FALSE, FALSE, 0);
  gtk_box_pack_start (GTK_BOX (card), page->unit, FALSE, FALSE, 0);
  g_signal_connect_swapped (page->chart, "size-allocate", G_CALLBACK (chart_sized), page);
  gtk_box_pack_start (GTK_BOX (card), page->chart, TRUE, TRUE, 0);
  gtk_box_pack_start (GTK_BOX (box), card, TRUE, TRUE, 0);

  page->tops = grid_new (12);
  gtk_grid_set_column_homogeneous (GTK_GRID (page->tops), TRUE);
  page->cards[0] = tops_new (page, 0, "Top blocked", BLOCKED);
  page->cards[1] = tops_new (page, 1, "Top devices", DEVICES);
  for (int i = 0; i < 2; i++)
    gtk_grid_attach (GTK_GRID (page->tops), page->cards[i], 0, i, 1, 1);
  gtk_container_add (GTK_CONTAINER (box), page->tops);

  page->actions = grid_new (10);
  gtk_grid_set_column_homogeneous (GTK_GRID (page->actions), TRUE);
  page->action[0] = button_new ("Recent queries", G_CALLBACK (recent_clicked), page);
  page->action[1] = button_new ("Update lists", G_CALLBACK (lists_clicked), page);
  page->action[2] = button_new ("Full admin page", G_CALLBACK (admin_clicked), page);
  page->action[3] = button_new ("Settings", G_CALLBACK (settings_clicked), page);
  for (int i = 0; i < 4; i++)
    gtk_grid_attach (GTK_GRID (page->actions), page->action[i], i % 2, i / 2, 1, 1);
  gtk_container_add (GTK_CONTAINER (box), page->actions);
  return box;
}

static GtkWidget *
queries_new (Page *page)
{
  GtkWidget *box = gtk_box_new (GTK_ORIENTATION_VERTICAL, 12), *head = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 12);
  GtkWidget *card = card_new (0);

  gtk_box_pack_start (GTK_BOX (head), button_new ("Back", G_CALLBACK (back_clicked), page), FALSE, FALSE, 0);
  gtk_box_pack_start (GTK_BOX (head), label_new ("Recent queries", 0, "phi-state"), FALSE, FALSE, 0);
  page->no_queries = label_new (NULL, 0, "phi-small");
  page->lines = grid_new (10);
  g_object_set (page->lines, "column-spacing", 14, NULL);
  gtk_container_add (GTK_CONTAINER (card), page->no_queries);
  gtk_container_add (GTK_CONTAINER (card), page->lines);
  gtk_container_add (GTK_CONTAINER (box), head);
  gtk_container_add (GTK_CONTAINER (box), card);
  return box;
}

GtkWidget *
page_widget (Page *page)
{
  return page->scroll;
}

void
page_set (Page *page, Pihole **piholes, int count, gboolean sensors)
{
  page->count = count;
  page->sensors = sensors;
  if (page->shown >= count)
    page->shown = 0;
  page->updating = TRUE;
  for (int i = 0; i < count; i++)
    {
      page->piholes[i] = piholes[i];
      gtk_button_set_label (GTK_BUTTON (page->names[i]), pihole_config (piholes[i])->name);
      gtk_toggle_button_set_active (GTK_TOGGLE_BUTTON (page->names[i]), i == page->shown);
    }
  page->updating = FALSE;
  gtk_widget_set_visible (page->chooser, count > 1);
}

/* opened anew it shows the numbers */
static void
hidden (Page *page)
{
  page->recent = FALSE;
}

Page *
page_new (PageCalls calls)
{
  static GtkCssProvider *style;
  Page *page = g_new0 (Page, 1);

  if (!style)
    {
      style = gtk_css_provider_new ();
      gtk_css_provider_load_from_data (style, css, -1, NULL);
      gtk_style_context_add_provider_for_screen (gdk_screen_get_default (), GTK_STYLE_PROVIDER (style),
                                                 GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
    }
  page->calls = calls;
  page->line = g_ptr_array_new_with_free_func (g_free);

  /* neither its width nor its height makes the menu larger */
  page->scroll = g_object_ref_sink (gtk_scrolled_window_new (NULL, NULL));
  page->box = gtk_box_new (GTK_ORIENTATION_VERTICAL, 12);
  add_class (page->box, "phi-page");
  gtk_container_set_border_width (GTK_CONTAINER (page->box), 12);
  gtk_container_add (GTK_CONTAINER (page->scroll), page->box);

  /* toggle buttons, not radio buttons: those are the menu's categories */
  page->chooser = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 0);
  gtk_box_set_homogeneous (GTK_BOX (page->chooser), TRUE);
  add_class (page->chooser, "linked");
  for (int i = 0; i < 2; i++)
    {
      page->names[i] = gtk_toggle_button_new_with_label ("");
      gtk_widget_set_focus_on_click (page->names[i], FALSE);
      g_signal_connect (page->names[i], "toggled", G_CALLBACK (name_clicked), page);
      gtk_box_pack_start (GTK_BOX (page->chooser), page->names[i], TRUE, TRUE, 0);
    }
  page->problem = gtk_box_new (GTK_ORIENTATION_VERTICAL, 14);
  page->trouble = label_new (NULL, 0.5, "phi-problem");
  g_object_set (page->trouble, "wrap", TRUE, "justify", GTK_JUSTIFY_CENTER, NULL);
  gtk_container_add (GTK_CONTAINER (page->problem), page->trouble);
  gtk_container_add (GTK_CONTAINER (page->problem), button_new ("Settings", G_CALLBACK (settings_clicked), page));
  g_object_set (page->problem, "valign", GTK_ALIGN_CENTER, "halign", GTK_ALIGN_CENTER, NULL);
  page->numbers = numbers_new (page);
  page->queries = queries_new (page);
  gtk_box_pack_start (GTK_BOX (page->box), page->chooser, FALSE, FALSE, 0);
  gtk_box_pack_start (GTK_BOX (page->box), page->problem, TRUE, TRUE, 0);
  gtk_box_pack_start (GTK_BOX (page->box), page->numbers, TRUE, TRUE, 0);
  gtk_box_pack_start (GTK_BOX (page->box), page->queries, TRUE, TRUE, 0);
  gtk_widget_show_all (page->scroll);
  gtk_widget_hide (page->problem);
  gtk_widget_hide (page->queries);

  g_signal_connect_swapped (page->scroll, "size-allocate", G_CALLBACK (sized), page);
  g_signal_connect_swapped (page->scroll, "unmap", G_CALLBACK (hidden), page);
  return page;
}

void
page_free (Page *page)
{
  g_signal_handlers_disconnect_by_data (page->scroll, page);
  g_clear_handle_id (&page->arrange, g_source_remove);
  g_clear_handle_id (&page->clock, g_source_remove);
  g_clear_handle_id (&page->measure, g_source_remove);
  gtk_widget_destroy (page->scroll);
  g_object_unref (page->scroll);
  g_ptr_array_unref (page->line);
  g_free (page);
}
