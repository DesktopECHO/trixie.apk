/*
 * libtrixie-settings.so: Xfce's Settings window (xfce4-settings-manager)
 * lists its items in three columns on a screen on its side and two on an
 * upright one (one on a narrow upright one), each with a larger icon, and
 * with room between them for a finger.
 *
 * Settings shows each category's items in an ExoIconView of libexo and
 * leaves the number of columns to the view, which makes as many as fit the
 * window: one on an upright phone, six on a tablet. It draws 48 pixel icons
 * and wraps each name at 128 pixels, to three lines where the text is
 * large. It has no setting for any of this, and GTK's style sheets cannot
 * say it.
 *
 * Settings makes each view the same way: it calls
 * exo_icon_view_set_item_width(), then makes the icon's renderer with
 * gtk_cell_renderer_pixbuf_new() and the name's with
 * gtk_cell_renderer_text_new(), and sets their properties. This library
 * has functions of those three names, and
 * /usr/local/bin/xfce4-settings-manager starts Settings with the library in
 * LD_PRELOAD, so Settings calls these. The first sets one column and
 * expects the view's two renderers; the other two make the renderer GTK
 * would and, when one is expected, note it. Once Settings has finished the
 * window (when the program is next idle), each view gets the rest: the
 * icon's size, the columns, where a name wraps, and the spacing.
 * The scroll bar beside the list stays in view while there is more to
 * scroll to (the "overlay-scrolling" property of the scrolled window the
 * views are in, off), and is wider, by a style sheet of the library's own
 * for that scrolled window, which also has the categories' headings larger.
 * The columns follow the screen as it is turned, and each name wraps at
 * its column's width.
 * A later xfce4-settings that makes its views another way gets its own
 * window back, or part of it, and nothing else changes.
 *
 * The library takes its own name out of LD_PRELOAD as it is loaded, so the
 * programs Settings starts do not load it.
 *
 * It links no C library (no DT_NEEDED): what it calls comes from the GLib,
 * GObject, GTK and C libraries Settings has loaded.
 * trixie-lib-build builds it in the container.
 */

#define LIBRARY "/usr/local/lib/libtrixie-settings.so"
#define EXPORT __attribute__((visibility("default")))

/* GLib's list, as gtk_container_get_children() returns it. */
struct list {
    void *data;
    struct list *next;
    struct list *previous;
};

extern void *g_object_new(unsigned long type, const char *first_property, ...);
extern void g_object_set(void *object, const char *first_property, ...);
extern void *g_object_ref(void *object);
extern void *g_object_ref_sink(void *object);
extern void g_object_unref(void *object);
extern unsigned int g_idle_add(int (*function)(void *), void *data);
extern unsigned int g_timeout_add(unsigned int milliseconds, int (*function)(void *), void *data);
extern unsigned long gtk_cell_renderer_pixbuf_get_type(void);
extern unsigned long gtk_cell_renderer_text_get_type(void);
extern int gtk_icon_size_register(const char *name, int width, int height);
extern void gtk_widget_queue_resize(void *widget);
extern void *gtk_widget_get_ancestor(void *widget, unsigned long type);
extern unsigned long gtk_scrolled_window_get_type(void);
extern void gtk_widget_set_name(void *widget, const char *name);
extern void *gtk_css_provider_new(void);
extern int gtk_css_provider_load_from_data(void *provider, const char *data, long length, void **error);
extern void gtk_style_context_add_provider_for_screen(void *screen, void *provider, unsigned int priority);
extern void *gdk_screen_get_default(void);
extern void *gtk_widget_get_toplevel(void *widget);
extern void *gtk_dialog_get_action_area(void *dialog);
extern struct list *gtk_container_get_children(void *container);
extern void g_list_free(struct list *list);
extern void gtk_widget_get_preferred_size(void *widget, int *least, int *natural);
extern int gtk_button_box_get_child_secondary(void *box, void *child);
extern void gtk_button_box_set_child_secondary(void *box, void *child, int secondary);
extern void gtk_box_reorder_child(void *box, void *child, int position);
extern void gtk_widget_set_size_request(void *widget, int width, int height);
extern int gdk_screen_get_width(void *screen);
extern int gdk_screen_get_height(void *screen);
extern void g_object_add_weak_pointer(void *object, void **pointer);
extern unsigned long g_signal_connect_data(void *object, const char *signal, void (*handler)(void),
                                           void *data, void *destroy, int flags);
extern char *getenv(const char *name);
extern int setenv(const char *name, const char *value, int overwrite);
extern int unsetenv(const char *name);

#define ICON 80         /* the icon's width and height */
#define TEXT 1.25       /* the name's size, of the desktop's font */
#define ROW_SPACING 20  /* between one item and the next */
#define COLUMN_SPACING 16 /* between one column and the next */
#define TWO_COLUMNS 650 /* the least width of an upright screen for two columns */
#define NAME_EDGES 8    /* the room the view keeps around a name */
#define BESIDE 120      /* the width of what is beside the list: the window's
                           edges, the list's and its scroll bar */
#define SPACING 16      /* between an item's icon and its name */
#define LIST "trixie-settings-list" /* the list's name in style sheets */
/* The list's scroll bar, wide enough to take hold of with a finger; each
 * category's heading (a label, then a line, above the category's view),
 * larger, with room between its line and the first item; the window's own
 * buttons (Help, All Settings, Close), with text half as large again
 * (enlarge() gives the buttons their size). Above a user's own
 * style sheet (800), which has the desktop's width for the scroll bar. */
#define STYLE \
    "#" LIST " scrollbar slider { min-width: 40px; }" \
    "#" LIST " box > label { font-size: 140%; }" \
    "#" LIST " box > separator { margin-top: 4px; margin-bottom: 16px; }" \
    ".dialog-action-area button { font-size: 150%; }"
#define STYLE_PRIORITY 801
#define SETTLED 250     /* milliseconds until a view has laid its items out */
#define VIEWS 32        /* more categories than Settings has */

/* A view of Settings, and its renderers from when Settings has made them
 * until to_list() has set them. */
struct view {
    void *view;
    void *icon;
    void *name;
};

static struct view views[VIEWS];
static struct view *making; /* the view whose renderers are expected */
static int icon_size;       /* GTK's number for an ICON pixel icon */

/* The view's height again. It asks for the height its items had when it
 * last laid them out, so it asks for the list's only after it has laid the
 * list out once in the height of what Settings made. */
static int fit(void *view)
{
    gtk_widget_queue_resize(view);
    g_object_unref(view);
    return 0;
}

/* Three columns on a screen on its side, two on an upright one, and one on
 * an upright screen too narrow for two. The columns share the list's width,
 * and a name wraps at what its column leaves it beside the icon; in one
 * column an item is as wide as the longest name, and none wraps. It goes by
 * the screen, not by the window's width: the columns' width is the least
 * the window can have, so a window that set it by its own width could not
 * be made narrower when the screen is turned upright again. */
static void arrange(struct view *view)
{
    void *screen = gdk_screen_get_default();
    int width = gdk_screen_get_width(screen);
    int columns = width > gdk_screen_get_height(screen) ? 3 : width >= TWO_COLUMNS ? 2 : 1;
    int list = width - BESIDE;
    /* A third and a half without dividing: a 32-bit ARM processor has no
     * division of its own, and the library has none to call. 21846 / 65536
     * is a third, to the pixel for any screen's width. */
    int item = columns == 3 ? ((list - 2 * COLUMN_SPACING) * 21846) >> 16
                            : (list - COLUMN_SPACING) >> 1;

    if (view->name != (void *)0)
        g_object_set(view->name, "wrap-width",
                     columns == 1 ? -1 : item - ICON - SPACING - NAME_EDGES, (void *)0);
    g_object_set(view->view, "columns", columns, "item-width",
                 columns == 1 ? -1 : item, (void *)0);
    gtk_widget_queue_resize(view->view);
    g_timeout_add(SETTLED, fit, g_object_ref(view->view));
}

/* The screen has another size: it was turned. */
static void turned(void)
{
    int i;

    for (i = 0; i < VIEWS; i++)
        if (views[i].view != (void *)0)
            arrange(&views[i]);
}

/* The buttons along the foot of the window (Help, All Settings, Close),
 * larger than the desktop's theme and font make them here, and spread
 * evenly along the row. It
 * runs before the library's style sheet makes their text larger, so what
 * it measures is the size they had. */
static void enlarge(void *view)
{
    void *window = gtk_widget_get_toplevel(view);
    void *row = window != (void *)0 ? gtk_dialog_get_action_area(window) : (void *)0;
    struct list *buttons = row != (void *)0 ? gtk_container_get_children(row) : (void *)0;
    struct list *button;
    int size[2]; /* a GtkRequisition: width, height */

    for (button = buttons; button != (void *)0; button = button->next) {
        gtk_widget_get_preferred_size(button->data, size, (void *)0);
        /* Half as wide again, and half as tall again twice over. */
        gtk_widget_set_size_request(button->data, size[0] * 3 >> 1, size[1] * 9 >> 2);
        /* Help stays first: the row has its secondary button there, and
         * with the buttons spread out it would come last, as Settings
         * added it last. */
        if (gtk_button_box_get_child_secondary(row, button->data)) {
            gtk_button_box_set_child_secondary(row, button->data, 0);
            gtk_box_reorder_child(row, button->data, 0);
        }
    }
    g_list_free(buttons);
    /* The first button at the row's left edge, the last at its right, and
     * the same room between each two (GTK_BUTTONBOX_EDGE), where the theme
     * has Help at the left and the other two together at the right. */
    if (row != (void *)0)
        g_object_set(row, "layout-style", 2, (void *)0);
}

/* The view as Settings left it, changed to a list. */
static int to_list(void *data)
{
    struct view *view = data;
    void *scrolled;

    if (making == view)
        making = (void *)0;
    if (icon_size == 0) {
        void *style = gtk_css_provider_new();

        enlarge(view->view);
        icon_size = gtk_icon_size_register("trixie-settings", ICON, ICON);
        gtk_css_provider_load_from_data(style, STYLE, -1, (void *)0);
        gtk_style_context_add_provider_for_screen(gdk_screen_get_default(), style,
                                                  STYLE_PRIORITY);
        g_object_unref(style);
        g_signal_connect_data(gdk_screen_get_default(), "size-changed", turned,
                              (void *)0, (void *)0, 0);
    }
    if (view->icon != (void *)0) {
        g_object_set(view->icon, "stock-size", icon_size, (void *)0);
        g_object_unref(view->icon);
    }
    if (view->name != (void *)0) {
        g_object_set(view->name, "scale", TEXT, (void *)0);
    }
    g_object_set(view->view, "row-spacing", ROW_SPACING, "column-spacing",
                 COLUMN_SPACING, "spacing", SPACING, (void *)0);
    /* A scroll bar beside the list for as long as the list is longer than
     * the window, not one that shows only under the pointer. */
    scrolled = gtk_widget_get_ancestor(view->view, gtk_scrolled_window_get_type());
    if (scrolled != (void *)0) {
        /* The window can be narrower than the list (GTK_POLICY_EXTERNAL
         * across): two columns are wider than an upright screen, and the
         * window is given the upright screen's width before the list is
         * back to one. */
        g_object_set(scrolled, "overlay-scrolling", 0, "hscrollbar-policy", 3,
                     (void *)0);
        gtk_widget_set_name(scrolled, LIST);
    }
    arrange(view);
    /* The view and its name's renderer stay noted, for turned(), until
     * Settings is done with them. */
    view->icon = (void *)0;
    if (view->name != (void *)0) {
        g_object_add_weak_pointer(view->name, &view->name);
        g_object_unref(view->name);
    }
    g_object_add_weak_pointer(view->view, &view->view);
    g_object_unref(view->view);
    return 0;
}

EXPORT void exo_icon_view_set_item_width(void *view, int width)
{
    int i;

    g_object_set(view, "item-width", width, "columns", 1, (void *)0);
    making = (void *)0;
    for (i = 0; i < VIEWS; i++) {
        if (views[i].view == (void *)0 && views[i].name == (void *)0) {
            making = &views[i];
            making->view = g_object_ref(view);
            g_idle_add(to_list, making);
            return;
        }
    }
}

EXPORT void *gtk_cell_renderer_pixbuf_new(void)
{
    void *renderer = g_object_new(gtk_cell_renderer_pixbuf_get_type(), (void *)0);

    /* The caller owns the renderer as GTK's own function has it; the note
     * of it keeps another reference until to_list(). */
    if (making != (void *)0 && making->icon == (void *)0)
        making->icon = g_object_ref_sink(renderer);
    return renderer;
}

EXPORT void *gtk_cell_renderer_text_new(void)
{
    void *renderer = g_object_new(gtk_cell_renderer_text_get_type(), (void *)0);

    if (making != (void *)0 && making->name == (void *)0) {
        making->name = g_object_ref_sink(renderer);
        making = (void *)0;
    }
    return renderer;
}

/* Whether the entry of LD_PRELOAD from 'from' to 'to' is this library. */
static int is_library(const char *from, const char *to)
{
    const char *name = LIBRARY;

    while (from < to && *name != '\0' && *from == *name) {
        from++;
        name++;
    }
    return from == to && *name == '\0';
}

/* LD_PRELOAD without this library, for the programs Settings starts. */
__attribute__((constructor)) static void leave_preload(void)
{
    static char rest[4096];
    const char *list = getenv("LD_PRELOAD");
    const char *from;
    const char *to;
    unsigned long length = 0;

    if (list == (void *)0)
        return;
    for (from = list; *from != '\0'; from = to) {
        while (*from == ':' || *from == ' ')
            from++;
        for (to = from; *to != '\0' && *to != ':' && *to != ' '; to++)
            ;
        if (to == from || is_library(from, to))
            continue;
        if (length + (unsigned long)(to - from) + 2 > sizeof(rest))
            return;
        if (length > 0)
            rest[length++] = ':';
        while (from < to)
            rest[length++] = *from++;
    }
    rest[length] = '\0';
    if (length > 0)
        setenv("LD_PRELOAD", rest, 1);
    else
        unsetenv("LD_PRELOAD");
}
