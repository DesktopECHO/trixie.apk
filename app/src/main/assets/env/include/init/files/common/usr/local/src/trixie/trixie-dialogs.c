/*
 * libtrixie-dialogs.so: a GTK 3 program's dialog is not drawn until it is
 * where it stays.
 *
 * Xfce's window manager opens a dialog in the middle of the screen, and the
 * session's rule for dialogs (fit_dialogs.lua of devilspie2) then moves a
 * small one to the top of the screen, clear of Android's keyboard, and
 * maximizes a large one. The rule hears of a window once the window
 * manager has shown it, so the dialog was seen in the middle of the screen
 * for a moment and then jumped.
 *
 * This is a GTK module: the session names it in GTK_MODULES (startwm.sh),
 * and every GTK 3 program in the session loads it as it starts. As a
 * program makes a dialog's window, before the window is shown, the module
 * has it fully transparent (_NET_WM_WINDOW_OPACITY, which Xfce's compositor
 * follows). The rule takes that off once it has moved a small dialog, and
 * trixie-fit-dialog once it has maximized a large one. With no rule
 * running, or a script that fails, the module takes it off itself LATEST
 * milliseconds after the dialog was shown, so no dialog stays unseen.
 *
 * Where the window manager does not draw through its compositor the
 * property does nothing, and a dialog is seen to move as before. A program
 * of another toolkit does not load the module.
 *
 * A dialog to open or save a file (GtkFileChooser) has the labels of the
 * controls a program adds below the files (its extra widget) taken away, as
 * it is made: the text editor puts "Character Encoding:" and "Line Ending:"
 * in a row with their lists, which made the dialog wider than an upright
 * phone, with its Save and Open buttons off the screen. A label that names
 * another control goes, its text that control's tooltip; one inside the
 * control it names, as a check box's own text, stays.
 *
 * A program that lets its file dialog open files elsewhere than on this
 * computer (gtk_file_chooser_set_local_only off, as the text editor does)
 * has a page of other locations in it, hidden until it is chosen, whose
 * "Connect to Server" row was wider than the list of files and made the
 * whole dialog as wide. That row's label goes the same way, and the
 * dialog is as wide as the page it shows.
 *
 * File dialogs are made for a finger: a style (STYLE) with larger names of
 * files and places, more room between their rows and higher buttons, and in
 * a dialog to open a file one tap to open a folder or a file. The dates of
 * the files stay on one line, the places' names are shortened where they do
 * not fit, and the divider between places and files is where every place's
 * name but Other Locations shows in full.
 *
 * It links no C library (no DT_NEEDED): what it calls comes from the GLib,
 * GObject, GDK and GTK libraries of the program that loads it.
 * trixie-lib-build builds it in the container.
 */

#define EXPORT __attribute__((visibility("default")))

#define DIALOG 1    /* GDK_WINDOW_TYPE_HINT_DIALOG */
#define TOPLEVEL 0  /* GTK_WINDOW_TOPLEVEL */
#define LATEST 350  /* milliseconds a shown dialog stays transparent at most */
#define HIDDEN "trixie-dialogs-hidden"
#define MARKED "trixie-dialogs-marked" /* drawn is connected */
#define OPEN 0      /* GTK_FILE_CHOOSER_ACTION_OPEN */
#define NONE 0      /* PANGO_ELLIPSIZE_NONE */
#define END 3       /* PANGO_ELLIPSIZE_END */
#define ENTRY_CHARS 10  /* letters a file dialog's text field asks room for */
#define LONG_DATE "28 May 2088"  /* as wide as a date in the list of files gets */
#define VERTICAL 1  /* GTK_ORIENTATION_VERTICAL */
#define WHISKER_SHORT 1 /* pixels the side pane is narrower than twice its icons: its right edge where the Whisker menu's categories end (trixie-scale), which are inset in the menu's frame */
#define GROUP_LINE "#434346" /* the line between the groups of Thunar's side pane: the Whisker menu's between its categories (the theme's borders) */
#define IS_HEADER 0 /* THUNAR_SHORTCUTS_MODEL_COLUMN_IS_HEADER */
#define MENU_NAME_GAP 6
/* and between a row of programs and the next, a name and the icons under
 * it: 10 more than GTK's 6 */
#define MENU_ROW_GAP 16
/* a menu is not made lower than this as the screen gets lower */
#define MENU_LEAST_HEIGHT 120 /* pixels between a program's icon and its name in the Whisker menu (GTK's 0) */
#define FADE_MS 150 /* the Whisker menu fades in and out in this long */
#define XA_CARDINAL 6
#define MEETING "trixie-dialogs-meeting" /* the Whisker menu's icon view, whose icons meet for a finger */
#define HELD "trixie-dialogs-held" /* a button at the Whisker menu's foot, once it takes the right button only */
#define REFUSED "trixie-dialogs-refused" /* the Whisker menu's view, while a tap does nothing: the signal */
#define FAVORED "trixie-dialogs-favored" /* the Whisker menu, its keys watched */
#define FADING_OUT "trixie-dialogs-fading-out" /* the Whisker menu fading as it closes (1), or faded (2) */
#define ITEM_GAP 18  /* pixels added between the places of Thunar's side pane, half above each, half below (its rows have no separator of their own, which would be painted with the lines between groups) */
#define STACKED "trixie-dialogs-stacked"
#define BUTTON_MASKS (1 << 8 | 1 << 9) /* GDK_BUTTON_PRESS_MASK, GDK_BUTTON_RELEASE_MASK */
#define STYLED 600  /* GTK_STYLE_PROVIDER_PRIORITY_APPLICATION: the user's gtk.css comes after */

/* File dialogs sized for a finger: larger text, more room between the rows
 * of files and of places, and higher buttons. Every program's menu bar
 * (File, Edit, View...): names a fifth larger; every menu, the bar's, their
 * submenus, those a right click opens and those a button opens (gedit's,
 * which GTK builds as a popover of buttons): names larger again, all the
 * same size (a menu takes its size from the name it opens from, which made
 * each submenu a fifth larger than the menu before it, so each starts from
 * the theme's font), and further apart. The arrows that scroll a menu
 * taller than the screen twice as large, and the menus in the colours of
 * Qt's (trixie-adw.qss): darker than the theme's popovers, the name under
 * the finger lighter and the lines between groups faint. Its status bar
 * (Thunar's count of files and free space): larger, and no higher than
 * its text, without padding above and below, and the colour of the side
 * pane (to its edges: shorten). Thunar's
 * side pane without the room of a tree's expander: GTK makes no row lower
 * than it, which kept a row of the hidden headings between the groups. */
#define UNMARKED "trixie-unmarked"
#define STYLE \
    "scrolledwindow.trixie-banded overshoot { background-image: none; background-color: transparent; border: none; box-shadow: none; }" \
    "button." UNMARKED ", button." UNMARKED ":checked, button." UNMARKED ":active, button." UNMARKED ":hover { background-image: none; background-color: transparent; border-color: transparent; box-shadow: none; }" \
    "statusbar { font-size: 120%; padding: 0 10px; background-color: mix(@theme_bg_color, white, 0.05); }" \
    "menubar > menuitem { font-size: 120%; padding: 0.48em 0.8em; }" \
    "menu, .menu, .context-menu { font-size: initial; }" \
    "menu menuitem { font-size: 144%; padding: 8px 12px; }" \
    "menu > arrow { min-height: 32px; min-width: 32px; padding: 8px; }" \
    "menu, .menu, .context-menu { background-color: mix(@popover_bg_color, black, 0.148); }" \
    "menu menuitem:hover, .menu menuitem:hover, .context-menu menuitem:hover { background-color: alpha(currentColor, 0.07); }" \
    "menu separator, .menu separator, .context-menu separator { background-color: alpha(currentColor, 0.1); }" \
    "popover.menu { background-color: mix(@popover_bg_color, black, 0.148); }" \
    "popover.menu modelbutton { font-size: 144%; padding-top: 8px; padding-bottom: 8px; }" \
    "popover.menu modelbutton:hover, popover.menu modelbutton:selected { background-color: alpha(currentColor, 0.07); }" \
    "popover.menu separator { background-color: alpha(currentColor, 0.1); }" \
    "filechooser treeview.view { padding-top: 6px; padding-bottom: 6px; font-size: 125%; }" \
    "filechooser placessidebar row { min-height: 63px; font-size: 125%; }" \
    "filechooser pathbar button { min-height: 40px; min-width: 40px; }" \
    "filechooser button, filechooser combobox button { min-height: 40px; }" \
    ".trixie-files treeview.view { font-size: 115%; }" \
    "treeview.trixie-places { -GtkTreeView-expander-size: 0; -GtkTreeView-horizontal-separator: 0; -GtkTreeView-vertical-separator: 0; }" \
    "treeview.trixie-places:not(:selected) { background-color: mix(@theme_bg_color, white, 0.05); }"
#define FILES "trixie-files"  /* the style class of Thunar's list of files */
#define PLACES "trixie-places"  /* the style class of Thunar's side pane */
#define STATUS_ROOM 2 /* pixels above and below a status bar's text (GTK: 4) */
#define PADDED "trixie-dialogs-padded"
#define FOLLOWED "trixie-dialogs-followed" /* the list sized again for each folder */
#define MEASURED "trixie-dialogs-measured" /* a column as wide as the folder's rows */
#define MEASURED_ROWS 5000
#define REMAXIMIZE_MS 300 /* the window checked this long after its bar was fitted */
#define REFITS 4 /* times a bar is fitted again as what is beside it grows */
#define REFITTED "trixie-dialogs-refitted"
#define BAR_LABELS 4 /* the buttons of a bar fitted (Trash's has two) */
#define KEPT 4 /* a column's cells measured (Thunar's have one or two) */
#define SEPARATOR 4 /* pixels GTK keeps between a column's cells and the next */
#define SIZE_PAD 6  /* pixels added on each side of the sizes in Thunar's list */
#define GROW_ONLY 0 /* GTK_TREE_VIEW_COLUMN_GROW_ONLY */
#define AUTOSIZE 1  /* GTK_TREE_VIEW_COLUMN_AUTOSIZE */
#define FIXED 2     /* GTK_TREE_VIEW_COLUMN_FIXED */
#define LAST_DATE_COLUMN 3  /* THUNAR_COLUMN_DATE_CREATED, _ACCESSED, _MODIFIED, _DELETED: 0 to 3 */
#define CENTRED "trixie-dialogs-centred"
#define NAME_COLUMN 8   /* THUNAR_COLUMN_NAME, the column's sort ID in Thunar 4.20 */
#define TYPE_COLUMN 13  /* THUNAR_COLUMN_TYPE */
#define SIZE_COLUMN 11  /* THUNAR_COLUMN_SIZE */
/* a column hidden in a narrow list: all but the name, the size and the type
 * (which split hides itself), as the dates, and Recent's location and recency */
#define HIDES_NARROW(id) ((id) >= 0 && (id) != NAME_COLUMN && (id) != SIZE_COLUMN && (id) != TYPE_COLUMN)
#define TYPE_SHARE 4  /* the type gets 1/TYPE_SHARE of the name's and the type's room: the name half as wide again as an even share */
#define SPLIT "trixie-dialogs-split"
#define WANTED "trixie-dialogs-wanted"
#define SHARED_LEAST 50 /* pixels the name and the type keep at least (Thunar's least) */
#define NARROW "trixie-dialogs-narrow" /* the type column hidden for a narrow list */
#define ROW_PAD 7   /* pixels added above and below the cells of Thunar's list of files */
#define CONTENT "trixie-dialogs-content" /* the height Volume Control's window was given */
#define FITTING "trixie-dialogs-fitting" /* Volume Control's window measured while shown */
#define CONTENT_MS 500  /* how often Volume Control's content is measured */
#define SETTLE_MS 50    /* and as it opens, at most SETTLE_TICKS times */
#define SETTLE_TICKS 30   /* 1.5 seconds */
#define STEADY_TICKS 6    /* 300 milliseconds */
#define STEADY "trixie-dialogs-steady"
#define MOVES_SEEN "trixie-dialogs-moves-seen" /* Volume Control's moves, counted */
#define MOVES_WAITED "trixie-dialogs-moves-waited" /* the count a wait began at, plus one */
#define STILL_MS 300 /* a move has ended when the window has been still this long */
#define HINT_MIN_SIZE (1 << 1) /* GDK_HINT_MIN_SIZE */
#define HINT_MAX_SIZE (1 << 2) /* GDK_HINT_MAX_SIZE */

struct button_event {   /* GdkEventButton; a GdkEventMotion up to its y */
    int type;
    void *window;
    signed char send_event;
    unsigned int time;
    double x, y;
    double *axes;
    unsigned int state, button;
};

struct rectangle {
    int x, y, width, height;
};

struct iter {   /* GtkTreeIter */
    int stamp;
    void *user_data, *user_data2, *user_data3;
};

extern unsigned long gtk_widget_get_type(void);
extern void gtk_widget_add_events(void *widget, int events);
extern unsigned long gtk_window_get_type(void);
extern void *g_type_class_ref(unsigned long type);
extern int g_type_check_instance_is_a(void *instance, unsigned long type);
extern unsigned int g_signal_lookup(const char *name, unsigned long type);
extern unsigned long g_signal_add_emission_hook(unsigned int signal, unsigned int detail,
                                                int (*hook)(void *, unsigned int,
                                                            const void *, void *),
                                                void *data, void (*destroy)(void *));
extern void *g_value_get_object(const void *value);
extern unsigned long gtk_menu_get_type(void);
extern int gdk_window_get_events(void *window);
extern void gdk_window_set_events(void *window, int mask);
extern void *g_object_ref(void *object);
extern void g_object_unref(void *object);
extern void g_object_set_data(void *object, const char *key, void *data);
extern void *g_object_get_data(void *object, const char *key);
extern int g_source_remove(unsigned int id);
extern unsigned int g_timeout_add(unsigned int milliseconds, int (*function)(void *), void *data);
extern int gtk_window_get_type_hint(void *window);
extern int gtk_window_get_window_type(void *window);
extern void *gtk_widget_get_window(void *widget);
extern int gdk_window_get_origin(void *window, int *x, int *y);
extern unsigned long gdk_x11_window_get_xid(void *window);
extern void gtk_widget_get_size_request(void *widget, int *width, int *height);
extern void gdk_window_set_opacity(void *window, double opacity);
extern unsigned long gtk_file_chooser_get_type(void);
extern void *gtk_file_chooser_get_extra_widget(void *chooser);
extern unsigned long gtk_container_get_type(void);
extern void *gtk_container_get_children(void *container);
extern unsigned long gtk_label_get_type(void);
extern void *gtk_label_get_mnemonic_widget(void *label);
extern const char *gtk_label_get_text(void *label);
extern void gtk_widget_set_tooltip_text(void *widget, const char *text);
extern void gtk_widget_hide(void *widget);
extern void gtk_widget_show(void *widget);
extern void g_list_free(void *list);
extern int gtk_widget_is_ancestor(void *widget, void *ancestor);
extern unsigned long g_type_from_name(const char *name);
extern void gtk_widget_set_halign(void *widget, int align);
extern unsigned long gtk_stack_get_type(void);
extern void gtk_stack_set_hhomogeneous(void *stack, int hhomogeneous);
extern void *gdk_screen_get_default(void);
extern int gdk_screen_get_width(void *screen);
extern unsigned long g_signal_connect_object(void *instance, const char *signal, void *handler,
                                             void *object, int flags);
extern void gtk_widget_set_size_request(void *widget, int width, int height);
extern void gtk_widget_set_margin_start(void *widget, int margin);
extern void gtk_widget_set_margin_top(void *widget, int margin);
extern void gtk_widget_set_margin_bottom(void *widget, int margin);
extern void *gtk_statusbar_get_message_area(void *statusbar);
extern void gtk_widget_set_margin_end(void *widget, int margin);
extern int gtk_window_is_maximized(void *window);
extern void gtk_window_maximize(void *window);
extern void gtk_window_unmaximize(void *window);
extern void *gtk_css_provider_new(void);
extern int gtk_css_provider_load_from_data(void *provider, const char *data, long length,
                                           void **error);
extern void gtk_style_context_add_provider_for_screen(void *screen, void *provider,
                                                      unsigned int priority);
extern int gtk_file_chooser_get_action(void *chooser);
extern unsigned long gtk_tree_view_get_type(void);
extern void gtk_tree_view_set_activate_on_single_click(void *tree_view, int single);
extern void *gtk_tree_view_get_columns(void *tree_view);
extern void *gtk_cell_layout_get_cells(void *cell_layout);
extern unsigned long gtk_cell_renderer_text_get_type(void);
extern void gtk_cell_renderer_get_preferred_width(void *cell, void *widget, int *minimum,
                                                  int *natural);
extern void gtk_tree_view_column_set_min_width(void *column, int min_width);
extern void g_object_set(void *object, const char *name, ...);
extern void *gtk_settings_get_default(void);
extern void gtk_label_set_ellipsize(void *label, int mode);
extern void *gtk_widget_get_ancestor(void *widget, unsigned long type);
extern unsigned long gtk_file_chooser_widget_get_type(void);
extern unsigned long gtk_paned_get_type(void);
extern void *gtk_paned_get_child1(void *paned);
extern void gtk_paned_set_position(void *paned, int position);
extern int gtk_paned_get_position(void *paned);
extern unsigned long gtk_entry_get_type(void);
extern const char *gtk_entry_get_text(void *entry);
extern void gtk_entry_set_text(void *entry, const char *text);
extern unsigned long gtk_radio_button_get_type(void);
extern void gtk_toggle_button_set_active(void *button, int active);
extern int gdk_event_get_keyval(const void *event, unsigned int *keyval);
extern int gdk_event_get_state(const void *event, unsigned int *state);
extern void *gtk_window_list_toplevels(void);
extern int XGrabKey(void *display, int keycode, unsigned int modifiers, unsigned long window,
                    int owner_events, int pointer_mode, int keyboard_mode);
extern int XUngrabKey(void *display, int keycode, unsigned int modifiers, unsigned long window);
extern unsigned char XKeysymToKeycode(void *display, unsigned long keysym);
extern int XGrabKeyboard(void *display, unsigned long window, int owner_events, int pointer_mode,
                         int keyboard_mode, unsigned long time);
extern int XUngrabKeyboard(void *display, unsigned long time);
extern void gtk_entry_set_width_chars(void *entry, int chars);
extern unsigned long g_signal_connect_data(void *instance, const char *signal, void *handler,
                                           void *data, void *destroy, int flags);
extern void gtk_widget_get_preferred_width(void *widget, int *minimum, int *natural);
extern unsigned long gtk_socket_get_type(void);
extern void *gtk_socket_get_plug_window(void *socket);
extern void gtk_container_forall(void *container, void (*callback)(void *widget, void *data),
                                 void *data);
extern unsigned int g_idle_add_full(int priority, int (*function)(void *), void *data,
                                    void (*notify)(void *));
extern const char *g_get_prgname(void);
extern int gdk_screen_get_height(void *screen);
extern void gtk_widget_get_preferred_height_for_width(void *widget, int width, int *minimum,
                                                      int *natural);
extern int gtk_widget_get_mapped(void *widget);
extern unsigned long gtk_scrolled_window_get_type(void);
extern void gtk_scrolled_window_set_propagate_natural_height(void *scrolled, int propagate);
extern void gtk_window_set_geometry_hints(void *window, void *widget, void *geometry, int mask);
extern void gtk_window_resize(void *window, int width, int height);
extern void gtk_window_get_size(void *window, int *width, int *height);
extern void gdk_window_move_resize(void *window, int x, int y, int width, int height);
extern void gdk_window_get_frame_extents(void *window, void *rectangle);
extern int gdk_screen_get_monitor_at_window(void *screen, void *window);
extern void gdk_screen_get_monitor_workarea(void *screen, int monitor, void *rectangle);
extern unsigned long gtk_bin_get_type(void);
extern unsigned long gtk_button_get_type(void);
extern unsigned int g_signal_handlers_block_matched(void *instance, int mask, unsigned int signal,
                                                    unsigned int detail, void *closure,
                                                    void *func, void *data);
extern unsigned int g_signal_handlers_unblock_matched(void *instance, int mask,
                                                      unsigned int signal, unsigned int detail,
                                                      void *closure, void *func, void *data);
extern void g_signal_emit_by_name(void *instance, const char *signal, ...);
extern void *gtk_widget_get_toplevel(void *widget);
extern int gtk_icon_view_get_cell_rect(void *icon_view, void *path, void *cell, void *rectangle);
extern void gtk_tree_path_free(void *path);
extern unsigned long gtk_icon_view_get_type(void);
extern void *gtk_icon_view_get_path_at_pos(void *icon_view, int x, int y);
extern void gtk_icon_view_convert_widget_to_bin_window_coords(void *icon_view, int x, int y,
                                                              int *bin_x, int *bin_y);
extern int gtk_widget_get_scale_factor(void *widget);
extern unsigned long gtk_button_box_get_type(void);
extern void *gtk_bin_get_child(void *bin);
extern int gtk_widget_get_allocated_width(void *widget);
extern int gtk_widget_translate_coordinates(void *from, void *to, int x, int y, int *to_x, int *to_y);
extern void *gtk_cell_layout_get_area(void *cell_layout);
extern void gtk_cell_layout_clear_attributes(void *cell_layout, void *cell);
extern void gtk_orientable_set_orientation(void *orientable, int orientation);
extern void gtk_cell_renderer_get_padding(void *cell, int *xpad, int *ypad);
extern void gtk_cell_renderer_set_alignment(void *cell, float xalign, float yalign);
extern void gtk_cell_renderer_set_visible(void *cell, int visible);
extern void gtk_cell_renderer_get_alignment(void *cell, float *xalign, float *yalign);
extern void gtk_cell_renderer_set_padding(void *cell, int xpad, int ypad);
extern void gtk_cell_renderer_set_fixed_size(void *cell, int width, int height);
extern void g_object_get(void *object, const char *name, ...);
extern void *gtk_widget_get_style_context(void *widget);
extern void gtk_style_context_add_class(void *context, const char *name);
extern void *gtk_tree_view_get_model(void *tree_view);
extern int gtk_tree_view_column_get_expand(void *column);
extern void gtk_tree_view_column_set_expand(void *column, int expand);
extern void gtk_tree_view_column_set_fixed_width(void *column, int fixed_width);
extern int gtk_tree_view_column_get_fixed_width(void *column);
extern int gtk_tree_view_column_get_width(void *column);
extern int gtk_tree_view_column_get_visible(void *column);
extern unsigned long gtk_image_get_type(void);
extern unsigned long gtk_toolbar_get_type(void);
extern unsigned long gtk_grid_get_type(void);
extern int gdk_window_is_visible(void *window);
extern void cairo_paint_with_alpha(void *cr, double alpha);
extern void cairo_save(void *cr);
extern void cairo_restore(void *cr);
extern void cairo_new_sub_path(void *cr);
extern void cairo_close_path(void *cr);
extern void cairo_arc(void *cr, double x, double y, double radius, double from, double to);
extern void cairo_fill(void *cr);
extern void cairo_stroke(void *cr);
extern void cairo_set_line_width(void *cr, double width);
extern void cairo_set_line_cap(void *cr, int cap);
extern void cairo_set_source_rgba(void *cr, double red, double green, double blue, double alpha);
extern void gdk_cairo_set_source_pixbuf(void *cr, void *pixbuf, double x, double y);
extern int gdk_pixbuf_get_width(void *pixbuf);
extern int gdk_pixbuf_get_height(void *pixbuf);
extern void *gdk_pixbuf_new_from_file_at_size(const char *name, int width, int height,
                                              void **error);
extern void *gtk_icon_theme_get_default(void);
extern void *gtk_icon_theme_load_icon(void *theme, const char *name, int size, int flags,
                                      void **error);
extern void gtk_widget_get_allocation(void *widget, void *rectangle);
extern void gtk_widget_queue_draw_area(void *widget, int x, int y, int width, int height);
extern int gtk_widget_get_allocated_height(void *widget);
extern int XQueryTree(void *display, unsigned long window, unsigned long *root,
                      unsigned long *parent, unsigned long **children, unsigned int *count);
extern int XFree(void *data);
extern void gdk_window_add_filter(void *window, void *function, void *data);
extern void gdk_window_freeze_updates(void *window);
extern void gdk_window_thaw_updates(void *window);
extern int XFreePixmap(void *display, unsigned long pixmap);
extern void *gdk_display_get_default(void);
extern void gdk_x11_display_error_trap_push(void *display);
extern int gdk_x11_display_error_trap_pop(void *display);
extern void *gdk_x11_visual_get_xvisual(void *visual);
extern void *gdk_screen_get_rgba_visual(void *screen);
extern void g_free(void *memory);
extern char *g_strdup(const char *text);
extern int g_strcmp0(const char *one, const char *other);
extern char *gtk_widget_get_tooltip_text(void *widget);
extern void *g_module_open(const char *name, int flags);
extern int g_file_test(const char *filename, int test);
extern int g_module_symbol(void *module, const char *name, void **symbol);
extern long long g_get_monotonic_time(void);
extern void *gtk_get_current_event(void);
extern void *gtk_get_event_widget(void *event);
extern void gdk_event_free(void *event);

/* Built with -DTRIXIE_TRACE, the module writes when each step of a dissolve
 * or of the menu's fade happens on its program's standard error, a line
 * each: "TD", the monotonic clock in ms, what, and two numbers of it. For
 * measuring on a device; trixie-lib-build builds without it. */
#ifdef TRIXIE_TRACE
extern void g_printerr(const char *format, ...);
#define TR(what, a, b) g_printerr("TD %lu %s %lx %ld\n", (unsigned long)g_get_monotonic_time() / 1000, what, (unsigned long)(a), (long)(b))
#else
#define TR(what, a, b) ((void)0)
#endif
extern void *gdk_x11_get_default_xdisplay(void);
extern unsigned long XInternAtom(void *display, const char *name, int only_if_exists);
extern unsigned long XGetSelectionOwner(void *display, unsigned long selection);
extern int XChangeProperty(void *display, unsigned long window, unsigned long property,
                           unsigned long type, int format, int mode, const void *data, int count);
extern int XDeleteProperty(void *display, unsigned long window, unsigned long property);
extern int XFlush(void *display);
extern int XSync(void *display, int discard);
extern int XGetWindowProperty(void *display, unsigned long window, unsigned long property,
                              long offset, long length, int delete, unsigned long type,
                              unsigned long *actual_type, int *actual_format,
                              unsigned long *items, unsigned long *bytes_after,
                              unsigned char **data);
extern unsigned long XDefaultRootWindow(void *display);
extern int XDefaultScreen(void *display);
extern int XDisplayWidth(void *display, int screen);
extern int XDisplayHeight(void *display, int screen);
extern void *XDefaultVisual(void *display, int screen);
extern unsigned long XCreatePixmap(void *display, unsigned long drawable, unsigned int width,
                                   unsigned int height, unsigned int depth);
extern void *XCreateGC(void *display, unsigned long drawable, unsigned long mask, void *values);
extern int XCopyArea(void *display, unsigned long source, unsigned long target, void *gc, int x,
                     int y, unsigned int width, unsigned int height, int to_x, int to_y);
extern int XFreeGC(void *display, void *gc);
extern unsigned long XCreateColormap(void *display, unsigned long window, void *visual, int alloc);
extern int XFreeColormap(void *display, unsigned long colormap);
extern unsigned long XCreateWindow(void *display, unsigned long parent, int x, int y,
                                   unsigned int width, unsigned int height, unsigned int border,
                                   int depth, unsigned int kind, void *visual, unsigned long mask,
                                   void *attributes);
extern int XDestroyWindow(void *display, unsigned long window);
extern int XMapRaised(void *display, unsigned long window);
extern int XQueryPointer(void *display, unsigned long window, unsigned long *root,
                         unsigned long *child, int *root_x, int *root_y, int *x, int *y,
                         unsigned int *mask);
extern int XQueryExtension(void *display, const char *name, int *opcode, int *event, int *error);
extern int g_file_get_contents(const char *name, char **contents, unsigned long *length,
                               void **error);
extern int XGetWindowAttributes(void *display, unsigned long window, void *attributes);
extern int XSelectInput(void *display, unsigned long window, long mask);
extern void *g_value_get_boxed(const void *value);
extern const char *gtk_check_version(unsigned int, unsigned int, unsigned int);
extern unsigned long gtk_list_box_get_type(void);
extern int gtk_orientable_get_orientation(void *orientable);
extern unsigned long gtk_stack_sidebar_get_type(void);
extern void *gtk_stack_sidebar_get_stack(void *sidebar);
extern void gtk_stack_set_transition_type(void *stack, int type);
extern void gtk_stack_set_transition_duration(void *stack, unsigned int duration);
extern unsigned long gtk_toggle_button_get_type(void);
extern int gtk_toggle_button_get_active(void *button);
extern void g_signal_override_class_handler(const char *name, unsigned long type, void *handler);
extern void g_signal_chain_from_overridden_handler(void *instance, ...);
extern void g_signal_stop_emission_by_name(void *instance, const char *signal);
extern void gtk_grid_set_column_spacing(void *grid, unsigned int spacing);
extern void gtk_cell_layout_set_cell_data_func(void *layout, void *cell, void *function, void *data, void *destroy);
extern void gtk_tree_model_get(void *model, void *iter, ...);
extern void *gtk_stack_get_child_by_name(void *stack, const char *name);
extern int gtk_style_context_has_class(void *context, const char *name);
extern void *gtk_grid_get_child_at(void *grid, int left, int top);
extern void gtk_grid_insert_row(void *grid, int position);
extern void gtk_grid_attach(void *grid, void *child, int left, int top, int width, int height);
extern void gtk_container_remove(void *container, void *widget);
extern void *gtk_paned_get_child2(void *paned);
extern int gtk_image_get_pixel_size(void *image);
extern void gtk_image_set_pixel_size(void *image, int pixel_size);
extern int gtk_icon_size_lookup(int size, int *width, int *height);
extern void *g_object_new(unsigned long type, const char *name, ...);
extern void gtk_cell_layout_clear(void *cell_layout);
extern void gtk_cell_layout_pack_start(void *cell_layout, void *cell, int expand);
extern void gtk_cell_layout_add_attribute(void *cell_layout, void *cell, const char *attribute,
                                          int column);
extern void *gtk_tree_view_column_get_tree_view(void *column);
extern void gtk_tree_view_columns_autosize(void *tree_view);
extern void *gtk_scrolled_window_get_vscrollbar(void *scrolled_window);
extern int gtk_widget_get_visible(void *widget);
extern void *gtk_widget_get_parent(void *widget);
extern int gtk_tree_view_column_get_sort_column_id(void *column);
extern int gtk_tree_view_column_get_sizing(void *column);
extern void gtk_tree_view_column_set_visible(void *column, int visible);
extern void *gtk_tree_view_column_get_button(void *column);
extern void gtk_tree_view_column_set_sizing(void *column, int sizing);
extern int gtk_tree_model_get_iter_first(void *model, struct iter *iter);
extern int gtk_tree_model_iter_next(void *model, struct iter *iter);
extern unsigned long g_icon_get_type(void);
extern int g_type_is_a(unsigned long type, unsigned long is);
extern char *g_strstr_len(const char *text, long length, const char *needle);
extern void g_unsetenv(const char *variable);
extern const char *g_getenv(const char *variable);
extern char *g_icon_to_string(void *icon);
struct type_query {     /* GTypeQuery */
    unsigned long type;
    const char *type_name;
    unsigned int class_size, instance_size;
};
extern void g_type_query(unsigned long type, struct type_query *query);
extern void g_object_set_data_full(void *object, const char *key, void *data, void (*destroy)(void *));
extern int gdk_window_get_width(void *window);
extern int gdk_window_get_height(void *window);
extern unsigned long gdk_window_get_type(void);
extern int cairo_region_contains_rectangle(void *region, const struct rectangle *rectangle);
extern void gdk_window_set_invalidate_handler(void *window, void (*handler)(void *window, void *region));
extern void *gtk_tree_view_get_bin_window(void *tree_view);
extern unsigned long gtk_viewport_get_type(void);
extern void *gtk_viewport_get_bin_window(void *viewport);
extern void gdk_window_get_position(void *window, int *x, int *y);
extern void *g_hash_table_new_full(unsigned int (*hash)(const void *),
                                   int (*equal)(const void *, const void *),
                                   void (*key_destroy)(void *), void (*value_destroy)(void *));
extern int g_hash_table_lookup_extended(void *table, const void *key, void **orig_key, void **value);
extern int g_hash_table_insert(void *table, void *key, void *value);
extern void g_hash_table_remove_all(void *table);
extern unsigned int g_str_hash(const void *text);
extern int g_str_equal(const void *a, const void *b);
extern char *g_strdup_printf(const char *format, ...);
extern void *gtk_widget_get_screen(void *widget);
extern void *gtk_icon_theme_get_for_screen(void *screen);
extern void *gtk_icon_theme_lookup_by_gicon_for_scale(void *theme, void *icon, int size, int scale,
                                                      int flags);
extern void *gtk_icon_theme_lookup_icon_for_scale(void *theme, const char *name, int size,
                                                  int scale, int flags);
extern void *gtk_icon_info_load_surface(void *info, void *window, void **error);
extern int gdk_cairo_get_clip_rectangle(void *cr, struct rectangle *rect);
extern int gdk_rectangle_intersect(const struct rectangle *a, const struct rectangle *b,
                                   struct rectangle *dest);
extern int cairo_image_surface_get_width(void *surface);
extern int cairo_image_surface_get_height(void *surface);
extern void cairo_set_source_surface(void *cr, void *surface, double x, double y);
extern void cairo_rectangle(void *cr, double x, double y, double width, double height);
extern void cairo_surface_destroy(void *surface);
extern unsigned int g_hash_table_size(void *table);
extern void *cairo_image_surface_create(int format, int width, int height);
extern void cairo_surface_set_device_scale(void *surface, double x_scale, double y_scale);
extern void *cairo_create(void *surface);
extern void cairo_destroy(void *cr);
extern int gtk_widget_get_state_flags(void *widget);
extern unsigned long gtk_adjustment_get_type(void);
extern int gtk_widget_get_realized(void *widget);
extern void *gtk_scrollable_get_vadjustment(void *scrollable);
extern void *gtk_scrollable_get_hadjustment(void *scrollable);
extern double gtk_adjustment_get_value(void *adjustment);
extern void *gdk_window_get_children(void *window);
extern void gdk_window_get_user_data(void *window, void **data);
extern void gdk_window_move(void *window, int x, int y);
extern double gtk_adjustment_get_lower(void *adjustment);
extern double gtk_adjustment_get_upper(void *adjustment);
extern double gtk_adjustment_get_page_size(void *adjustment);
extern unsigned int gtk_widget_add_tick_callback(void *widget, int (*callback)(void *, void *, void *),
                                                 void *data, void (*destroy)(void *));
extern long long gdk_frame_clock_get_frame_time(void *clock);
extern int gdk_event_get_scroll_deltas(const void *event, double *x, double *y);
extern void *g_malloc0(unsigned long size);
extern void cairo_surface_flush(void *surface);
extern void *gdk_window_create_similar_surface(void *window, int content, int width, int height);
extern void cairo_paint(void *cr);
extern unsigned char *cairo_image_surface_get_data(void *surface);
extern int cairo_image_surface_get_stride(void *surface);
extern int gtk_tree_model_get_iter(void *model, struct iter *iter, void *path);
extern int gtk_tree_model_get_n_columns(void *model);
extern unsigned long gtk_tree_model_get_column_type(void *model, int column);
extern void gtk_tree_view_column_cell_set_cell_data(void *column, void *model, struct iter *iter,
                                                    int is_expander, int is_expanded);
extern void gtk_tree_view_column_cell_get_size(void *column, const void *cell_area, int *x_offset,
                                               int *y_offset, int *width, int *height);

struct list {
    void *data;
    struct list *next;
    struct list *prev;
};

/* Whether the widget of a signal is a dialog's window. */
static void *dialog(const void *values)
{
    void *widget = g_value_get_object(values);

    if (widget == (void *)0 ||
        !g_type_check_instance_is_a(widget, gtk_window_get_type()) ||
        gtk_window_get_window_type(widget) != TOPLEVEL ||
        gtk_window_get_type_hint(widget) != DIALOG)
        return (void *)0;
    return widget;
}

/* The labels in a container, and in the containers in it, that name
 * another control (their mnemonic widget, not one they are in): taken away,
 * their text the controls' tooltips. DEPTH containers deep at most. */
static void unlabel_in(void *container, int depth)
{
    void *children = gtk_container_get_children(container);
    struct list *child;

    for (child = children; child != (void *)0; child = child->next) {
        void *named;

        if (g_type_check_instance_is_a(child->data, gtk_label_get_type())) {
            named = gtk_label_get_mnemonic_widget(child->data);
            if (named == (void *)0 || gtk_widget_is_ancestor(child->data, named))
                continue;
            gtk_widget_set_tooltip_text(named, gtk_label_get_text(child->data));
            gtk_widget_hide(child->data);
        } else if (depth > 0 &&
                   g_type_check_instance_is_a(child->data, gtk_container_get_type())) {
            unlabel_in(child->data, depth - 1);
        }
    }
    g_list_free(children);
}

/* A file dialog's page of other locations (GtkPlacesView), in a container
 * or the containers in it: the labels of its controls taken away, and the
 * pages beside it (a GtkStack) no longer as wide as it. DEPTH containers
 * deep at most. */
static void unlabel_places(void *container, unsigned long places, int depth)
{
    void *children = gtk_container_get_children(container);
    struct list *child;

    for (child = children; child != (void *)0; child = child->next) {
        if (g_type_check_instance_is_a(child->data, places)) {
            unlabel_in(child->data, 4);
            if (g_type_check_instance_is_a(container, gtk_stack_get_type()))
                gtk_stack_set_hhomogeneous(container, 0);
        } else if (depth > 0 &&
                   g_type_check_instance_is_a(child->data, gtk_container_get_type())) {
            unlabel_places(child->data, places, depth - 1);
        }
    }
    g_list_free(children);
}

/* A file dialog: the labels of the controls the program added, and of the
 * page of other locations. */
static void unlabel(void *widget)
{
    unsigned long places = g_type_from_name("GtkPlacesView");
    void *extra;

    if (!g_type_check_instance_is_a(widget, gtk_file_chooser_get_type()))
        return;
    extra = gtk_file_chooser_get_extra_widget(widget);
    if (extra != (void *)0 && g_type_check_instance_is_a(extra, gtk_container_get_type()))
        unlabel_in(extra, 4);
    if (places != 0)
        unlabel_places(widget, places, 12);
}

/* A list of files: its dates on one line, in a column as wide as a long
 * one. The column of dates (and times) has two cells of text, the only
 * one that has; GTK sizes it for the text as GTK's theme has it, so a date
 * in larger text wrapped, and its row was higher than the others. */
static void fit_dates(void *list)
{
    void *columns = gtk_tree_view_get_columns(list);
    struct list *column;

    for (column = columns; column != (void *)0; column = column->next) {
        void *cells = gtk_cell_layout_get_cells(column->data);
        struct list *cell;
        int texts = 0, others = 0, least, width;

        for (cell = cells; cell != (void *)0; cell = cell->next) {
            if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                texts++;
            else
                others++;
        }
        if (texts == 2 && others == 0) {
            for (cell = cells; cell != (void *)0; cell = cell->next)
                g_object_set(cell->data, "ellipsize", END, (void *)0);
            g_object_set(((struct list *)cells)->data, "text", LONG_DATE, (void *)0);
            gtk_cell_renderer_get_preferred_width(((struct list *)cells)->data, list,
                                                  &least, &width);
            g_object_set(((struct list *)cells)->data, "text", (void *)0, (void *)0);
            gtk_tree_view_column_set_min_width(column->data, width + 4);
        }
        g_list_free(cells);
    }
    g_list_free(columns);
}

/* The lists of files in a container, and in the containers in it: dates on
 * one line, and if TAP, a tap opens what it is on. DEPTH containers deep at
 * most. */
static void lists(void *container, int tap, int depth)
{
    void *children = gtk_container_get_children(container);
    struct list *child;

    for (child = children; child != (void *)0; child = child->next) {
        if (g_type_check_instance_is_a(child->data, gtk_tree_view_get_type())) {
            fit_dates(child->data);
            if (tap)
                gtk_tree_view_set_activate_on_single_click(child->data, 1);
        } else if (depth > 0 &&
                   g_type_check_instance_is_a(child->data, gtk_container_get_type())) {
            lists(child->data, tap, depth - 1);
        }
    }
    g_list_free(children);
}

/* A file dialog: sized for a finger, the program's first. A dialog to open
 * a file opens a folder or a file with one tap; one to save, where a tap on
 * a file would save over it, keeps two. */
/* The finger style, for every window of the program, once: as its first
 * widget is realized. */
static void style(void)
{
    static void *provider;
    void *screen;

    if (provider == (void *)0 && (screen = gdk_screen_get_default()) != (void *)0) {
        provider = gtk_css_provider_new();
        gtk_css_provider_load_from_data(provider, STYLE, -1, (void **)0);
        gtk_style_context_add_provider_for_screen(screen, provider, STYLED);
    }
}

static void touch(void *widget)
{
    if (!g_type_check_instance_is_a(widget, gtk_file_chooser_get_type()))
        return;
    lists(widget, gtk_file_chooser_get_action(widget) == OPEN, 12);
}

/* A label of the places beside a file dialog's files: shortened with "..."
 * where it does not fit, so that the places can be narrower than their
 * longest name ("Other Locations"). The rows come and go after the dialog is
 * made, so each label is seen as it is made. */
/* Thunar's icon renderer one size larger: its sizes are ThunarIconSize's
 * values, in pixels. */
static void larger(void *renderer)
{
    static const int sizes[] = { 16, 24, 32, 48, 64, 96, 128 };
    unsigned int i;
    int size = 0;

    g_object_get(renderer, "size", &size, (void *)0);
    for (i = 0; i + 1 < sizeof(sizes) / sizeof(sizes[0]); i++) {
        if (sizes[i] == size) {
            g_object_set(renderer, "size", sizes[i + 1], (void *)0);
            return;
        }
    }
}

/* Thunar's side pane: each place an icon, without its name, centred, so the
 * pane can be narrow, and the groups (Places, Devices, Network) without
 * their headings, as far apart as the places, a line between them. Thunar packs one column with a
 * bold heading, an empty text cell that indents the places, the icon, the
 * name, a spinner, an eject icon and an empty text cell that keeps the eject
 * icon off the scroll bar. The column's cells are stacked instead of put
 * side by side. The space between places, ITEM_GAP pixels, is half above
 * each, in the first empty cell, and half below, in the name's cell, its
 * text too small to see; the second empty cell, a blank line when stacked,
 * is hidden (the empty cells and the heading are the text cells padded 6
 * across; the heading alone is padded 4 down). The icons are one of
 * Thunar's sizes larger than its setting (View, Side Pane, Icon Size, which
 * trixie-scale sets for the screen): 32 for 24. */
/* The heading of a group of Thunar's side pane, but the first: a line 1
 * pixel high across the pane, between the groups, as the Whisker menu has
 * between its categories. Other rows do not show the heading's cell. */
static void group_line(void *column, void *cell, void *model, struct iter *row, void *data)
{
    struct iter first;
    int header = 0;

    (void)column; (void)data;
    gtk_tree_model_get(model, row, IS_HEADER, &header, -1);
    if (header && gtk_tree_model_get_iter_first(model, &first) &&
        first.user_data == row->user_data && first.user_data2 == row->user_data2)
        header = 0;
    gtk_cell_renderer_set_visible(cell, header);
}

static void stack_places(void *view)
{
    unsigned long icon = g_type_from_name("ThunarShortcutsIconRenderer");
    void *columns;
    struct list *column;

    /* Once: the heading is known by Thunar's padding, which this changes. */
    if (g_object_get_data(view, STACKED) != (void *)0)
        return;
    g_object_set_data(view, STACKED, view);
    gtk_style_context_add_class(gtk_widget_get_style_context(view), PLACES);
    columns = gtk_tree_view_get_columns(view);

    for (column = columns; column != (void *)0; column = column->next) {
        void *cells = gtk_cell_layout_get_cells(column->data);
        struct list *cell;
        int seen_icon = 0;

        gtk_orientable_set_orientation(gtk_cell_layout_get_area(column->data), VERTICAL);
        for (cell = cells; cell != (void *)0; cell = cell->next) {
            int xpad, ypad;

            gtk_cell_renderer_get_padding(cell->data, &xpad, &ypad);
            if (!g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type())) {
                gtk_cell_renderer_set_alignment(cell->data, 0.5f, 0.5f);
                if (icon != 0 && g_type_check_instance_is_a(cell->data, icon)) {
                    /* As high as the icon: Thunar draws a device's icon or
                     * Recent's as large as its cell, so with more room they
                     * would be larger than the others. */
                    larger(cell->data);
                    seen_icon = 1;
                }
            } else if (xpad == 6 && ypad == 4) {
                /* The heading: a line between the groups instead of its
                 * text (group_line), so a heading's row is that line, and
                 * the groups are as far apart as the places. */
                gtk_cell_layout_clear_attributes(column->data, cell->data);
                g_object_set(cell->data, "text", "", "cell-background", GROUP_LINE, (void *)0);
                gtk_cell_renderer_set_padding(cell->data, 0, 0);
                gtk_cell_renderer_set_fixed_size(cell->data, -1, 1);
                gtk_cell_layout_set_cell_data_func(column->data, cell->data, (void *)group_line,
                                                   (void *)0, (void *)0);
            } else if (xpad == 6 && !seen_icon) {
                /* The empty cell before the icon, shown on places' rows:
                 * half the space between places, above each. */
                g_object_set(cell->data, "text", "", (void *)0);
                gtk_cell_renderer_set_padding(cell->data, 0, 0);
                gtk_cell_renderer_set_fixed_size(cell->data, -1, ITEM_GAP / 2);
            } else if (xpad == 6) {
                /* The empty cell beside the eject icon. */
                gtk_cell_layout_clear_attributes(column->data, cell->data);
                gtk_cell_renderer_set_visible(cell->data, 0);
            } else {
                /* The name, shown on places' rows: the other half of the
                 * space, below each, its text too small to see. Thunar
                 * shows the empty cell after the eject icon only beside
                 * one, and changes that as its scroll bar comes and goes. */
                gtk_cell_renderer_set_padding(cell->data, 0, 0);
                gtk_cell_renderer_set_fixed_size(cell->data, -1, ITEM_GAP / 2);
                g_object_set(cell->data, "scale", 0.01, "scale-set", 1, (void *)0);
            }
        }
        g_list_free(cells);
    }
    g_list_free(columns);
}

/* A list's rows ROW_PAD pixels taller above and below: the first text cell
 * (the file's name) is padded, once. Padding every cell adds up, as Thunar
 * makes its rows as high as all its cells together, and a style rule's
 * padding does so too. */
static void pad_rows(void *list)
{
    void *columns;
    struct list *column;

    if (g_object_get_data(list, PADDED) != (void *)0)
        return;
    g_object_set_data(list, PADDED, list);
    columns = gtk_tree_view_get_columns(list);
    for (column = columns; column != (void *)0; column = column->next) {
        void *cells = gtk_cell_layout_get_cells(column->data);
        struct list *cell;
        int done = 0;

        for (cell = cells; cell != (void *)0 && !done; cell = cell->next) {
            int xpad, ypad;

            if (!g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                continue;
            gtk_cell_renderer_get_padding(cell->data, &xpad, &ypad);
            gtk_cell_renderer_set_padding(cell->data, xpad, ypad + ROW_PAD);
            done = 1;
        }
        g_list_free(cells);
        if (done)
            break;
    }
    g_list_free(columns);
}

/* Thunar's list laid out: the type column a TYPE_SHARE-th of the room the
 * other columns leave the name and the type, the name the rest (GTK shares
 * room only equally). The room is the width of the frame the list scrolls
 * in, less its scroll bar: the list itself is as wide as its columns, and
 * the width in view is the last layout's until the list is laid out again,
 * so either kept the type as wide as on the screen before it turned. Set
 * only when it changes, as setting it lays the list out again, and just
 * after this layout: GTK takes a width set during one only at the next. */
static int resplit(void *type)
{
    void *list = gtk_tree_view_column_get_tree_view(type);

    gtk_tree_view_column_set_fixed_width(type, (int)(long)g_object_get_data(type, WANTED));
    /* A column keeps the width it had once wider, until the columns are
     * sized again. */
    if (list != (void *)0)
        gtk_tree_view_columns_autosize(list);
    g_object_set_data(type, WANTED, (void *)0);
    g_object_unref(type);
    return 0;
}

/* A column hidden or shown again (split), just after a layout too. */
static int reshow(void *column)
{
    void *list = gtk_tree_view_column_get_tree_view(column);

    gtk_tree_view_column_set_visible(column, g_object_get_data(column, NARROW) == (void *)0);
    /* the other columns kept the widths they had in a wider list */
    if (list != (void *)0)
        gtk_tree_view_columns_autosize(list);
    g_object_unref(column);
    return 0;
}

/* The type and the dates hidden for a narrow list (NARROW: the column's
 * width when it was hidden, plus one), or shown again. */
static void narrow_column(void *column, int narrow)
{
    if (narrow && gtk_tree_view_column_get_visible(column)) {
        g_object_set_data(column, NARROW,
                          (void *)(long)(gtk_tree_view_column_get_width(column) + 1));
        g_timeout_add(0, reshow, g_object_ref(column));
    } else if (!narrow && g_object_get_data(column, NARROW) != (void *)0) {
        g_object_set_data(column, NARROW, (void *)0);
        g_timeout_add(0, reshow, g_object_ref(column));
    }
}

static void split(void *frame, void *allocation, void *data)
{
    void *list = gtk_bin_get_child(frame);
    void *type = list != (void *)0 ? g_object_get_data(list, SPLIT) : (void *)0;
    void *bar = gtk_scrolled_window_get_vscrollbar(frame);
    void *columns;
    struct list *column;
    int room = gtk_widget_get_allocated_width(frame), width, narrow;

    (void)allocation; (void)data;
    if (type == (void *)0)
        return;
    if (bar != (void *)0 && gtk_widget_get_visible(bar))
        room -= gtk_widget_get_allocated_width(bar);
    /* The room the other columns leave, as if the columns hidden for a
     * narrow list were shown: so they are shown again only once the list
     * is wide enough for them. */
    columns = gtk_tree_view_get_columns(list);
    for (column = columns; column != (void *)0; column = column->next) {
        int id = gtk_tree_view_column_get_sort_column_id(column->data);

        if (id == NAME_COLUMN || id == TYPE_COLUMN)
            continue;
        if (gtk_tree_view_column_get_visible(column->data))
            room -= gtk_tree_view_column_get_width(column->data);
        else if (HIDES_NARROW(id))
            room -= (int)(long)g_object_get_data(column->data, NARROW);
    }
    /* A list too narrow for the type to have its share and the name three
     * times that, as on an upright phone, shows only the name and the size
     * (no type, dates, location or recency): the name gets the room, and the icon says what kind of file it is. Shown
     * again once the list is wide enough (and again hidden if Thunar showed
     * them, as when its columns change). */
    narrow = room < TYPE_SHARE * SHARED_LEAST;
    narrow_column(type, narrow);
    for (column = columns; column != (void *)0; column = column->next) {
        int id = gtk_tree_view_column_get_sort_column_id(column->data);

        if (HIDES_NARROW(id))
            narrow_column(column->data, narrow);
    }
    g_list_free(columns);
    if (narrow)
        return;
    width = room / TYPE_SHARE;
    if (gtk_tree_view_column_get_fixed_width(type) != width &&
        (long)g_object_get_data(type, WANTED) != width) {
        if (g_object_get_data(type, WANTED) == (void *)0)
            g_timeout_add(0, resplit, g_object_ref(type));
        g_object_set_data(type, WANTED, (void *)(long)width);
    }
}

/* The columns of Thunar's list as wide as what they show, and no wider:
 * GTK's default lets a column grow and never shrink back, and the size
 * column was left wider than half the window. The name and the type take
 * the room that is left, shortened. Not when Thunar keeps its columns at
 * fixed widths (View, Configure Columns). */
/* The columns that show what is in the rows, not the name or the type, as
 * wide as the widest row of the folder now shown, or their heading: GTK
 * keeps such a column as wide as the widest row it measured since it was
 * made, sized again or not, and the sizes of Computer's disks left the
 * size column wider than an upright phone's list in the folder opened next,
 * the name at its least. Measured as a folder ends loading, at most
 * MEASURED_ROWS rows. */
static int autosize(void *list)
{
    void *model = gtk_tree_view_get_model(list);
    void *columns = gtk_tree_view_get_columns(list);
    struct list *column;

    for (column = columns; column != (void *)0; column = column->next) {
        void *button = gtk_tree_view_column_get_button(column->data);
        void *cells;
        struct list *cell;
        int kept[KEPT], n;
        struct iter row;
        int widest = 0, least, rows = 0;

        if (g_object_get_data(column->data, MEASURED) == (void *)0)
            continue;
        if (button != (void *)0) {
            gtk_widget_get_preferred_width(button, &least, &widest);
            widest += SEPARATOR;
        }
        /* measured in full: a cell that ends in an ellipsis asks for room
         * for a few letters only */
        cells = gtk_cell_layout_get_cells(column->data);
        for (cell = cells, n = 0; cell != (void *)0 && n < KEPT; cell = cell->next, n++)
            if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type())) {
                g_object_get(cell->data, "ellipsize", &kept[n], (void *)0);
                g_object_set(cell->data, "ellipsize", NONE, (void *)0);
            }
        if (model != (void *)0 && gtk_tree_model_get_iter_first(model, &row)) {
            do {
                int x, y, width, height;

                gtk_tree_view_column_cell_set_cell_data(column->data, model, &row, 0, 0);
                gtk_tree_view_column_cell_get_size(column->data, (void *)0, &x, &y, &width, &height);
                if (width + SEPARATOR > widest)
                    widest = width + SEPARATOR;
            } while (++rows < MEASURED_ROWS && gtk_tree_model_iter_next(model, &row));
        }
        for (cell = cells, n = 0; cell != (void *)0 && n < KEPT; cell = cell->next, n++)
            if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                g_object_set(cell->data, "ellipsize", kept[n], (void *)0);
        g_list_free(cells);
        gtk_tree_view_column_set_sizing(column->data, FIXED);
        if (widest > 0 && gtk_tree_view_column_get_fixed_width(column->data) != widest)
            gtk_tree_view_column_set_fixed_width(column->data, widest);
    }
    g_list_free(columns);
    g_object_unref(list);
    return 0;
}

static void folder_changed(void *view, void *spec, void *list)
{
    (void)view; (void)spec;
    g_timeout_add(0, autosize, g_object_ref(list));
}

static void fit_columns(void *list)
{
    void *columns = gtk_tree_view_get_columns(list);
    struct list *column;

    for (column = columns; column != (void *)0; column = column->next) {
        void *cells = gtk_cell_layout_get_cells(column->data);
        struct list *cell;
        int id = gtk_tree_view_column_get_sort_column_id(column->data);
        int grows = gtk_tree_view_column_get_sizing(column->data) == GROW_ONLY;

        if (id <= LAST_DATE_COLUMN && cells != (void *)0 &&
            g_object_get_data(column->data, CENTRED) == (void *)0) {
            /* A date centred under its heading: the date columns' cell
             * is the one the other text columns share, so a date column
             * gets one of its own, of Thunar's kind, centred. */
            void *shared = ((struct list *)cells)->data;
            void *own = g_object_new(*(unsigned long *)*(void **)shared, "xalign", 0.5,
                                     "ellipsize", END, (void *)0);
            int xpad, ypad;

            g_object_set_data(column->data, CENTRED, own);
            gtk_cell_renderer_get_padding(shared, &xpad, &ypad);
            gtk_cell_renderer_set_padding(own, xpad, ypad);
            gtk_cell_layout_clear(column->data);
            gtk_cell_layout_pack_start(column->data, own, 1);
            gtk_cell_layout_add_attribute(column->data, own, "text", id);
            g_list_free(cells);
            cells = gtk_cell_layout_get_cells(column->data);
        }
        if (grows && (id == NAME_COLUMN || id == TYPE_COLUMN)) {
            /* The name and the type share the room the others leave, and
             * a long one ends in an ellipsis: as wide as the longest, the
             * name pushed the date off an upright phone's screen. The name
             * takes what split() leaves it. */
            gtk_tree_view_column_set_sizing(column->data, FIXED);
            gtk_tree_view_column_set_fixed_width(column->data, SHARED_LEAST);
            gtk_tree_view_column_set_expand(column->data, id == NAME_COLUMN);
            if (id == TYPE_COLUMN && g_object_get_data(list, SPLIT) == (void *)0) {
                g_object_set_data(list, SPLIT, column->data);
                g_signal_connect_data(gtk_widget_get_parent(list), "size-allocate",
                                      (void *)split, (void *)0, (void *)0, 0);
            }
            for (cell = cells; cell != (void *)0; cell = cell->next)
                if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                    g_object_set(cell->data, "ellipsize", END, (void *)0);
        } else if (grows && !gtk_tree_view_column_get_expand(column->data)) {
            /* as wide as the folder's rows (autosize) */
            gtk_tree_view_column_set_sizing(column->data, AUTOSIZE);
            g_object_set_data(column->data, MEASURED, column->data);
        }
        /* The sizes (Thunar's one right-aligned cell, which the size
         * columns share) SIZE_PAD pixels further from each side, once. */
        for (cell = cells; cell != (void *)0; cell = cell->next) {
            float xalign, yalign;
            int xpad, ypad;

            if (!g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()) ||
                g_object_get_data(cell->data, PADDED) != (void *)0)
                continue;
            gtk_cell_renderer_get_alignment(cell->data, &xalign, &yalign);
            if (xalign < 0.99f)
                continue;
            g_object_set_data(cell->data, PADDED, cell->data);
            gtk_cell_renderer_get_padding(cell->data, &xpad, &ypad);
            gtk_cell_renderer_set_padding(cell->data, xpad + SIZE_PAD, ypad);
        }
        g_list_free(cells);
    }
    g_list_free(columns);
}

static int narrow(void *view);
static int volume_control(void *widget);
static void fit_content(void *window);

/* The labels of a bar's buttons as wide as the screen leaves them room for:
 * GTK gives the buttons of a bar the least width they allow, which for a
 * label that can be shortened is an ellipsis alone, whatever the room. Each
 * label asks for as much of its text as the window can hold within the
 * screen's width, the room shared evenly, any a label does not need going
 * to the other. Again when the screen's size changes, as the device turns. */
/* ROOM shared by N, at most BAR_LABELS: by constants, as a division by a
 * variable needs a helper from a C library on 32-bit ARM, which this has not. */
static int share(int room, int n)
{
    switch (n) {
    case 1: return room;
    case 2: return room / 2;
    case 3: return room / 3;
    default: return room / 4;
    }
}

static int refit(void *box);

static int fit_bar(void *box)
{
    void *top = gtk_widget_get_ancestor(box, gtk_window_get_type());
    void *buttons = gtk_container_get_children(box);
    void *labels[BAR_LABELS];
    int least[BAR_LABELS], want[BAR_LABELS], count = 0, i, room, smallest, widest;
    struct list *button;

    for (button = buttons; button != (void *)0 && count < BAR_LABELS; button = button->next) {
        void *label = g_type_check_instance_is_a(button->data, gtk_bin_get_type()) ?
                      gtk_bin_get_child(button->data) : (void *)0;

        if (label == (void *)0 || !g_type_check_instance_is_a(label, gtk_label_get_type()) ||
            !gtk_widget_get_visible(button->data))
            continue;
        gtk_widget_set_size_request(label, -1, -1);
        gtk_widget_get_preferred_width(label, &least[count], &widest);
        want[count] = widest - least[count];
        labels[count++] = label;
    }
    g_list_free(buttons);
    if (top != (void *)0 && count > 0) {
        gtk_widget_get_preferred_width(top, &smallest, &widest);
        room = gdk_screen_get_width(gdk_screen_get_default()) - smallest;
        /* the room shared, the smallest want first */
        for (i = 0; i < count; i++) {
            int j, k = i, give;

            for (j = i + 1; j < count; j++)
                if (want[j] < want[k])
                    k = j;
            if (k != i) {
                void *l = labels[i];
                int a = least[i], w = want[i];

                labels[i] = labels[k]; least[i] = least[k]; want[i] = want[k];
                labels[k] = l; least[k] = a; want[k] = w;
            }
            give = room > 0 ? share(room, count - i) : 0;
            if (give > want[i])
                give = want[i];
            room -= give;
            gtk_widget_set_size_request(labels[i], least[i] + give, -1);
            want[i] -= give;
            least[i] += give;
        }
        /* The bar may make its buttons as wide as one another, so a label
         * given more widens the window by more: the last one, which wants
         * the most, gets as much more as keeps the window within the
         * screen, found by halves. */
        i = count - 1;
        {
            int low = 0, high = want[i], screen = gdk_screen_get_width(gdk_screen_get_default());

            while (low < high) {
                int middle = low + (high - low + 1) / 2;

                gtk_widget_set_size_request(labels[i], least[i] + middle, -1);
                gtk_widget_get_preferred_width(top, &smallest, &widest);
                if (smallest <= screen)
                    low = middle;
                else
                    high = middle - 1;
            }
            gtk_widget_set_size_request(labels[i], least[i] + low, -1);
        }
        g_timeout_add(REMAXIMIZE_MS, refit, g_object_ref(box));
    }
    g_object_unref(box);
    return 0;
}

/* After its bar was fitted, a window that still asks for more than the
 * screen (what is beside the bar grew, as the side pane filled) fitted again,
 * REFITS times at most, and then one wider than the screen maximized
 * (again): the window manager leaves a maximized window it could not fit as
 * it was. A maximized one is taken out of being maximized first, as
 * maximizing it again alone is not seen. */
static int maximize(void *top)
{
    gtk_window_maximize(top);
    g_object_unref(top);
    return 0;
}

static int refit(void *box)
{
    void *top = gtk_widget_get_ancestor(box, gtk_window_get_type());
    int screen = gdk_screen_get_width(gdk_screen_get_default()), smallest, widest;
    long tries = (long)g_object_get_data(box, REFITTED);

    if (top != (void *)0) {
        gtk_widget_get_preferred_width(top, &smallest, &widest);
        if (smallest > screen && tries < REFITS) {
            g_object_set_data(box, REFITTED, (void *)(tries + 1));
            return fit_bar(box);
        }
        if (gtk_widget_get_allocated_width(top) > screen) {
            if (gtk_window_is_maximized(top)) {
                gtk_window_unmaximize(top);
                g_timeout_add(REMAXIMIZE_MS, maximize, g_object_ref(top));
            } else
                gtk_window_maximize(top);
        }
    }
    g_object_unref(box);
    return 0;
}

static void screen_changed(void *screen, void *box)
{
    (void)screen;
    g_object_set_data(box, REFITTED, (void *)0);
    g_timeout_add(0, fit_bar, g_object_ref(box));
}

/* The buttons of the bar at the foot of Thunar's window (Trash's
 * "Restore Selected Items" and "Empty Trash") side by side, shortened with an
 * ellipsis as far as the screen needs (fit_bar): in full they made the window
 * wider than an upright phone. A label is shortened as it joins the window,
 * before the window is first sized (a window wider than the screen as it is
 * shown is not maximized), and fitted (fit) as it is realized. */
static int bar_label(void *widget, int fit)
{
    static unsigned long window, infobar;
    void *box;

    if (!g_type_check_instance_is_a(widget, gtk_label_get_type()))
        return 0;
    if (window == 0)
        window = g_type_from_name("ThunarWindow");
    if (infobar == 0)
        infobar = g_type_from_name("GtkInfoBar");
    if (infobar == 0 || window == 0 || gtk_widget_get_ancestor(widget, infobar) == (void *)0 ||
        gtk_widget_get_ancestor(widget, gtk_button_get_type()) == (void *)0 ||
        gtk_widget_get_ancestor(widget, window) == (void *)0)
        return 0;
    box = gtk_widget_get_ancestor(widget, gtk_button_box_get_type());
    gtk_label_set_ellipsize(widget, END);
    if (box != (void *)0 && g_object_get_data(box, FOLLOWED) == (void *)0) {
        g_object_set_data(box, FOLLOWED, box);
        g_signal_connect_object(gdk_screen_get_default(), "size-changed",
                                (void *)screen_changed, box, 0);
    }
    if (fit && box != (void *)0)
        fit_bar(g_object_ref(box));
    return 1;
}

/* A widget is put in a window, or moved to another. */
static int joined(void *hint, unsigned int count, const void *values, void *data)
{
    void *widget = g_value_get_object(values);

    (void)hint; (void)count; (void)data;
    if (widget != (void *)0)
        bar_label(widget, 0);
    return 1;
}

static void shorten(void *widget)
{
    static unsigned long places, shortcuts, details, window, statusbar;

    /* A text field (the folder's name as it is typed, the search) asks
     * for room for few letters, and grows into what there is: one that asked
     * for 45 made the dialog wider than an upright phone as it showed. */
    if (g_type_check_instance_is_a(widget, gtk_entry_get_type()) &&
        gtk_widget_get_ancestor(widget, gtk_file_chooser_widget_get_type()) != (void *)0) {
        gtk_entry_set_width_chars(widget, ENTRY_CHARS);
        return;
    }
    /* The icons of Thunar's toolbar (back, forward, up, home, search) a
     * third larger than the size they ask for, which the screen's scale
     * sets: easier to tap. */
    if (window == 0)
        window = g_type_from_name("ThunarWindow");
    if (window != 0 && g_type_check_instance_is_a(widget, gtk_image_get_type()) &&
        gtk_widget_get_ancestor(widget, gtk_toolbar_get_type()) != (void *)0 &&
        gtk_widget_get_ancestor(widget, window) != (void *)0 &&
        g_object_get_data(widget, PADDED) == (void *)0) {
        int size = 0, width, height;

        g_object_set_data(widget, PADDED, widget);
        g_object_get(widget, "icon-size", &size, (void *)0);
        if (gtk_image_get_pixel_size(widget) > 0)
            height = gtk_image_get_pixel_size(widget);
        else if (!gtk_icon_size_lookup(size, &width, &height))
            return;
        gtk_image_set_pixel_size(widget, height * 4 / 3);
        return;
    }
    /* Thunar's list of files (View, as Detailed List): text a little
     * larger (a style rule), rows a little apart (pad_rows). */
    if (details == 0)
        details = g_type_from_name("ThunarDetailsView");
    if (details != 0 && g_type_check_instance_is_a(widget, details)) {
        void *list = gtk_bin_get_child(widget);

        gtk_style_context_add_class(gtk_widget_get_style_context(widget), FILES);
        if (list != (void *)0 && g_type_check_instance_is_a(list, gtk_tree_view_get_type())) {
            pad_rows(list);
            fit_columns(list);
            if (g_object_get_data(widget, FOLLOWED) == (void *)0) {
                g_object_set_data(widget, FOLLOWED, list);
                /* as a folder starts and ends loading */
                g_signal_connect_data(widget, "notify::loading", (void *)folder_changed,
                                      list, (void *)0, 0);
                g_timeout_add(300, autosize, g_object_ref(list));
            }
        }
        return;
    }
    /* A status bar: its colour to the window's edges. GTK keeps it 10
     * pixels in from them (properties of the widget, not of its style),
     * where the window's colour shows; the 10 pixels are inside it instead
     * (padding, in STYLE), so its text stays where it was. Its text has
     * STATUS_ROOM pixels above and below it, not GTK's 4. */
    if (statusbar == 0)
        statusbar = g_type_from_name("GtkStatusbar");
    if (statusbar != 0 && g_type_check_instance_is_a(widget, statusbar)) {
        void *area = gtk_statusbar_get_message_area(widget);

        gtk_widget_set_margin_start(widget, 0);
        gtk_widget_set_margin_end(widget, 0);
        if (area != (void *)0) {
            gtk_widget_set_margin_top(area, STATUS_ROOM);
            gtk_widget_set_margin_bottom(area, STATUS_ROOM);
            /* Thunar's: its text at the right end of the bar */
            if (g_type_check_instance_is_a(widget, g_type_from_name("ThunarStatusbar")))
                gtk_widget_set_halign(area, 2 /* GTK_ALIGN_END */);
        }
        return;
    }
    if (shortcuts == 0)
        shortcuts = g_type_from_name("ThunarShortcutsView");
    if (shortcuts != 0 && g_type_check_instance_is_a(widget, shortcuts)) {
        stack_places(widget);
        g_timeout_add(100, narrow, g_object_ref(widget));
        return;
    }
    if (!g_type_check_instance_is_a(widget, gtk_label_get_type()))
        return;
    if (bar_label(widget, 1))
        return;
    if (places == 0)
        places = g_type_from_name("GtkPlacesSidebar");
    if (places != 0 && gtk_widget_get_ancestor(widget, places) != (void *)0 &&
        gtk_widget_get_ancestor(widget, gtk_file_chooser_widget_get_type()) != (void *)0)
        gtk_label_set_ellipsize(widget, END);
}

/* How much wider than it is a label needs to be to show in full (less than
 * nothing where it has room to spare): the most of any in WIDGET. */
static void short_of(void *widget, int *most)
{
    if (g_type_check_instance_is_a(widget, gtk_label_get_type())) {
        int least, width;

        gtk_widget_get_preferred_width(widget, &least, &width);
        if (gtk_widget_get_allocated_width(widget) > 1 &&
            width - gtk_widget_get_allocated_width(widget) > *most)
            *most = width - gtk_widget_get_allocated_width(widget);
    } else if (g_type_check_instance_is_a(widget, gtk_container_get_type())) {
        void *children = gtk_container_get_children(widget);
        struct list *child;

        for (child = children; child != (void *)0; child = child->next)
            short_of(child->data, most);
        g_list_free(children);
    }
}

/* The divider between a file dialog's places and its files: moved until
 * every place's name shows in full but the last one's (Other Locations),
 * at most 40% of the way across. It starts where GTK put it, where it was
 * last left, and is checked every 100 ms for TRIES times. GTK puts it back
 * there again as the dialog changes (as a folder's name is typed), so it is
 * then moved back. */
#define TRIES 30
#define MOVES "trixie-dialogs-moves"
#define NEED "trixie-dialogs-need"

/* GTK has moved the divider (as a folder's name is typed): back where the
 * places' names show, if it is short of there. */
static void moved(void *paned, void *property, void *data)
{
    int need = (int)(long)g_object_get_data(paned, NEED);

    (void)property; (void)data;
    if (need > 0 && gtk_paned_get_position(paned) < need)
        gtk_paned_set_position(paned, need);
}
static int divide(void *paned)
{
    void *places = gtk_paned_get_child1(paned);
    void *view = places != (void *)0 && g_type_check_instance_is_a(places, gtk_bin_get_type()) ?
                 gtk_bin_get_child(places) : (void *)0;
    void *list = view != (void *)0 && g_type_check_instance_is_a(view, gtk_bin_get_type()) ?
                 gtk_bin_get_child(view) : (void *)0;
    long moves = (long)g_object_get_data(paned, MOVES);
    int most = -100000, position, widest = gtk_widget_get_allocated_width(paned) * 4 / 10;

    if (list != (void *)0 && g_type_check_instance_is_a(list, gtk_container_get_type())) {
        void *rows = gtk_container_get_children(list);
        struct list *row;

        for (row = rows; row != (void *)0 && row->next != (void *)0; row = row->next)
            short_of(row->data, &most);
        g_list_free(rows);
    }
    position = gtk_paned_get_position(paned) + most;
    if (position > widest)
        position = widest;
    if (moves < TRIES) {
        /* Laid out, and not where it should be: moved. */
        if (most != -100000 && most != 0 && position != gtk_paned_get_position(paned)) {
            if (g_object_get_data(paned, NEED) == (void *)0)
                g_signal_connect_data(paned, "notify::position", (void *)moved, (void *)0,
                                      (void *)0, 0);
            g_object_set_data(paned, NEED, (void *)(long)position);
            gtk_paned_set_position(paned, position);
        }
        g_object_set_data(paned, MOVES, (void *)(moves + 1));
        return 1;
    }
    g_object_set_data(paned, MOVES, (void *)0);
    g_object_unref(paned);
    return 0;
}

/* The divider of Thunar's window where the side pane shows its widest row
 * in full (or as far left as the side pane goes): its places are icons
 * without names or headings, so it needs much less than Thunar's saved
 * position, only its widest icon and half an icon of room on each side of it
 * (the icons are centred), less WHISKER_SHORT: its right edge where the
 * Whisker menu's categories end, as the menu opens at the screen's left
 * edge, and in their colour (STYLE). Each row is
 * measured with its text not ellipsized, as ellipsized text asks for next to
 * nothing. Set once the window is laid out (every 100 ms, up to
 * TRIES times), as Thunar sets its saved position first; Thunar saves what
 * this sets, and the next window measures again, so it stays put. */
static int narrow(void *view)
{
    void *paned = gtk_widget_get_ancestor(view, gtk_paned_get_type());
    long tries = (long)g_object_get_data(view, MOVES);

    if (paned != (void *)0 && gtk_widget_get_allocated_width(view) > 1) {
        void *model = gtk_tree_view_get_model(view);
        void *columns = gtk_tree_view_get_columns(view);
        struct iter row;
        int widest = 0;

        if (model != (void *)0 && columns != (void *)0 &&
            gtk_tree_model_get_iter_first(model, &row)) {
            void *column = ((struct list *)columns)->data;
            void *cells = gtk_cell_layout_get_cells(column);
            struct list *cell;

            /* Measured in full: a cell that ellipsizes asks for little. */
            for (cell = cells; cell != (void *)0; cell = cell->next)
                if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                    g_object_set(cell->data, "ellipsize", 0, (void *)0);
            do {
                int x, y, width, height;

                gtk_tree_view_column_cell_set_cell_data(column, model, &row, 0, 0);
                gtk_tree_view_column_cell_get_size(column, (void *)0, &x, &y, &width, &height);
                if (width > widest)
                    widest = width;
            } while (gtk_tree_model_iter_next(model, &row));
            for (cell = cells; cell != (void *)0; cell = cell->next)
                if (g_type_check_instance_is_a(cell->data, gtk_cell_renderer_text_get_type()))
                    g_object_set(cell->data, "ellipsize", END, (void *)0);
            g_list_free(cells);
        }
        g_list_free(columns);
        if (widest > 0) {
            int least, natural, at = widest + gtk_paned_get_position(paned) -
                                     gtk_widget_get_allocated_width(view);

            /* The room is added to what the side pane gets, which is never
             * less than the least it takes. */
            gtk_widget_get_preferred_width(gtk_paned_get_child1(paned), &least, &natural);
            if (at < least)
                at = least;
            gtk_paned_set_position(paned, at + widest - WHISKER_SHORT);
        }
    } else if (tries < TRIES) {
        g_object_set_data(view, MOVES, (void *)(tries + 1));
        return 1;
    }
    g_object_unref(view);
    return 0;
}

/* A dialog's window has been made and is not shown yet: transparent. */
static int whisker_menu(void *widget);

/* The program in the Whisker menu at a point of its icon view's contents,
 * or with none there the one at most w to the side and h above or below: a
 * path, to be freed. */
static void *icon_near(void *view, int x, int y, int w, int h)
{
    static const signed char sides[9][2] = {{0, 0}, {-1, 0}, {1, 0}, {0, -1}, {0, 1},
                                            {-1, -1}, {1, -1}, {-1, 1}, {1, 1}};
    void *path = (void *)0;
    int i;

    for (i = 0; i < 9 && path == (void *)0; i++)
        path = gtk_icon_view_get_path_at_pos(view, x + sides[i][0] * w, y + sides[i][1] * h);
    return path;
}

/* The Whisker menu's programs meet for a finger: GTK takes a press for an
 * item's on its icon and its name only, not on the room between the two,
 * the padding around them nor the room between the rows and the columns, so
 * a tap there did nothing.
 * The pointer's events are the view's "event" first, before GTK's own and
 * Whisker's handlers: one between the items is moved to the nearest edge of
 * the nearest item's cell. Each item so has a tile that ends halfway to its
 * neighbours, and as near on a side without one: none has a part of
 * another's, the empty room of the view opens nothing, and nothing is drawn
 * elsewhere than before. While the button is
 * down, a motion is moved by as much as its press was, or the step from one
 * item's edge to the next would look like the start of a drag. */
static int icon_event(void *view, struct button_event *event, void *data)
{
    static double by_x, by_y;
    int padding = 0, columns = 0, rows = 0, step, w, h, x, y, left, top, right, bottom;
    struct rectangle area;
    void *path;

    (void)data;
    if (event->type < 3 /* GDK_MOTION_NOTIFY */ || event->type > 7 /* GDK_BUTTON_RELEASE */ ||
        event->window == gtk_widget_get_window(view)) /* not the contents' window */
        return 0;
    if (event->type == 3 && (event->state & 1 << 8 /* GDK_BUTTON1_MASK */) != 0) {
        event->x += by_x;
        event->y += by_y;
        return 0;
    }
    if (event->type == 4 /* GDK_BUTTON_PRESS */)
        by_x = by_y = 0;
    g_object_get(view, "item-padding", &padding, "column-spacing", &columns, "row-spacing", &rows,
                 (void *)0);
    w = padding + (columns + 1) / 2;
    h = padding + (rows + 1) / 2;
    x = (int)event->x;
    y = (int)event->y;
    path = icon_near(view, x, y, w, h);
    if (path == (void *)0)
        return 0;
    if (gtk_icon_view_get_cell_rect(view, path, (void *)0, &area)) {
        gtk_icon_view_convert_widget_to_bin_window_coords(view, area.x, area.y, &left, &top);
        right = left + area.width - padding - 1;
        bottom = top + area.height - padding - 1;
        left += padding;
        top += padding;
        w = x < left ? left - x : x > right ? right - x : 0;
        h = y < top ? top - y : y > bottom ? bottom - y : 0;
        /* between the icon and its name: up to the icon, or down to the name */
        for (step = 0; step <= MENU_NAME_GAP; step++) {
            void *on = gtk_icon_view_get_path_at_pos(view, x + w, y + h - step);

            if (on == (void *)0 && (on = gtk_icon_view_get_path_at_pos(view, x + w, y + h + step)) != (void *)0)
                h += step;
            else if (on != (void *)0)
                h -= step;
            if (on != (void *)0) {
                gtk_tree_path_free(on);
                break;
            }
        }
        event->x += w;
        event->y += h;
        if (event->type == 4) {
            by_x = w;
            by_y = h;
        }
    }
    gtk_tree_path_free(path);
    return 0;
}

/* In the Whisker menu a program's name is a little below its icon: the
 * icon view puts an item's cells, the icon and the name, one against the
 * other. The room between them is that of the view's cell area, which no
 * style sheet sets and Whisker leaves at GTK's 0 (the view's own "spacing"
 * is for the cells GTK makes itself, and Whisker brings its own). */
static void whisker_icons(void *widget)
{
    static unsigned long view;
    void *window, *area = (void *)0;

    if (view == 0)
        view = g_type_from_name("GtkIconView");
    if (view == 0 || !g_type_check_instance_is_a(widget, view))
        return;
    window = gtk_widget_get_toplevel(widget);
    if (window == (void *)0 || !whisker_menu(window))
        return;
    g_object_get(widget, "cell-area", &area, (void *)0);
    if (area == (void *)0)
        return;
    g_object_set(area, "spacing", MENU_NAME_GAP, (void *)0);
    g_object_unref(area);
    g_object_set(widget, "row-spacing", MENU_ROW_GAP, (void *)0);
    if (g_object_get_data(widget, MEETING) == (void *)0) {
        g_object_set_data(widget, MEETING, (void *)1L);
        g_signal_connect_data(widget, "event", (void *)icon_event, (void *)0, (void *)0, 0);
    }
}

static int realized(void *hint, unsigned int count, const void *values, void *data)
{
    void *widget = dialog(values);
    void *window = widget != (void *)0 ? gtk_widget_get_window(widget) : (void *)0;
    void *any = g_value_get_object(values);

    (void)hint; (void)count; (void)data;
    style();
    if (any != (void *)0) {
        shorten(any);
        whisker_icons(any);
    }
    if (volume_control(any) && gtk_widget_get_window(any) != (void *)0)
        gdk_window_set_opacity(gtk_widget_get_window(any), 0.0);
    if (widget != (void *)0) {
        unlabel(widget);
        touch(widget);
    }
    if (window != (void *)0) {
        gdk_window_set_opacity(window, 0.0);
        g_object_set_data(widget, HIDDEN, widget);
    }
    return 1;
}

#define UNDRAWN "trixie-dialogs-undrawn" /* 1: _TRIXIE_UNDRAWN is on; 2: and it has drawn */
#define SHOW_DRAWN "trixie-dialogs-show-drawn" /* shown (show) once it has drawn */

/* The dialog is drawn again, if no script has done so; not before it has
 * drawn (unmark). */
static int show(void *widget)
{
    void *window = gtk_widget_get_window(widget);

    if (g_object_get_data(widget, UNDRAWN) != (void *)0)
        g_object_set_data(widget, SHOW_DRAWN, widget);
    else if (window != (void *)0)
        gdk_window_set_opacity(window, 1.0);
    g_object_unref(widget);
    return 0;
}

/* A program's window has drawn: its first picture is with the X server
 * (this runs after the drawing that called drawn is done), so it goes. */
static int unmark(void *widget)
{
    void *own = gtk_widget_get_window(widget);

    if ((long)g_object_get_data(widget, UNDRAWN) == 2) {
        g_object_set_data(widget, UNDRAWN, (void *)0);
        if (own != (void *)0) {
            void *display = gdk_x11_get_default_xdisplay();

            gdk_x11_display_error_trap_push(gdk_display_get_default());
            XDeleteProperty(display, gdk_x11_window_get_xid(own),
                            XInternAtom(display, "_TRIXIE_UNDRAWN", 0));
            XFlush(display);
            gdk_x11_display_error_trap_pop(gdk_display_get_default());
            if (g_object_get_data(widget, SHOW_DRAWN) != (void *)0)
                gdk_window_set_opacity(own, 1.0);
        }
        g_object_set_data(widget, SHOW_DRAWN, (void *)0);
    }
    g_object_unref(widget);
    return 0;
}

static int drawn(void *widget, void *cairo, void *data)
{
    (void)cairo; (void)data;
    if ((long)g_object_get_data(widget, UNDRAWN) == 1) {
        g_object_set_data(widget, UNDRAWN, (void *)2L);
        g_timeout_add(0, unmark, g_object_ref(widget));
    }
    return 0;
}

/* A program's window, or its dialog, says it has drawn nothing yet
 * (_TRIXIE_UNDRAWN) from before it is shown until its first drawing: the
 * panel keeps it transparent until then, and the menu held open over it,
 * so neither an empty frame nor the bare desktop is seen as it opens. Not
 * the menu itself, nor a window that is not the X server's (offscreen). */
static void mark(void *widget)
{
    static unsigned long offscreen, plug;
    void *own;

    if (offscreen == 0) {
        offscreen = g_type_from_name("GtkOffscreenWindow");
        plug = g_type_from_name("GtkPlug");
    }
    if (widget == (void *)0 || !g_type_check_instance_is_a(widget, gtk_window_get_type()) ||
        gtk_window_get_window_type(widget) != TOPLEVEL ||
        (gtk_window_get_type_hint(widget) != 0 /* NORMAL */ &&
         gtk_window_get_type_hint(widget) != DIALOG) ||
        (offscreen != 0 && g_type_check_instance_is_a(widget, offscreen)) ||
        (plug != 0 && g_type_check_instance_is_a(widget, plug)) ||
        whisker_menu(widget) || (own = gtk_widget_get_window(widget)) == (void *)0)
        return;
    if (g_object_get_data(widget, UNDRAWN) == (void *)0) {
        void *display = gdk_x11_get_default_xdisplay();
        unsigned long one = 1;

        gdk_x11_display_error_trap_push(gdk_display_get_default());
        XChangeProperty(display, gdk_x11_window_get_xid(own),
                        XInternAtom(display, "_TRIXIE_UNDRAWN", 0), 6 /* XA_CARDINAL */, 32,
                        0 /* PropModeReplace */, (const unsigned char *)&one, 1);
        gdk_x11_display_error_trap_pop(gdk_display_get_default());
        g_object_set_data(widget, UNDRAWN, (void *)1L);
    }
    if (g_object_get_data(widget, MARKED) == (void *)0) {
        g_object_set_data(widget, MARKED, widget);
        g_signal_connect_data(widget, "draw", (void *)drawn, (void *)0, (void *)0,
                              1 /* G_CONNECT_AFTER */);
    }
}

/* A transparent dialog is shown: drawn again in LATEST milliseconds. */
/* A menu taller than the screen scrolls by its arrows, which GTK draws in
 * the menu's own window, around its items' window. That window takes no
 * clicks, so a click on an arrow went to the window around the menu, as if
 * outside it, and closed the menu: a mouse scrolls by resting on an arrow,
 * but a finger taps it. With the menu's window taking them, a tap on an
 * arrow leaves the pointer there, and the menu scrolls to its end. */
static void tappable(void *menu)
{
    void *window = gtk_widget_get_window(menu);

    if (window != (void *)0)
        gdk_window_set_events(window, gdk_window_get_events(window) | BUTTON_MASKS);
}

/* Whether NAME, which can be missing, is WANTED. */
static int named(const char *name, const char *wanted)
{
    if (name == (void *)0)
        return 0;
    while (*name != '\0' && *name == *wanted) {
        name++;
        wanted++;
    }
    return *name == *wanted;
}

/* GdkGeometry */
struct geometry {
    int min_width, min_height, max_width, max_height;
    int base_width, base_height, width_inc, height_inc;
    double min_aspect, max_aspect;
    int win_gravity;
};

/* Every scrolled pane in WIDGET asks for as much height as what it holds. */
static void unscrolled(void *widget)
{
    if (g_type_check_instance_is_a(widget, gtk_scrolled_window_get_type()))
        gtk_scrolled_window_set_propagate_natural_height(widget, 1);
    if (g_type_check_instance_is_a(widget, gtk_container_get_type())) {
        void *children = gtk_container_get_children(widget);
        struct list *child;

        for (child = children; child != (void *)0; child = child->next)
            unscrolled(child->data);
        g_list_free(children);
    }
}

/* Whether WIDGET is Volume Control's window (pavucontrol). */
static int volume_control(void *widget)
{
    return widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_window_get_type()) &&
           gtk_window_get_window_type(widget) == TOPLEVEL &&
           gtk_window_get_type_hint(widget) == 0 /* GDK_WINDOW_TYPE_HINT_NORMAL */ &&
           named(g_get_prgname(), "pavucontrol");
}

/* GdkRectangle */

/* The desktop (the screen less the panels) Volume Control is on. */
static void desktop(void *window, struct rectangle *area)
{
    void *own = gtk_widget_get_window(window), *screen = gdk_screen_get_default();

    if (own == (void *)0) {
        area->x = area->y = 0;
        area->width = gdk_screen_get_width(screen);
        area->height = gdk_screen_get_height(screen);
        return;
    }
    gdk_screen_get_monitor_workarea(screen, gdk_screen_get_monitor_at_window(screen, own), area);
}

/* The most Volume Control's content can have of the desktop's height: all
 * of it less the title bar, in landscape as in portrait. */
static int room_high(void *window, int height)
{
    void *own = gtk_widget_get_window(window);
    struct rectangle area, frame;

    desktop(window, &area);
    if (own == (void *)0)
        return area.height;
    gdk_window_get_frame_extents(own, &frame);
    return area.height - (frame.height - height);
}

/* Volume Control's window is as high as its content needs, its streams and
 * devices all in sight, at most the desktop's height, and no higher however it
 * is sized: its panes, scrolled, asked for little; they ask for all they
 * hold. The window manager maximizes no window that has a largest size, so
 * it does not fill the screen first; dragged to the top of the screen, it
 * goes back across the top (still). Its width and place as it opens, across
 * the top of the screen, are the window rule's (maximize_all.lua). Measured
 * as it opens, not drawn until it has that height (keep_fitted), and again
 * while it is shown, as streams come and go. */
static void fit_content(void *window)
{
    struct geometry hints;
    int least, natural, width, height, most;

    unscrolled(window);
    gtk_widget_get_preferred_width(window, &least, &natural);
    gtk_window_get_size(window, &width, &height);
    if (width < least)
        width = least;
    gtk_widget_get_preferred_height_for_width(window, width, &hints.min_height, &natural);
    most = room_high(window, height);
    if (natural > most)
        natural = most;
    if (natural < hints.min_height)
        natural = hints.min_height;
    if ((long)g_object_get_data(window, CONTENT) != natural) {
        g_object_set_data(window, CONTENT, (void *)(long)natural);
        hints.min_width = least;
        hints.min_height = natural;
        hints.max_width = 32767;
        hints.max_height = natural;
        gtk_window_set_geometry_hints(window, (void *)0, &hints, HINT_MIN_SIZE | HINT_MAX_SIZE);
        gtk_window_resize(window, width, natural);
    }
}

/* Volume Control across the desktop at its top, at the height it has. */
static void to_top(void *window)
{
    void *own = gtk_widget_get_window(window), *screen = gdk_screen_get_default();
    struct rectangle area, frame;
    int width, height, narrow_side;

    if (own == (void *)0)
        return;
    desktop(window, &area);
    gdk_window_get_frame_extents(own, &frame);
    gtk_window_get_size(window, &width, &height);
    /* as wide as the desktop in portrait; turned to landscape, as wide as
     * it was: the screen's shorter side */
    narrow_side = gdk_screen_get_width(screen) < gdk_screen_get_height(screen) ?
                  gdk_screen_get_width(screen) : gdk_screen_get_height(screen);
    if (area.width > narrow_side)
        area.width = narrow_side;
    /* the frame's own width: the window less what is around it */
    width = area.width - (frame.width - width);
    /* moved by GDK, not GTK: GTK keeps a place it was asked for, and puts
     * the window back there each time it asks for a new size */
    if (frame.x != area.x || frame.y != area.y || gtk_widget_get_allocated_width(window) != width)
        gdk_window_move_resize(own, area.x, area.y, width, height);
}

/* A move of Volume Control has ended (it has not moved for STILL_MS): one
 * that left it touching the top of the desktop, as dragging it to the top
 * of the screen does (where the window manager would maximize another
 * window), puts it back across the top. */
static int still(void *window)
{
    long seen = (long)g_object_get_data(window, MOVES_SEEN);
    void *own = gtk_widget_get_window(window), *screen = gdk_screen_get_default();
    struct rectangle area, frame;

    if (seen + 1 != (long)g_object_get_data(window, MOVES_WAITED)) {
        g_object_set_data(window, MOVES_WAITED, (void *)(seen + 1));
        return 1;
    }
    g_object_set_data(window, MOVES_WAITED, (void *)0);
    if (own != (void *)0 && gtk_widget_get_mapped(window)) {
        gdk_screen_get_monitor_workarea(screen,
                                        gdk_screen_get_monitor_at_window(screen, own), &area);
        gdk_window_get_frame_extents(own, &frame);
        if (frame.y <= area.y)
            to_top(window);
    }
    g_object_unref(window);
    return 0;
}

/* Volume Control has been moved or sized: looked at once it is still. */
static int configured(void *window, void *event, void *data)
{
    (void)event; (void)data;
    g_object_set_data(window, MOVES_SEEN,
                      (void *)((long)g_object_get_data(window, MOVES_SEEN) + 1));
    if (g_object_get_data(window, MOVES_WAITED) == (void *)0) {
        g_object_set_data(window, MOVES_WAITED,
                          (void *)((long)g_object_get_data(window, MOVES_SEEN) + 1));
        g_timeout_add(STILL_MS, still, g_object_ref(window));
    }
    return 0;
}

/* Measured every SETTLE_MS milliseconds while Volume Control connects to
 * the sound server, fills itself in and sets the size it had last, hidden
 * (as it was made, in realized) until its height has held for STEADY_TICKS
 * measures, or SETTLE_TICKS of them have passed; then every CONTENT_MS
 * milliseconds. */
static int keep_fitted(void *window)
{
    long ticks = (long)g_object_get_data(window, FITTING);
    long before = (long)g_object_get_data(window, CONTENT);
    long steady = (long)g_object_get_data(window, STEADY);
    void *own = gtk_widget_get_window(window);

    if (!gtk_widget_get_mapped(window)) {
        g_object_set_data(window, FITTING, (void *)0);
        g_object_set_data(window, STEADY, (void *)0);
        g_object_unref(window);
        return 0;
    }
    if (ticks < SETTLE_TICKS) {
        fit_content(window);
        steady = (long)g_object_get_data(window, CONTENT) == before ? steady + 1 : 0;
        g_object_set_data(window, STEADY, (void *)steady);
        if (steady >= STEADY_TICKS || ticks == SETTLE_TICKS - 1) {
            if (own != (void *)0)
                gdk_window_set_opacity(own, 1.0);
            ticks = SETTLE_TICKS - 1;
        }
    } else if (ticks % (CONTENT_MS / SETTLE_MS) == 0) {
        fit_content(window);
    }
    g_object_set_data(window, FITTING, (void *)(ticks + 1));
    return 1;
}

/* Thunar's toolbar (back, forward, up, the location and search) above its
 * files, beside the side pane, not across the window: the side pane goes up
 * to the menu bar, as the Whisker menu's categories go to its top. Thunar
 * puts the toolbar in its window's grid, at row 1 above the panes at row 4
 * (and again when it makes a new one, as a custom action changes); here it
 * goes to the top of the grid that holds the files and the status bar, the
 * first of the panes beside the side pane. The status bar (in an event box,
 * at row 3 of that grid) goes the other way, below the panes, across the
 * window under the side pane too. Not with a header bar, where Thunar puts
 * the toolbar itself. Later, not while the toolbar is mapped. */
static int toolbar_in(void *toolbar)
{
    void *grid = gtk_widget_get_parent(toolbar);
    void *paned = grid != (void *)0 && g_type_check_instance_is_a(grid, gtk_grid_get_type()) ?
                  gtk_grid_get_child_at(grid, 0, 4) : (void *)0;
    void *right = paned != (void *)0 && g_type_check_instance_is_a(paned, gtk_paned_get_type()) ?
                  gtk_paned_get_child2(paned) : (void *)0;
    void *files = right != (void *)0 && g_type_check_instance_is_a(right, gtk_paned_get_type()) ?
                  gtk_paned_get_child1(right) : (void *)0;

    if (files != (void *)0 && g_type_check_instance_is_a(files, gtk_grid_get_type()) &&
        gtk_grid_get_child_at(grid, 0, 1) == toolbar) {
        void *status = gtk_grid_get_child_at(files, 0, 3);
        void *bar = status != (void *)0 && g_type_check_instance_is_a(status, gtk_bin_get_type()) ?
                    gtk_bin_get_child(status) : (void *)0;
        unsigned long statusbar = g_type_from_name("ThunarStatusbar");

        if (bar != (void *)0 && statusbar != 0 && g_type_check_instance_is_a(bar, statusbar) &&
            gtk_grid_get_child_at(grid, 0, 5) == (void *)0) {
            g_object_ref(status);
            gtk_container_remove(files, status);
            gtk_grid_attach(grid, status, 0, 5, 1, 1);
            g_object_unref(status);
        }
        g_object_ref(toolbar);
        gtk_container_remove(grid, toolbar);
        gtk_grid_insert_row(files, 0);
        gtk_grid_attach(files, toolbar, 0, 0, 1, 1);
    }
    g_object_unref(toolbar);
    return 0;
}

/* The Whisker menu, its window. */
static int whisker_menu(void *widget)
{
    return widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_window_get_type()) &&
           gtk_style_context_has_class(gtk_widget_get_style_context(widget), "whiskermenu");
}

/* The three buttons at the Whisker menu's foot (Xfce's settings, restart,
 * power off) take the mouse's right button, which is a finger held still in
 * Trixie.apk's client, or its left button held on them for half a second
 * (right_event), and nothing else: a tap beside the search field, or one
 * that missed the list's last row, lands on them. They act while the finger
 * or the button is still down. What the menu does on a button's "clicked" is
 * blocked; a press of the right button unblocks it for one "clicked" of its
 * own.
 *
 * The menu stays on the screen until what its button starts is there
 * (foot_wait): the settings' window drawn, or trixie-power-ask's question.
 * Whisker hides these buttons before it hides its window, so the ones it
 * hid meanwhile, or while the menu is held open (hide_slowly), are shown
 * again (shown_again). */
#define FOOT_MS 100     /* how often the menu looks for what its button started */
#define FOOT_MOST_MS 10000 /* and for how long at most */

static int foot_going;      /* in the button's "clicked": the menu's hide waits */
static void *foot_waiting;  /* the menu, while it waits */
static int menu_held(void);
static unsigned long root_property(const char *property, int format, unsigned char **data);

static int shown_again(void *button)
{
    void *top = gtk_widget_get_toplevel(button);

    if ((foot_waiting != (void *)0 || menu_held()) && whisker_menu(top) &&
        gtk_widget_get_visible(top))
        gtk_widget_show(button);
    g_object_unref(button);
    return 0;
}

static void foot_hidden(void *button, void *data)
{
    (void)data;
    if (foot_going || foot_waiting != (void *)0 || menu_held())
        g_timeout_add(0, shown_again, g_object_ref(button));
}

/* The windows the window manager lists, and the one with the focus, as the
 * button was pressed. */
static unsigned long foot_windows[64], foot_active;
static int foot_count;
static long long foot_at;

static unsigned long active_window(void)
{
    unsigned char *data;
    unsigned long active =
        root_property("_NET_ACTIVE_WINDOW", 32, &data) > 0 ? *(unsigned long *)(void *)data : 0;

    if (data != (void *)0)
        XFree(data);
    return active;
}

/* Whether WINDOW has PROPERTY; not when the window has gone. */
static int has_property(void *display, unsigned long window, const char *property)
{
    unsigned long type = 0, items = 0, left;
    unsigned char *data = (void *)0;
    int format, failed;

    gdk_x11_display_error_trap_push(gdk_display_get_default());
    failed = XGetWindowProperty(display, window, XInternAtom(display, property, 0), 0, 1, 0, 0,
                                &type, &format, &items, &left, &data) != 0;
    if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0 || failed)
        type = 0;
    if (data != (void *)0)
        XFree(data);
    return type != 0;
}

/* Whether what the button started is on the screen: trixie-power-ask's
 * question, a window that was not there and has drawn itself, or another
 * window with the focus (the settings' window that was open already). */
static int foot_started(void)
{
    void *display = gdk_x11_get_default_xdisplay(), *own;
    unsigned char *data;
    unsigned long items, at, *windows, active = active_window();
    int i, found = 0;

    items = root_property("_TRIXIE_POWER_ASK", 32, &data);
    windows = (void *)data;
    for (at = 0; at < items && !found; at++)
        found = windows[at] != 0 && has_property(display, windows[at], "_TRIXIE_POWER_ASK");
    if (data != (void *)0)
        XFree(data);
    items = root_property("_NET_CLIENT_LIST", 32, &data);
    windows = (void *)data;
    for (at = 0; at < items && !found; at++) {
        for (i = 0; i < foot_count && foot_windows[i] != windows[at]; i++)
            ;
        found = i == foot_count && !has_property(display, windows[at], "_TRIXIE_UNDRAWN");
    }
    if (data != (void *)0)
        XFree(data);
    own = gtk_widget_get_window(foot_waiting);
    return found || (active != 0 && active != foot_active &&
                     (own == (void *)0 || active != gdk_x11_window_get_xid(own)));
}

/* The menu goes once what its button started is there, or after FOOT_MOST_MS. */
static int foot_look(void *data)
{
    void *menu = foot_waiting;

    (void)data;
    if (menu == (void *)0)
        return 0;
    if (gtk_widget_get_visible(menu) && !foot_started() &&
        g_get_monotonic_time() - foot_at < FOOT_MOST_MS * 1000LL)
        return 1;
    foot_waiting = (void *)0;
    /* not when it went meanwhile, as when another window took its focus */
    if (gtk_widget_get_visible(menu)) {
        foot_going = 2;
        gtk_widget_hide(menu);
        foot_going = 0;
    }
    g_object_unref(menu);
    return 0;
}

/* Whisker hides the menu as its button is clicked: the hide waits. */
static void foot_wait(void *menu)
{
    unsigned char *data;
    unsigned long items, at;

    if (foot_waiting != (void *)0)
        return;
    foot_waiting = g_object_ref(menu);
    foot_at = g_get_monotonic_time();
    foot_active = active_window();
    items = root_property("_NET_CLIENT_LIST", 32, &data);
    for (foot_count = 0, at = 0; at < items && foot_count < 64; at++)
        foot_windows[foot_count++] = ((unsigned long *)(void *)data)[at];
    if (data != (void *)0)
        XFree(data);
    g_timeout_add(FOOT_MS, foot_look, (void *)0);
}

static void right_clicked(void *button)
{
    unsigned int clicked = g_signal_lookup("clicked", gtk_button_get_type());

    /* the button may go with the menu's window: kept until this is through */
    g_object_ref(button);
    g_signal_handlers_unblock_matched(button, 1 /* by signal */, clicked, 0, (void *)0, (void *)0,
                                      (void *)0);
    foot_going = 1;
    g_signal_emit_by_name(button, "clicked");
    foot_going = 0;
    g_signal_handlers_block_matched(button, 1, clicked, 0, (void *)0, (void *)0, (void *)0);
    g_object_unref(button);
}

#define HOLD_MS 500u /* a left button held this long on a button at the menu's foot is a right click */

/* The wait for the hold, from the mouse's left button going down on one of
 * the buttons until it is let go or the pointer leaves the button. */
static unsigned int foot_hold;
static void *foot_held;

/* HOLD_MS after the press, still held on the button. */
static int held_long(void *button)
{
    foot_hold = 0;
    right_clicked(button);
    g_object_unref(button);
    return 0;
}

/* No hold. */
static void foot_let_go(void)
{
    if (foot_hold == 0)
        return;
    g_source_remove(foot_hold);
    foot_hold = 0;
    g_object_unref(foot_held);
}

static int right_event(void *button, const int *event, void *data)
{
    (void)data;
    const struct button_event *e = (const struct button_event *)event;

    if (*event == 4 /* GDK_BUTTON_PRESS */ && e->button == 3) {
        right_clicked(button);
        return 1;
    }
    /* a mouse has no finger to hold still: its left button held on the
     * button for HOLD_MS does the same, before it is let go */
    if (*event == 4 && e->button == 1) {
        foot_let_go();
        foot_held = g_object_ref(button);
        foot_hold = g_timeout_add(HOLD_MS, held_long, button);
    } else if ((*event == 7 /* GDK_BUTTON_RELEASE */ && e->button == 1) ||
               *event == 11 /* GDK_LEAVE_NOTIFY */) {
        foot_let_go();
    }
    return 0;
}

/* Where the three buttons are, from the left, the top, their width and
 * height for each, in the menu's window and the screen's pixels: named in
 * the window's _TRIXIE_HOLDS. trixie-text-focus tells the client that a
 * finger held there is to right-click at once, where it otherwise waits to
 * see whether the finger drags. */
static void foot_placed(void *button, void *allocation, void *data)
{
    void *top = gtk_widget_get_toplevel(button), *window;
    struct list *all, *child;
    unsigned long places[16];
    int n = 0, scale, x, y;

    (void)allocation;
    (void)data;
    if (!whisker_menu(top) || (window = gtk_widget_get_window(top)) == (void *)0)
        return;
    scale = gtk_widget_get_scale_factor(top);
    all = gtk_container_get_children(gtk_widget_get_parent(button));
    for (child = all; child != (void *)0 && n < 16; child = child->next) {
        if (g_object_get_data(child->data, HELD) == (void *)0 ||
            !gtk_widget_get_visible(child->data) ||
            !gtk_widget_translate_coordinates(child->data, top, 0, 0, &x, &y) || x < 0 || y < 0)
            continue;
        places[n++] = (unsigned long)(x * scale);
        places[n++] = (unsigned long)(y * scale);
        places[n++] = (unsigned long)(gtk_widget_get_allocated_width(child->data) * scale);
        places[n++] = (unsigned long)(gtk_widget_get_allocated_height(child->data) * scale);
    }
    g_list_free(all);
    if (n > 0) {
        void *display = gdk_x11_get_default_xdisplay();

        XChangeProperty(display, gdk_x11_window_get_xid(window),
                        XInternAtom(display, "_TRIXIE_HOLDS", 0), 6 /* XA_CARDINAL */, 32,
                        0 /* PropModeReplace */, (const unsigned char *)places, n);
    }
}

/* The menu's first layout can be before its window exists or before the
 * buttons are known here: said again as they show. */
static void foot_mapped(void *button, void *data)
{
    foot_placed(button, (void *)0, data);
}

static void whisker_hold(void *widget)
{
    if (widget == (void *)0 || !g_type_check_instance_is_a(widget, gtk_button_get_type()) ||
        !gtk_style_context_has_class(gtk_widget_get_style_context(widget), "command-button") ||
        !whisker_menu(gtk_widget_get_toplevel(widget)) ||
        g_object_get_data(widget, HELD) != (void *)0)
        return;
    g_object_set_data(widget, HELD, (void *)1L);
    g_signal_handlers_block_matched(widget, 1, g_signal_lookup("clicked", gtk_button_get_type()), 0,
                                    (void *)0, (void *)0, (void *)0);
    g_signal_connect_data(widget, "event", (void *)right_event, (void *)0, (void *)0, 0);
    g_signal_connect_data(widget, "hide", (void *)foot_hidden, (void *)0, (void *)0, 0);
    g_signal_connect_data(widget, "size-allocate", (void *)foot_placed, (void *)0, (void *)0,
                          1 /* G_CONNECT_AFTER */);
    g_signal_connect_data(widget, "map", (void *)foot_mapped, (void *)0, (void *)0,
                          1 /* G_CONNECT_AFTER */);
    if (gtk_widget_get_mapped(widget))
        foot_mapped(widget, (void *)0);
}

/* Android's Home, with Trixie.apk Launcher, is Super+Shift+Space: the
 * Whisker menu on the category last chosen, with nothing in its search field, whether
 * it was open or not, and at once.
 *
 * A shortcut of the desktop's would not do. With the menu open, a shortcut's
 * grab takes the keyboard from it for a moment, and Whisker closes when it
 * loses the focus; and "xfce4-popup-whiskermenu" closes an open menu, after
 * a program started for it.
 *
 * So the key is the panel's own, in the process the menu is in:
 *   - With the menu closed, the key is grabbed here, and opens the menu as
 *     the panel's "popup" does (the plugin's "remote-event"), but only then.
 *     Whisker does not take a "popup" in the quarter second after it closed
 *     for lost focus: it is told once more then.
 *   - With the menu open, the key is not grabbed, so nothing takes the
 *     menu's focus: the key comes to the menu, which has the keyboard, and
 *     is taken here before the menu sees a space typed into its search.
 * Either way the search field is emptied.
 *
 * Another program's open menu (a window's menu, a program's own) has the
 * keyboard to itself, and neither of the two ways gets the key then. So the
 * key is also read as the X server's raw key events (XInput 2), which come
 * whoever has the keyboard, and those are what Home acts on; the grab and
 * the open menu then only keep the key from going anywhere else. A menu
 * that has the keyboard is sent Escape first (XTest), and closes.
 *
 * Super+Space, which the client's toolbar button sends, is taken the same
 * way: it opens the menu as Home does, and closes an open one, as the
 * panel's "popup" does. It was a shortcut of the desktop's, which started
 * xfce4-popup-whiskermenu, which asked the panel over D-Bus, which asked
 * this process: a twentieth of a second more on a Fire 7, and a tenth of
 * a second more to close the menu. */
static void whisker_find(void *container, void **entry, void **category, int depth)
{
    void *children = gtk_container_get_children(container);
    struct list *child;

    for (child = children; child != (void *)0; child = child->next) {
        if (*entry == (void *)0 && g_type_check_instance_is_a(child->data, gtk_entry_get_type()))
            *entry = child->data;
        else if (*category == (void *)0 &&
                 g_type_check_instance_is_a(child->data, gtk_radio_button_get_type()))
            *category = child->data;
        else if (depth > 0 && g_type_check_instance_is_a(child->data, gtk_container_get_type()))
            whisker_find(child->data, entry, category, depth - 1);
    }
    g_list_free(children);
}

/* The search field emptied, and FAVORITES: the first category chosen. */
static void whisker_reset(void *window, int favorites)
{
    void *entry = (void *)0, *category = (void *)0;
    const char *text;

    whisker_find(window, &entry, &category, 16);
    if (entry != (void *)0) {
        text = gtk_entry_get_text(entry);
        if (text != (void *)0 && *text != 0)
            gtk_entry_set_text(entry, "");
    }
    if (favorites && category != (void *)0 && !gtk_toggle_button_get_active(category))
        gtk_toggle_button_set_active(category, 1);
}

static void whisker_favorites(void *window)
{
    whisker_reset(window, 1);
}

/* The Whisker menu's window in this process, shown or not, or none. Whisker
 * makes a new one when its opacity setting changes, so it is looked for. */
static void *whisker_window(void)
{
    void *windows = gtk_window_list_toplevels(), *found = (void *)0;
    struct list *window;

    for (window = windows; window != (void *)0 && found == (void *)0; window = window->next)
        if (whisker_menu(window->data))
            found = window->data;
    g_list_free(windows);
    return found;
}

#define SHIFT_MASK (1u << 0)
#define LOCK_MASK (1u << 1)
#define MOD2_MASK (1u << 4) /* Num Lock */
#define MOD4_MASK (1u << 6) /* Super */
#define SUPER_MASK (1u << 26)
#define SPACE 0x20

struct x_key_event {      /* XKeyEvent */
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window, root, subwindow, time;
    int x, y, x_root, y_root;
    unsigned int state, keycode;
    int same_screen;
};

#define SUPER_L 0xffeb
#define SUPER_R 0xffec
#define SHIFT_L 0xffe1
#define SHIFT_R 0xffe2
#define ESCAPE 0xff1b
#define X_GENERIC_EVENT 35
#define RAW_KEY_PRESS 13   /* XI_RawKeyPress */
#define RAW_KEY_RELEASE 14 /* XI_RawKeyRelease */
#define KEY_REPEAT (1 << 16) /* XIKeyRepeat */
#define HELD_MS 3000       /* Super pressed longer ago than this is not Home's */

struct x_cookie {       /* XGenericEventCookie */
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    int extension, evtype;
    unsigned int cookie;
    void *data;
};

struct x_raw_event {    /* XIRawEvent, its start */
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    int extension, evtype;
    unsigned long time;
    int deviceid, sourceid, detail, flags;
};

struct x_input_mask {   /* XIEventMask */
    int device, length;
    unsigned char *mask;
};

struct x_property_event {   /* XPropertyEvent */
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window, atom, time;
    int state;
};

struct x_window_attributes { /* XWindowAttributes */
    int x, y, width, height, border_width, depth;
    void *visual;
    unsigned long root;
    int class, bit_gravity, win_gravity, backing_store;
    unsigned long backing_planes, backing_pixel;
    int save_under;
    unsigned long colormap;
    int map_installed, map_state;
    long all_event_masks, your_event_mask, do_not_propagate_mask;
    int override_redirect;
    void *screen;
};

static struct {
    void *plugin;        /* Whisker's, in this process */
    unsigned long size_atom; /* _TRIXIE_MENU_SIZE, on the root window */
    unsigned int keycode;
    int grabbed, retrying, ensuring, tries;
    int toggles;         /* Super+Space has been grabbed here: no one else takes it */
    int input;           /* XInput's number when raw keys are read, or 0 */
    unsigned int super[2], shift[2], escape;
    int super_down, shift_down;
    unsigned long super_at;
    int (*fake_key)(void *display, unsigned int keycode, int press, unsigned long delay);
} home;

static const unsigned int home_locks[4] = { 0, LOCK_MASK, MOD2_MASK, LOCK_MASK | MOD2_MASK };
/* Home's keys, then the toolbar button's: home.grabbed has bit 1 << each */
static const unsigned int home_mods[2] = { SHIFT_MASK | MOD4_MASK, MOD4_MASK };

static void home_ungrab_mods(void *display, int which)
{
    int i;

    for (i = 0; i < 4; i++)
        XUngrabKey(display, (int)home.keycode, home_mods[which] | home_locks[i],
                   XDefaultRootWindow(display));
}

static void home_ungrab(void)
{
    void *display = gdk_x11_get_default_xdisplay();
    int which;

    if (!home.grabbed || display == (void *)0)
        return;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    for (which = 0; which < 2; which++)
        if (home.grabbed & (1 << which))
            home_ungrab_mods(display, which);
    home.grabbed = 0;
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
}

static int home_grab_again(void *data);

/* The keys grabbed while the menu is closed. Another program that has one
 * (a shortcut of the desktop's for it, until trixie-screen-fit has taken
 * that away) is waited for. */
static void home_grab(void)
{
    void *display = gdk_x11_get_default_xdisplay(), *window;
    int i, which, failed = 0;

    if (home.plugin == (void *)0 || home.grabbed == 3 || display == (void *)0)
        return;
    window = whisker_window();
    if (window != (void *)0 && gtk_widget_get_mapped(window))
        return;
    if (home.keycode == 0)
        home.keycode = XKeysymToKeycode(display, SPACE);
    if (home.keycode == 0)
        return;
    for (which = 0; which < 2; which++) {
        if (home.grabbed & (1 << which))
            continue;
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        for (i = 0; i < 4; i++)
            XGrabKey(display, (int)home.keycode, home_mods[which] | home_locks[i],
                     XDefaultRootWindow(display), 1, 1 /* GrabModeAsync */, 1);
        if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) == 0) {
            home.grabbed |= 1 << which;
            if (which == 1)
                home.toggles = 1;
        } else {
            failed = 1;
            gdk_x11_display_error_trap_push(gdk_display_get_default());
            home_ungrab_mods(display, which);
            gdk_x11_display_error_trap_pop(gdk_display_get_default());
        }
    }
    if (failed) {
        if (!home.retrying) {
            home.retrying = 1;
            g_timeout_add(1000, home_grab_again, (void *)0);
        }
    }
}

static int home_grab_again(void *data)
{
    (void)data;
    home.retrying = 0;
    home_grab();
    return 0;
}

static void home_popup(void)
{
    int handled = 0;

    g_signal_emit_by_name(home.plugin, "remote-event", "popup", (void *)0, &handled);
}

/* Another program has the keyboard to itself (its menu is open). */
static int keyboard_taken(void *display)
{
    int taken;

    gdk_x11_display_error_trap_push(gdk_display_get_default());
    taken = XGrabKeyboard(display, XDefaultRootWindow(display), 0, 1 /* GrabModeAsync */, 1, 0);
    if (taken == 0)
        XUngrabKeyboard(display, 0);
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
    return taken == 1; /* AlreadyGrabbed */
}

/* Home: the menu shown, on the category last chosen. 1 when another
 * program's menu had the keyboard and was sent Escape: the menu is shown a
 * moment later. */
static int home_show(void)
{
    void *window = whisker_window();
    void *display = gdk_x11_get_default_xdisplay();

    if (window != (void *)0 && gtk_widget_get_visible(window)) {
        whisker_reset(window, 0);
        return 0;
    }
    if (home.fake_key != (void *)0 && home.escape != 0 && display != (void *)0 &&
        keyboard_taken(display)) {
        home.fake_key(display, home.escape, 1, 0);
        home.fake_key(display, home.escape, 0, 0);
        XFlush(display);
        return 1;
    }
    home_popup();
    window = whisker_window();
    if (window != (void *)0 && !gtk_widget_get_visible(window))
        home_popup();
    return 0;
}

/* A moment after Home: a second press that reached the X server before the
 * grab was let go took the open menu's focus, and Whisker closed on that;
 * or another program's menu was closed first, one for each Escape. */
static int home_ensure(void *data)
{
    (void)data;
    if (home_show() && ++home.tries < 5)
        return 1;
    home.ensuring = 0;
    return 0;
}

static void home_pressed(void)
{
    home.tries = 0;
    home_show();
    if (!home.ensuring) {
        home.ensuring = 1;
        g_timeout_add(150, home_ensure, (void *)0);
    }
}

/* Super+Space, the toolbar button: an open menu closes, as the panel's
 * "popup" has it (and stays, held open); a closed one opens as for Home,
 * but is not opened again a moment later, which a second tap that closed
 * it would undo. Only for another program's menu closed first. */
static void toggle_pressed(void)
{
    void *window = whisker_window();

    if (window != (void *)0 && gtk_widget_get_visible(window)) {
        home_popup();
        return;
    }
    home.tries = 0;
    if (home_show() && !home.ensuring) {
        home.ensuring = 1;
        g_timeout_add(150, home_ensure, (void *)0);
    }
}

/* The open menu takes the size trixie-text-focus writes on the root window
 * (_TRIXIE_MENU_SIZE: its width and height in the screen's pixels), as it
 * is: the room above Android's keyboard as the keyboard opens for the
 * search field, the whole desktop again as it closes. Whisker takes the size
 * it is set to only as its menu opens, so the menu had to be closed and
 * opened again for another height, and a menu opened again could be lost. */
/* VALUE screen pixels in GTK's, of which each is SCALE of them, rounded up.
 * Without a division: on 32-bit ARM gcc calls libgcc for one, which a
 * library linked with nothing does not have. */
static int scaled_down(unsigned long value, int scale)
{
    unsigned long step = (unsigned long)(scale < 1 ? 1 : scale);
    int count = 0;

    if (step == 1)
        return (int)value;
    while (value > 0 && count < 32768) {
        value = value > step ? value - step : 0;
        count++;
    }
    return count;
}

static void menu_resize(void *display)
{
    void *window = whisker_window();
    unsigned long type = 0, items = 0, left = 0;
    unsigned char *data = (void *)0;
    int format = 0, scale, width, height;

    if (window == (void *)0 || !gtk_widget_get_visible(window) || home.size_atom == 0)
        return;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    if (XGetWindowProperty(display, XDefaultRootWindow(display), home.size_atom, 0, 2, 0,
                           6 /* XA_CARDINAL */, &type, &format, &items, &left, &data) != 0)
        data = (void *)0;
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
    if (data != (void *)0 && format == 32 && items == 2) {
        scale = gtk_widget_get_scale_factor(window);
        if (scale < 1)
            scale = 1;
        width = scaled_down(((unsigned long *)data)[0], scale);
        height = scaled_down(((unsigned long *)data)[1], scale);
        /* as Whisker sets its menu's size itself (Window::set_size): the
         * size is the window's least, and the window is made as small as
         * that allows */
        if (width > 0 && height > 0) {
            gtk_widget_set_size_request(window, width, height);
            gtk_window_resize(window, 1, 1);
        }
    }
    if (data != (void *)0)
        XFree(data);
}

/* The screen changed height and kept its width, as it does when the app has
 * the desktop end at Android's keyboard: the open menu changes height by as
 * much, at once, so the picture of the screen at its new size has the menu
 * at its new size too. trixie-screen-fit sets the size a moment later
 * (_TRIXIE_MENU_SIZE), to the same or nearly. */
static void menu_screen_changed(void *screen)
{
    static int last_width, last_height;
    int width = gdk_screen_get_width(screen), height = gdk_screen_get_height(screen);
    int before = last_height, same = width == last_width, w = 0, h = 0;
    void *window;

    last_width = width;
    last_height = height;
    if (!same || before <= 0 || height == before)
        return;
    window = whisker_window();
    if (window == (void *)0 || !gtk_widget_get_visible(window))
        return;
    gtk_window_get_size(window, &w, &h);
    h += height - before;
    if (w > 0 && h >= MENU_LEAST_HEIGHT) {
        gtk_widget_set_size_request(window, w, h);
        gtk_window_resize(window, 1, 1);
    }
}

/* Another program has the key grabbed for WHICH (Home's, the toolbar
 * button's): a shortcut of the desktop's put back after the panel had the
 * key, while the menu was open and the panel had let the key go. That
 * program acts on the key, and opens the menu or closes it: the panel
 * acting on it too had the menu open and close again at once. */
static int others_have(int which)
{
    void *display = gdk_x11_get_default_xdisplay();
    int i, taken;

    if (display == (void *)0 || home.keycode == 0 || (home.grabbed & (1 << which)))
        return 0;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    for (i = 0; i < 4; i++)
        XGrabKey(display, (int)home.keycode, home_mods[which] | home_locks[i],
                 XDefaultRootWindow(display), 1, 1 /* GrabModeAsync */, 1);
    taken = gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    home_ungrab_mods(display, which);
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
    return taken;
}

/* The X server's raw keys: Home's, with Super and Shift held. */
static void home_raw(const struct x_raw_event *raw, int press)
{
    unsigned int code = (unsigned int)raw->detail;

    if (code == home.super[0] || code == home.super[1]) {
        home.super_down = press;
        home.super_at = raw->time;
    } else if (code == home.shift[0] || code == home.shift[1]) {
        home.shift_down = press;
    } else if (press && code == home.keycode && !(raw->flags & KEY_REPEAT) &&
               home.super_down && raw->time - home.super_at < HELD_MS) {
        if (home.shift_down) {
            if (!others_have(0))
                home_pressed();
        } else if (home.toggles && !others_have(1)) {
            toggle_pressed();
        }
    }
}

/* Raw keys asked of the X server (libXi, which GDK has loaded), and XTest's
 * key (libXtst). Not in the panel's own process, which asks for raw presses
 * itself: the two would take each other's place. */
static void home_watch(void *display)
{
    int (*select_input)(void *display, unsigned long window, void *masks, int count);
    void *self;
    int first, errors;
    unsigned char bits[4] = { 0, 0, 0, 0 };
    struct x_input_mask mask;

    home.keycode = XKeysymToKeycode(display, SPACE);
    home.super[0] = XKeysymToKeycode(display, SUPER_L);
    home.super[1] = XKeysymToKeycode(display, SUPER_R);
    home.shift[0] = XKeysymToKeycode(display, SHIFT_L);
    home.shift[1] = XKeysymToKeycode(display, SHIFT_R);
    home.escape = XKeysymToKeycode(display, ESCAPE);
    self = g_module_open("libXtst.so.6", 0);
    if (self == (void *)0 || !g_module_symbol(self, "XTestFakeKeyEvent", (void **)&home.fake_key))
        home.fake_key = (void *)0;
    if (named(g_get_prgname(), "xfce4-panel") || home.keycode == 0 || home.super[0] == 0 ||
        home.shift[0] == 0)
        return;
    self = g_module_open("libXi.so.6", 0);
    if (self == (void *)0 || !g_module_symbol(self, "XISelectEvents", (void **)&select_input) ||
        !XQueryExtension(display, "XInputExtension", &home.input, &first, &errors)) {
        home.input = 0;
        return;
    }
    bits[RAW_KEY_PRESS >> 3] |= (unsigned char)(1 << (RAW_KEY_PRESS & 7));
    bits[RAW_KEY_RELEASE >> 3] |= (unsigned char)(1 << (RAW_KEY_RELEASE & 7));
    mask.device = 1; /* XIAllMasterDevices */
    mask.length = 4;
    mask.mask = bits;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    select_input(display, XDefaultRootWindow(display), &mask, 1);
    if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0)
        home.input = 0;
}

/* The grabbed key, as the X server sends it to the root window. */
static int home_event(void *xevent, void *event, void *data)
{
    const struct x_key_event *key = xevent;
    const struct x_cookie *cookie = xevent;
    const struct x_property_event *property = xevent;

    (void)event; (void)data;
    if (property->type == 28 /* PropertyNotify */ && home.size_atom != 0 &&
        property->atom == home.size_atom && property->state == 0 /* PropertyNewValue */) {
        menu_resize(property->display);
        return 0;
    }
    if (cookie->type == X_GENERIC_EVENT && home.input != 0 && cookie->extension == home.input &&
        cookie->data != (void *)0 &&
        (cookie->evtype == RAW_KEY_PRESS || cookie->evtype == RAW_KEY_RELEASE)) {
        home_raw(cookie->data, cookie->evtype == RAW_KEY_PRESS);
        return 0;
    }
    if ((key->type != 2 /* KeyPress */ && key->type != 3 /* KeyRelease */) ||
        home.keycode == 0 || key->keycode != home.keycode || !(key->state & MOD4_MASK))
        return 0; /* GDK_FILTER_CONTINUE */
    /* acted on here only where the raw keys are not read */
    if (key->type == 2 && home.input == 0) {
        if (key->state & SHIFT_MASK)
            home_pressed();
        else if (home.toggles)
            toggle_pressed();
    }
    return 2; /* GDK_FILTER_REMOVE */
}

/* Whisker's plugin, as it shows in the panel: the key is its process's. */
static void home_plugin(void *widget)
{
    static unsigned long plugin;
    char *name = (void *)0;

    if (home.plugin != (void *)0 || widget == (void *)0)
        return;
    if (plugin == 0)
        plugin = g_type_from_name("XfcePanelPlugin");
    if (plugin == 0 || !g_type_check_instance_is_a(widget, plugin))
        return;
    g_object_get(widget, "name", &name, (void *)0);
    if (named(name, "whiskermenu")) {
        void *display = gdk_x11_get_default_xdisplay();
        struct x_window_attributes root;

        home.plugin = g_object_ref(widget);
        /* The search field's cursor does not blink: each blink was a new
         * picture of the screen for the compositor and the client, two a
         * second while the menu was open. The process has only the menu. */
        if (gtk_settings_get_default() != (void *)0)
            g_object_set(gtk_settings_get_default(), "gtk-cursor-blink", 0, (void *)0);
        if (display != (void *)0) {
            home_watch(display);
            /* the root window's properties, with what GDK asks of it */
            home.size_atom = XInternAtom(display, "_TRIXIE_MENU_SIZE", 0);
            if (XGetWindowAttributes(display, XDefaultRootWindow(display), &root))
                XSelectInput(display, XDefaultRootWindow(display),
                             root.your_event_mask | (1L << 22) /* PropertyChangeMask */);
        }
        gdk_window_add_filter((void *)0, (void *)home_event, (void *)0);
        if (gdk_screen_get_default() != (void *)0) {
            menu_screen_changed(gdk_screen_get_default());
            g_signal_connect_object(gdk_screen_get_default(), "size-changed",
                                    (void *)menu_screen_changed, widget, 0);
        }
        home_grab();
    }
    g_free(name);
}

/* The key in the open menu. */
static int whisker_key(void *window, const int *event, void *data)
{
    unsigned int keyval = 0, state = 0;

    (void)data;
    if (*event != 8 /* GDK_KEY_PRESS */ && *event != 9 /* GDK_KEY_RELEASE */)
        return 0;
    if (!gdk_event_get_keyval(event, &keyval) || !gdk_event_get_state(event, &state) ||
        keyval != SPACE || !(state & (MOD4_MASK | SUPER_MASK)))
        return 0;
    if (*event == 8 && home.input == 0) {
        if (state & SHIFT_MASK)
            whisker_favorites(window);
        else if (home.toggles)
            toggle_pressed();
    }
    return 1;
}

/* The category last tapped in the menu: chosen again whenever Whisker
 * chooses another itself, as it chooses Favorites as the menu opens and as
 * it closes, and when the panel's button asks for the menu while it is held
 * open. A category is chosen by a tap when the press or release that GTK is
 * handling is on its button. */
static void *last_category;
static int category_restoring;

static int whisker_mark_drawn(void *window);

static int category_back(void *window)
{
    int changed = 0;

    category_restoring = 0;
    if (last_category != (void *)0 && gtk_widget_get_toplevel(last_category) == window &&
        gtk_widget_get_visible(last_category) && !gtk_toggle_button_get_active(last_category)) {
        gtk_toggle_button_set_active(last_category, 1);
        changed = 1;
    }
    /* the menu drew itself while this waited (whisker_drawn): it is drawn
     * again for what changed, or is as it will be shown */
    if (g_object_get_data(window, "trixie-whisker-drawn-pending") == (void *)2L) {
        g_object_set_data(window, "trixie-whisker-drawn-pending", changed ? (void *)1L : (void *)0);
        if (!changed)
            g_timeout_add(0, whisker_mark_drawn, g_object_ref(window));
    }
    g_object_unref(window);
    return 0;
}

static int category_tapped(void *button)
{
    void *event = gtk_get_current_event(), *widget;
    int tapped = 0;

    if (event != (void *)0) {
        widget = gtk_get_event_widget(event);
        tapped = widget != (void *)0 && (widget == button || gtk_widget_is_ancestor(widget, button));
        gdk_event_free(event);
    }
    return tapped;
}

/* "toggled" of every toggle button: the categories' radio buttons, beside
 * the window's first (Favorites), in the Whisker menu. */
static int category_toggled(void *hint, unsigned int count, const void *values, void *data)
{
    void *button = g_value_get_object(values);
    void *window, *entry = (void *)0, *first = (void *)0;

    (void)hint; (void)count; (void)data;
    if (button == (void *)0 || !gtk_toggle_button_get_active(button) ||
        !g_type_check_instance_is_a(button, gtk_radio_button_get_type()))
        return 1;
    window = gtk_widget_get_toplevel(button);
    if (!whisker_menu(window))
        return 1;
    whisker_find(window, &entry, &first, 16);
    if (first == (void *)0 || gtk_widget_get_parent(first) != gtk_widget_get_parent(button))
        return 1;
    if (category_tapped(button)) {
        if (last_category != button) {
            if (last_category != (void *)0)
                g_object_unref(last_category);
            last_category = g_object_ref(button);
        }
    } else if (last_category != (void *)0 && button != last_category && !category_restoring &&
               gtk_widget_get_visible(window) && g_object_get_data(window, FADING_OUT) == (void *)0) {
        category_restoring = 1;
        g_timeout_add(0, category_back, g_object_ref(window));
    }
    return 1;
}

static void whisker_closes(void *window, void *data)
{
    (void)window; (void)data;
    home_grab();
}

/* The panel's menu button ends where the open menu's column of categories
 * does, on the line that divides the categories from the programs, and the
 * panel's next item starts there. The button starts after what the panel
 * has before it (the CPU meter), so it is that much narrower than the
 * column. The column's width is the first category button's right edge in
 * the menu's window, known once the menu has been laid out: looked at as
 * the menu opens, and a few times after. The button's width and where it
 * starts, in the screen's pixels, are _TRIXIE_MENU_BUTTON on the root
 * window: trixie-text-focus tells Trixie.apk's client, whose own button
 * covers the panel's exactly. */
static unsigned long frame_of(void *display, unsigned long window);

/* While the app's client has its own button over the panel's menu button,
 * that one has no icon (trixie-text-focus), and is not marked as pressed
 * while the menu is open either: at the screen's right edge, where the
 * client's button is past the panel's end, the mark was an empty square.
 * _TRIXIE_MENU_BLANK on the root window says so; the class goes with the
 * button, which Whisker makes anew as it has its icon again. */
static void unmark_button(void)
{
    void *button = home.plugin != (void *)0 ? gtk_bin_get_child(home.plugin) : (void *)0;
    void *display = gdk_x11_get_default_xdisplay();
    unsigned long type = 0, items = 0, left = 0;
    unsigned char *data = (void *)0;
    int format = 0;

    if (button == (void *)0 || display == (void *)0)
        return;
    if (XGetWindowProperty(display, XDefaultRootWindow(display),
                           XInternAtom(display, "_TRIXIE_MENU_BLANK", 0), 0, 1, 0,
                           6 /* XA_CARDINAL */, &type, &format, &items, &left, &data) != 0)
        return;
    if (data != (void *)0 && format == 32 && items == 1)
        gtk_style_context_add_class(gtk_widget_get_style_context(button), UNMARKED);
    if (data != (void *)0)
        XFree(data);
}

/* Whisker makes its panel button anew when its icon is set, as
 * trixie-text-focus does each time the app's client joins or leaves, and the
 * new button is of the panel's own width again: the width it was given is
 * given again whenever the plugin is laid out with a button of another. */
static int divider_width, divider_pending;

static int divider_again(void *nothing)
{
    void *button = home.plugin != (void *)0 ? gtk_bin_get_child(home.plugin) : (void *)0;
    int width = -1, height = -1;

    (void)nothing;
    divider_pending = 0;
    unmark_button();
    if (button != (void *)0 && divider_width > 0) {
        gtk_widget_get_size_request(button, &width, &height);
        if (width != divider_width)
            gtk_widget_set_size_request(button, divider_width, -1);
    }
    return 0;
}

static void divider_laid_out(void *plugin, void *allocation, void *nothing)
{
    (void)plugin, (void)allocation, (void)nothing;
    if (divider_width > 0 && !divider_pending) {
        divider_pending = 1;
        g_timeout_add(0, divider_again, (void *)0);
    }
}

static int button_to_divider(void *window)
{
    void *entry = (void *)0, *category = (void *)0, *button, *display;
    long tries = (long)g_object_get_data(window, "trixie-divider-tries");
    int x = 0, y = 0, width, scale, left = 0, top = 0;
    unsigned long said[2], panel;
    struct x_window_attributes place;

    whisker_find(window, &entry, &category, 16);
    button = home.plugin != (void *)0 ? gtk_bin_get_child(home.plugin) : (void *)0;
    width = category != (void *)0 ? gtk_widget_get_allocated_width(category) : 0;
    if (button != (void *)0 && width > 1 && gtk_widget_get_visible(window) &&
        gtk_widget_translate_coordinates(category, window, 0, 0, &x, &y) && x >= 0) {
        width += x;
        scale = gtk_widget_get_scale_factor(window);
        if (scale < 1)
            scale = 1;
        display = gdk_x11_get_default_xdisplay();
        /* where the button starts in the panel: what the panel has before it */
        if (display != (void *)0 && gtk_widget_get_window(button) != (void *)0) {
            gdk_window_get_origin(gtk_widget_get_window(button), &left, &top);
            panel = frame_of(display, gdk_x11_window_get_xid(gtk_widget_get_window(button)));
            if (panel != 0 && XGetWindowAttributes(display, panel, &place))
                /* the panel's place in GTK's pixels, without a division, which
                 * a 32-bit ARM library would take from libgcc */
                for (x = place.x; x >= scale; x -= scale)
                    left--;
            else
                left = 0;
        }
        if (left < 0 || left * 2 >= width)
            left = 0;
        width -= left;
        gtk_widget_set_size_request(button, width, -1);
        if (divider_width == 0)
            g_signal_connect_data(home.plugin, "size-allocate", (void *)divider_laid_out,
                                  (void *)0, (void *)0, 1 /* after */);
        divider_width = width;
        said[0] = (unsigned long)(width * scale);
        said[1] = (unsigned long)(left * scale);
        if (display != (void *)0)
            XChangeProperty(display, XDefaultRootWindow(display),
                            XInternAtom(display, "_TRIXIE_MENU_BUTTON", 0), XA_CARDINAL, 32, 0,
                            said, 2);
        TR("menu-button", width, scale);
    }
    if (tries > 1) {
        g_object_set_data(window, "trixie-divider-tries", (void *)(tries - 1));
        return 1;
    }
    g_object_set_data(window, "trixie-divider-tries", (void *)0);
    g_object_unref(window);
    return 0;
}

struct gvalue {
    unsigned long type;
    union { long long i; double d; void *p; } data[2];
};

/* The menu stays open until a program started from it has its window, and a
 * slow device takes seconds to show one: a second tap on the same entry
 * would start it twice. One that is starting is not started again
 * (menu_activated). Once its window is there, or it put what it was asked
 * for in a window it had (a tab of Thunar's), it is started as ever.
 *
 * The menu is a process of its own (the panel's wrapper-2.0), without the
 * taskbar's libwnck. A start that is announced is over as its icon leaves
 * _TRIXIE_STARTING; one that is not, as a window opens that was not there,
 * or after LAUNCHED_US. */
#define LAUNCHED 8
#define LAUNCHED_US 6000000
#define LAUNCHED_WINDOWS 64
#define ANNOUNCED_MS 250 /* looked for this often whether it is announced */

static struct {
    char *text; /* the menu's name for it; none: no start */
    char *icon; /* as g_icon_to_string has it */
    long long at;
    int announced; /* its icon was in _TRIXIE_STARTING */
    unsigned long windows[LAUNCHED_WINDOWS]; /* as it was started */
    int count;
} launched[LAUNCHED];

/* The root window's PROPERTY: how many elements it has, 0 for none. */
static unsigned long root_property(const char *property, int format, unsigned char **data)
{
    void *display = gdk_x11_get_default_xdisplay();
    unsigned long type = 0, items = 0, left;
    int is = 0;

    *data = (void *)0;
    if (XGetWindowProperty(display, XDefaultRootWindow(display), XInternAtom(display, property, 0),
                           0, 1024, 0, 0, &type, &is, &items, &left, data) != 0 ||
        *data == (void *)0)
        return 0;
    return is == format ? items : 0;
}

/* Whether the icon of start N is in _TRIXIE_STARTING (names or files, a
 * line each). One of a theme's can have others to fall back on. */
static int launch_shown(int n)
{
    unsigned char *data;
    unsigned long items = root_property("_TRIXIE_STARTING", 8, &data), at, from = 0;
    int found = 0;

    for (at = 0; at < items && !found && launched[n].icon != (void *)0; at++) {
        if (data[at] != '\n')
            continue;
        data[at] = 0;
        found = at > from && g_strstr_len(launched[n].icon, -1, (const char *)data + from) != (void *)0;
        from = at + 1;
    }
    if (data != (void *)0)
        XFree(data);
    return found;
}

/* The windows there are: kept for start N (KEEP), or whether one is new. */
static int launch_windows(int n, int keep)
{
    unsigned char *data;
    unsigned long items = root_property("_NET_CLIENT_LIST", 32, &data), at;
    const unsigned long *windows = (const void *)data;
    int i, new = 0;

    if (keep)
        launched[n].count = 0;
    for (at = 0; at < items && !new; at++) {
        if (keep) {
            if (launched[n].count < LAUNCHED_WINDOWS)
                launched[n].windows[launched[n].count++] = windows[at];
            continue;
        }
        for (i = 0; i < launched[n].count && launched[n].windows[i] != windows[at]; i++)
            ;
        new = i == launched[n].count;
    }
    if (data != (void *)0)
        XFree(data);
    return new;
}

/* Whether start N is under way. */
static int launch_on(int n)
{
    if (launch_shown(n)) {
        launched[n].announced = 1;
        return 1;
    }
    return !launched[n].announced && !launch_windows(n, 0) &&
           g_get_monotonic_time() - launched[n].at < LAUNCHED_US;
}

/* Looks at each start until it is known to be announced, or over. */
static int launch_look(void *data)
{
    int n, left = 0;

    (void)data;
    for (n = 0; n < LAUNCHED; n++)
        if (launched[n].text != (void *)0 && !launched[n].announced && launch_on(n) &&
            !launched[n].announced)
            left = 1;
    return left;
}

/* Whether the entry TEXT is starting already; from now on it is. */
static int launching(const char *text, const char *icon)
{
    int n, at = 0;

    for (n = 0; n < LAUNCHED; n++) {
        if (launched[n].text == (void *)0)
            continue;
        if (!launch_on(n)) {
            g_free(launched[n].text);
            g_free(launched[n].icon);
            launched[n].text = launched[n].icon = (void *)0;
        } else if (g_strcmp0(launched[n].text, text) == 0) {
            return 1;
        }
    }
    for (n = 1; n < LAUNCHED; n++) /* a free place, or the oldest */
        if (launched[at].text != (void *)0 &&
            (launched[n].text == (void *)0 || launched[n].at < launched[at].at))
            at = n;
    g_free(launched[at].text);
    g_free(launched[at].icon);
    launched[at].text = g_strdup(text);
    launched[at].icon = g_strdup(icon);
    launched[at].at = g_get_monotonic_time();
    launched[at].announced = 0;
    launch_windows(at, 1);
    g_timeout_add(ANNOUNCED_MS, launch_look, (void *)0);
    return 0;
}

/* VIEW's handlers of the signal it was not to get work again. */
static int menu_unblocked(void *view)
{
    g_signal_handlers_unblock_matched(view, 1 /* by signal */,
                                      (unsigned int)(unsigned long)g_object_get_data(view, REFUSED),
                                      0, (void *)0, (void *)0, (void *)0);
    g_object_set_data(view, REFUSED, (void *)0);
    g_object_unref(view);
    return 0;
}

/* An entry of the Whisker menu is tapped or chosen: DATA is the signal. The
 * menu starts it in its handler, which comes after this, and which is kept
 * from it when the program is starting already. */
static int menu_activated(void *hint, unsigned int count, const void *values, void *data)
{
    const struct gvalue *given = values;
    void *view = g_value_get_object(values), *model = (void *)0, *path, *icon = (void *)0;
    struct iter row;
    char *text = (void *)0, *drawn = (void *)0;

    (void)hint;
    if (view == (void *)0 || !whisker_menu(gtk_widget_get_toplevel(view)))
        return 1;
    path = count > 1 ? g_value_get_boxed(&given[1]) : (void *)0;
    g_object_get(view, "model", &model, (void *)0);
    if (model == (void *)0)
        return 1;
    /* icon, name, tooltip, entry */
    if (path != (void *)0 && gtk_tree_model_get_n_columns(model) > 1 &&
        g_type_is_a(gtk_tree_model_get_column_type(model, 0), g_icon_get_type()) &&
        gtk_tree_model_get_column_type(model, 1) == 64 /* G_TYPE_STRING */ &&
        gtk_tree_model_get_iter(model, &row, path))
        gtk_tree_model_get(model, &row, 0, &icon, 1, &text, -1);
    if (icon != (void *)0)
        drawn = g_icon_to_string(icon);
    if (text != (void *)0 && launching(text, drawn)) {
        TR("launch-refused", 0, 0);
        if (g_object_get_data(view, REFUSED) == (void *)0) {
            g_object_set_data(view, REFUSED, data);
            g_signal_handlers_block_matched(view, 1, (unsigned int)(unsigned long)data, 0,
                                            (void *)0, (void *)0, (void *)0);
            g_timeout_add(0, menu_unblocked, g_object_ref(view));
        }
    }
    g_free(drawn);
    g_free(text);
    if (icon != (void *)0)
        g_object_unref(icon);
    g_object_unref(model);
    return 1;
}

/* Once, as the menu first opens. */
static void watch_menu(void)
{
    static int watching;
    unsigned int chosen;

    if (watching)
        return;
    watching = 1;
    g_type_class_ref(gtk_icon_view_get_type());
    chosen = g_signal_lookup("item-activated", gtk_icon_view_get_type());
    g_signal_add_emission_hook(chosen, 0, menu_activated, (void *)(unsigned long)chosen, (void *)0);
    g_type_class_ref(gtk_tree_view_get_type());
    chosen = g_signal_lookup("row-activated", gtk_tree_view_get_type());
    g_signal_add_emission_hook(chosen, 0, menu_activated, (void *)(unsigned long)chosen, (void *)0);
    g_type_class_ref(gtk_toggle_button_get_type());
    g_signal_add_emission_hook(g_signal_lookup("toggled", gtk_toggle_button_get_type()), 0,
                               category_toggled, (void *)0, (void *)0);
}

/* A button for Pi-hole after the categories, where the package
 * whiskermenu-pi (contrib/phi) is installed: its library makes it. Only
 * where this device runs Pi-hole (FTL): without it the menu has no button,
 * and the library is not loaded. */
#define PHI "/usr/lib/whiskermenu-pi/libphi.so"
#define PHI_FTL "/usr/bin/pihole-FTL"

static void whisker_phi(void *window)
{
    static void *library;
    static int looked;
    void (*sidebar)(void *menu, void *categories) = (void *)0;
    void *entry = (void *)0, *category = (void *)0;

    if (!looked) {
        looked = 1;
        if (g_file_test(PHI_FTL, 1 << 4)) /* G_FILE_TEST_EXISTS */
            library = g_module_open(PHI, 0);
    }
    whisker_find(window, &entry, &category, 16);
    if (library != (void *)0 && category != (void *)0 &&
        g_module_symbol(library, "phi_sidebar", (void **)&sidebar))
        sidebar(window, gtk_widget_get_parent(category));
}

/* Whisker's lists ask for the wheel's steps and not its small parts (to
 * select the program under the pointer as it turns), so the finger's drag,
 * which turns the wheel in small parts, came to them as whole steps: the
 * list jumped a row at a time. And GTK scrolls a program it selects fully
 * into view, which stopped the list from coasting. The lists in WIDGET ask
 * for the small parts too, and leave the wheel to their scrolled pane; the
 * pointer's moves still select. */
#define SMOOTH "trixie-smooth"
static void texts_changed(void);

/* As a grid scrolls, GTK moves its drawing and then walks every program
 * in it for the accessibility bus, to tell it which are showing: a fifth
 * of the menu's time as a finger scrolled it, once the icons and names
 * were kept, and as much again for the bus and its listeners. Nothing
 * here asks the menu's grids which programs show (trixie-text-focus
 * follows the focus and Chromium's address bar), so in Whisker's grids
 * the scroll only moves the drawing, as GTK's own handler does first. */
static void grid_place(void *grid);

/* A list pulled past its end follows the finger, less the further it is
 * pulled, stays with it while it is held,
 * and goes back in one move, half a second long, as the finger lifts; one
 * that coasts into its end runs past it, further the faster it came, and
 * back in as long: the
 * menu's grids, and the scrolled panes of every GTK 3 program (not its
 * lists of lines, a file manager's among them, which stay as they are).
 * GTK's own sign of the end, a glow the theme draws flat, is left out of
 * these lists. The finger's drag comes as a wheel turned in small parts,
 * and the list's coasting as more of them, so the client says when a finger
 * is on the screen (_TRIXIE_FINGER on the root window, by
 * trixie-text-focus); without that, as with a mouse's wheel, the list only
 * runs a little past its end. */
#define BAND "trixie-band"
#define BAND_SPRING 11.0    /* a second: the spring that takes it back, settled in half a second */
#define BAND_BACK_US 750000 /* by when it is back to the pixel */
#define BAND_GIVE 0.55      /* of the finger's way, at first */
#define BAND_CARRY_MOST 0.2 /* of what shows: the furthest its speed carries a list past its end */
#define BAND_SPEED_US 60000 /* the list's speed is taken over this long */
#define BAND_NEW_TURN 300000 /* microseconds without the wheel: the next turn is another */
struct band {
    double over;        /* pixels the finger is past the list's end: below zero, past its top */
    double pull;        /* pixels the list is drawn past its end */
    double back_from;   /* the pull the way back began at, or how far a run past the end goes */
    double further;     /* how much further it runs past the end before it is back */
    double unit;        /* pixels to a turn of the wheel, as GTK scrolled the list by it */
    double turned, from; /* the turn GTK is scrolling by, and the list's place before it */
    long long turned_at, began;
    long long timed_at; /* the speed: since when, how far, and the last one taken */
    double timed, speed;
    int ticking, bounced;
    int rest_x, rest_y; /* where a list or pane's drawing is at rest (a grid's follows its place) */
    double last;        /* the turn before this one, pixels */
    int last_took;      /* and the microseconds it came after the one before it */
};
static unsigned long band_atom;     /* _TRIXIE_FINGER, on the root window */
static int band_finger_down;
static void *band_pulled;   /* the list last pulled */

static int band_ends(void *grid, double *low, double *high, double *page)
{
    void *adjustment = gtk_scrollable_get_vadjustment(grid);

    if (adjustment == (void *)0)
        return 0;
    *page = gtk_adjustment_get_page_size(adjustment);
    *low = gtk_adjustment_get_lower(adjustment);
    *high = gtk_adjustment_get_upper(adjustment) - *page;
    return *page >= 1 && *high > *low;
}

/* What a held pull nears and never reaches: all that shows. */
static double band_most(void *grid, double page)
{
    (void)grid;
    return page;
}

/* The list's speed now, pixels a second: over the time being counted if
 * that is long enough to tell, and else as it was counted last. */
static double band_speed(struct band *band, long long now)
{
    int counted = (int)(now - band->timed_at);

    if (now - band->turned_at > 150000)
        return 0;
    if (counted >= 20000)
        return band->timed * 1000000.0 / counted;
    return band->speed != 0 ? band->speed : band->timed * 1000000.0 / 20000;
}

/* How far a list this fast runs past its end. */
static double band_carry(double speed, double page)
{
    /* half as far as the spring would stop a list that meets it this fast:
     * the client's lists coast fast */
    double far = speed / (BAND_SPRING * 2.718) / 2, most = page * BAND_CARRY_MOST;

    return far > most ? most : far < -most ? -most : far;
}

/* The window a pane draws in. */
static void *band_drawn(void *list)
{
    if (!gtk_widget_get_realized(list))
        return (void *)0;
    if (g_type_check_instance_is_a(list, gtk_viewport_get_type()))
        return gtk_viewport_get_bin_window(list);
    return (void *)0;
}

/* Before a pull: where the drawing is, to pull it from and put it back. */
static void band_rest(void *list, struct band *band)
{
    void *drawn = band_drawn(list);

    if (drawn != (void *)0 && band->pull == 0 && !band->ticking)
        gdk_window_get_position(drawn, &band->rest_x, &band->rest_y);
}

static double band_stretch(double over, double most)
{
    double far = over < 0 ? -over : over, pull = most * (1 - 1 / (far * BAND_GIVE / most + 1));

    return over < 0 ? -pull : pull;
}

static double band_unstretch(double pull, double most)
{
    double far = pull < 0 ? -pull : pull, over;

    if (far > most * 0.95)
        far = most * 0.95;
    over = far * most / (BAND_GIVE * (most - far));
    return pull < 0 ? -over : over;
}

/* GTK's: the page's height to the power of two thirds */
static double band_unit(double page)
{
    double root = page > 1 ? page / 3 : 1;
    int i;

    for (i = 0; i < 40; i++)
        root = (2 * root + page / (root * root)) / 3;
    return root * root;
}

static int band_tick(void *grid, void *clock, void *data)
{
    struct band *band = data;
    /* an int: 32-bit ARM has no long long to double */
    int passed = (int)(gdk_frame_clock_get_frame_time(clock) - band->began);

    if (band_finger_down) {
        band->ticking = 0;      /* the finger has it again */
        return 0;
    }
    if (passed < 0)
        passed = 0;
    if (passed >= BAND_BACK_US) {
        band->pull = band->over = 0;
        band->ticking = 0;
    } else {
        /* a spring that does not swing: from where it was let go, and with
         * the speed it came at, out and back */
        double turn = BAND_SPRING * passed / 1000000.0, fade = 1 + turn / 64;
        int i;

        for (i = 0; i < 6; i++)
            fade *= fade;       /* e to the power of the turn, nearly */
        band->pull = (band->back_from * (1 + turn) + band->further * 2.718 * turn) / fade;
    }
    grid_place(grid);
    return band->ticking;
}

static void band_back(void *grid, struct band *band, double from, double further)
{
    band->back_from = from;
    band->further = further;
    band->began = g_get_monotonic_time();
    if (band->ticking)
        return;
    band->ticking = 1;
    gtk_widget_add_tick_callback(grid, band_tick, band, (void *)0);
}

/* A finger went down on the screen, or the last one lifted. */
static void band_finger(void)
{
    unsigned char *data;
    int down = root_property("_TRIXIE_FINGER", 32, &data) > 0 && *(unsigned long *)data != 0;
    struct band *band = band_pulled != (void *)0 ? g_object_get_data(band_pulled, BAND) : (void *)0;
    double low, high, page;

    if (data != (void *)0)
        XFree(data);
    band_finger_down = down;
    if (band == (void *)0)
        return;
    if (down) {
        band->bounced = 0;
        band->over = band_ends(band_pulled, &low, &high, &page) ?
                     band_unstretch(band->pull, band_most(band_pulled, page)) : 0;
    } else {
        if (band->pull != 0 && band_ends(band_pulled, &low, &high, &page)) {
            band->bounced = 1;  /* what coasts on after the finger is not a second pull */
            /* a finger that left it fast carries it on, as far as its speed says */
            double far = band_carry(band_speed(band, g_get_monotonic_time()), page);
            if ((far < 0) != (band->pull < 0) || (far < 0 ? -far : far) < (band->pull < 0 ? -band->pull : band->pull))
                far = band->pull;
            band_back(band_pulled, band, band->pull, far - band->pull);
        }
    }
}

static void band_gone(void *grid)
{
    if (band_pulled == grid)
        band_pulled = (void *)0;
}

static int band_event(void *xevent, void *event, void *data)
{
    const struct x_property_event *property = xevent;

    (void)event; (void)data;
    if (property->type == 28 /* PropertyNotify */ && property->atom == band_atom)
        band_finger();
    return 0;   /* GDK_FILTER_CONTINUE */
}

/* The root window's properties, with what the program asks of it already. */
static void band_listen(void)
{
    void *display = gdk_x11_get_default_xdisplay();
    struct x_window_attributes root;

    if (band_atom != 0 || display == (void *)0)
        return;
    band_atom = XInternAtom(display, "_TRIXIE_FINGER", 0);
    if (XGetWindowAttributes(display, XDefaultRootWindow(display), &root))
        XSelectInput(display, XDefaultRootWindow(display),
                     root.your_event_mask | (1L << 22) /* PropertyChangeMask */);
    gdk_window_add_filter((void *)0, (void *)band_event, (void *)0);
    band_finger();
}

static int band_turned(void *pane, void *event, void *grid)
{
    struct band *band = g_object_get_data(grid, BAND);
    double across, down, low, high, page, place, by;
    long long now = g_get_monotonic_time(), since;
    int fresh, took;
    double due;

    (void)pane;
    if (band == (void *)0 || !gdk_event_get_scroll_deltas(event, &across, &down) || down == 0 ||
        !band_ends(grid, &low, &high, &page))
        return 0;
    since = now - band->turned_at;
    band->turned_at = now;
    if (since > BAND_NEW_TURN && !band_finger_down)
        band->bounced = 0;
    place = gtk_adjustment_get_value(gtk_scrollable_get_vadjustment(grid));
    if (band->unit <= 0)
        band->unit = band_unit(page);
    by = down * band->unit;
    /* The wheel comes in bursts, so one turn says little of the speed. */
    if (since > 150000) {
        band->speed = band->timed = 0;
        band->timed_at = now;
    } else if (now - band->timed_at >= BAND_SPEED_US) {
        band->speed = band->timed * 1000000.0 / (int)(now - band->timed_at);
        band->timed = 0;
        band->timed_at = now;
    }
    band->timed += by;
    /* A list coasts ever slower: a turn much larger than the last is the
     * finger's again, a swipe so short that word of the finger (which comes
     * another way) is not here yet. It bounces as any other. The client's
     * coasting stalls now and then and makes up for it in one turn, three
     * frames' worth at once, which is no swipe: so larger for the time it
     * took, against the last one's. */
    took = since < BAND_NEW_TURN ? (int)since : BAND_NEW_TURN;
    if (took < 8000)
        took = 8000;    /* a frame: turns that come together count as one apart */
    due = band->last < 0 ? -band->last : band->last;
    if (band->last_took > 0 && took > band->last_took)
        due = due * took / band->last_took;
    fresh = !band_finger_down && band->bounced && since < BAND_NEW_TURN &&
            (by < 0 ? -by : by) > 2 * due + 8;
    band->last = by;
    band->last_took = took;
    if (band->pull == 0 && !band->ticking &&
        !((place <= low && by < 0) || (place >= high && by > 0))) {
        if (band->bounced && !band_finger_down && ((place <= low) || (place >= high)))
            band->bounced = 0;  /* turned back into the list */
        band->turned = down;    /* GTK scrolls the list */
        band->from = place;
        return 0;
    }
    band_rest(grid, band);
    band_pulled = grid;
    if (band_finger_down) {
        if ((band->over < 0 && band->over + by >= 0) || (band->over > 0 && band->over + by <= 0))
            band->over = 0;
        else
            band->over += by;
        band->pull = band_stretch(band->over, band_most(grid, page));
        grid_place(grid);
    } else if (fresh) {
        /* with what is left of the bounce before, and as fast as this turn says */
        double far = band_carry(by * 60, page);

        if ((far < 0 ? -far : far) > (band->pull < 0 ? -band->pull : band->pull) || (far < 0) != (band->pull < 0))
            band_back(grid, band, band->pull, far - band->pull);
    } else if (!band->bounced && !band->ticking) {
        /* coasted into its end, or a wheel turned there: once, further the
         * faster it came */
        double speed;

        band->turned_at = now - (since < 150000 ? since : 0);  /* as before this turn, for the speed */
        speed = band_speed(band, now);
        band->turned_at = now;
        if ((speed < 0) != (by < 0))
            speed = 0;
        band->bounced = 1;
        band_back(grid, band, 0, band_carry(speed, page));
    }
    return 1;
}

/* The Whisker menu's categories: they scroll as GTK has it, without the
 * stretch, which made a swipe through them judder. */
static int band_left_out(void *list)
{
    void *held = g_type_check_instance_is_a(list, gtk_viewport_get_type()) ? gtk_bin_get_child(list) : (void *)0;

    return gtk_style_context_has_class(gtk_widget_get_style_context(list), "categories") ||
           (held != (void *)0 && gtk_style_context_has_class(gtk_widget_get_style_context(held), "categories"));
}

static void band_watch(void *grid)
{
    void *pane = gtk_widget_get_ancestor(grid, gtk_scrolled_window_get_type());

    if (pane == (void *)0 || g_object_get_data(grid, BAND) != (void *)0 || band_left_out(grid))
        return;
    band_listen();
    g_object_set_data_full(grid, BAND, g_malloc0(sizeof(struct band)), g_free);
    gtk_style_context_add_class(gtk_widget_get_style_context(pane), "trixie-banded");
    g_signal_connect_data(pane, "scroll-event", (void *)band_turned, grid, (void *)0, 0);
    g_signal_connect_data(grid, "destroy", (void *)band_gone, (void *)0, (void *)0, 0);
}

static void grid_place(void *grid)
{
    void *window = gtk_widget_get_window(grid), *children, *drawn = (void *)0;
    struct band *band = g_object_get_data(grid, BAND);
    struct list *child;

    if (window == (void *)0 || !gtk_widget_get_realized(grid))
        return;
    if (!g_type_check_instance_is_a(grid, gtk_icon_view_get_type())) {
        drawn = band_drawn(grid);
        if (drawn != (void *)0 && band != (void *)0)
            gdk_window_move(drawn, band->rest_x, band->rest_y - (int)band->pull);
        return;
    }
    children = gdk_window_get_children(window);
    for (child = children; child != (void *)0; child = child->next) {
        void *owner = (void *)0;

        gdk_window_get_user_data(child->data, &owner);
        if (owner == grid)
            drawn = child->data;
    }
    g_list_free(children);
    if (drawn != (void *)0)
        gdk_window_move(drawn, -(int)gtk_adjustment_get_value(gtk_scrollable_get_hadjustment(grid)),
                        -(int)gtk_adjustment_get_value(gtk_scrollable_get_vadjustment(grid)) -
                        (band != (void *)0 ? (int)band->pull : 0));
}

static void grid_scrolled(void *adjustment, void *grid)
{
    struct band *band = g_object_get_data(grid, BAND);
    double low, high, page;

    /* how far GTK scrolls the list for a turn of the wheel, where neither end cut it short */
    if (band != (void *)0 && band->turned != 0 && adjustment == gtk_scrollable_get_vadjustment(grid)) {
        double place = gtk_adjustment_get_value(adjustment);

        if (band_ends(grid, &low, &high, &page) && place > low && place < high &&
            (place - band->from) / band->turned > 0)
            band->unit = (place - band->from) / band->turned;
        band->turned = 0;
    }
    grid_place(grid);
}

static void quiet_scroll(void *grid)
{
    void *adjustments[2];
    unsigned int changed = g_signal_lookup("value-changed", gtk_adjustment_get_type());
    int i;

    adjustments[0] = gtk_scrollable_get_hadjustment(grid);
    adjustments[1] = gtk_scrollable_get_vadjustment(grid);
    for (i = 0; i < 2; i++) {
        if (adjustments[i] == (void *)0)
            return;
    }
    for (i = 0; i < 2; i++) {
        /* GTK's handler, the one the grid gave the adjustment itself */
        if (g_signal_handlers_block_matched(adjustments[i], 1 | 16 /* by signal and data */, changed,
                                            0, (void *)0, (void *)0, grid) == 0)
            continue;
        g_signal_connect_data(adjustments[i], "value-changed", (void *)grid_scrolled, grid,
                              (void *)0, 0);
    }
    band_watch(grid);
}
static void smooth_lists(void *widget)
{
    if (g_type_check_instance_is_a(widget, gtk_icon_view_get_type()) ||
        g_type_check_instance_is_a(widget, gtk_tree_view_get_type())) {
        if (g_object_get_data(widget, SMOOTH) == (void *)0) {
            g_object_set_data(widget, SMOOTH, (void *)1L);
            gtk_widget_add_events(widget, 1 << 23 /* GDK_SMOOTH_SCROLL_MASK */);
            g_signal_handlers_block_matched(widget, 1 /* by signal */,
                                            g_signal_lookup("scroll-event", gtk_widget_get_type()), 0,
                                            (void *)0, (void *)0, (void *)0);
            if (g_type_check_instance_is_a(widget, gtk_icon_view_get_type()))
                quiet_scroll(widget);
            g_signal_connect_data(widget, "style-updated", (void *)texts_changed, (void *)0,
                                  (void *)0, 0);
        }
    } else if (g_type_check_instance_is_a(widget, gtk_container_get_type())) {
        void *children = gtk_container_get_children(widget);
        struct list *child;

        for (child = children; child != (void *)0; child = child->next)
            smooth_lists(child->data);
        g_list_free(children);
    }
}

/* Whisker draws each program's icon by looking it up in the icon theme and
 * loading its file again, every time the list is drawn: the icon theme
 * keeps the last few it loaded, fewer than a page of the list shows with
 * the categories, so as a finger scrolled the list, each frame read and
 * decoded every icon on it, a third of the menu's time. Whisker's icon cell
 * draws here instead (its class's render), the same way, from the pictures
 * it loaded before; they go when the icon theme changes. */
#define USE_BUILTIN 4
#define ICON_FORCE_SIZE 16
static void (*whisker_render)(void *, void *, void *, const struct rectangle *,
                              const struct rectangle *, int);
static void *icon_pictures;     /* "SIZE SCALE LAUNCHER ICON" -> struct picture, or NULL */
/* A picture kept, in the X server: drawn from there, it is not sent to the
 * X server again for every frame, which held each frame up until the X
 * server had drawn the one before. X, Y, WIDTH and HEIGHT, in the
 * picture's pixels, are the part of it that is drawn. */
struct picture {
    void *surface;
    int x, y, width, height;
};

static void destroy_picture(void *picture)
{
    if (picture != (void *)0) {
        cairo_surface_destroy(((struct picture *)picture)->surface);
        g_free(picture);
    }
}

/* IMAGE, of SCALE, as a picture kept in WINDOW's X server (or, where
 * that cannot be made, IMAGE itself); IMAGE is given up. */
static void *on_server(void *window, void *image, int scale)
{
    void *kept, *drawing;

    if (window == (void *)0)
        return image;
    kept = gdk_window_create_similar_surface(window, 0x3000 /* COLOR_ALPHA */,
                                             (int)(cairo_image_surface_get_width(image) / (double)scale),
                                             (int)(cairo_image_surface_get_height(image) / (double)scale));
    if (kept == (void *)0)
        return image;
    drawing = cairo_create(kept);
    cairo_set_source_surface(drawing, image, 0, 0);
    cairo_paint(drawing);
    cairo_destroy(drawing);
    cairo_surface_destroy(image);
    return kept;
}
static void icons_changed(void)
{
    g_hash_table_remove_all(icon_pictures);
}

static void *icon_picture(void *widget, void *theme, void *icon, int size, int launcher)
{
    int scale = gtk_widget_get_scale_factor(widget);
    void *window = gtk_widget_get_window(widget);
    void *surface = (void *)0, *info;
    struct picture *picture;

    info = gtk_icon_theme_lookup_by_gicon_for_scale(theme, icon, size, scale,
                                                    USE_BUILTIN | ICON_FORCE_SIZE);
    if (info != (void *)0) {
        surface = gtk_icon_info_load_surface(info, window, (void *)0);
        g_object_unref(info);
    }
    if (surface == (void *)0) {
        info = gtk_icon_theme_lookup_icon_for_scale(theme, launcher ? "application-x-executable" : "applications-other",
                                                    size, scale, USE_BUILTIN | ICON_FORCE_SIZE);
        if (info != (void *)0) {
            surface = gtk_icon_info_load_surface(info, window, (void *)0);
            g_object_unref(info);
        }
    }
    if (surface == (void *)0)
        return (void *)0;
    picture = g_malloc0(sizeof *picture);
    picture->width = cairo_image_surface_get_width(surface);
    picture->height = cairo_image_surface_get_height(surface);
    picture->surface = on_server(window, surface, scale);
    return picture;
}

static void cached_icon_render(void *cell, void *cr, void *widget, const struct rectangle *background,
                               const struct rectangle *area, int flags)
{
    void *icon = (void *)0, *launcher = (void *)0, *found;
    struct picture *picture;
    void *theme = gtk_icon_theme_get_for_screen(gtk_widget_get_screen(widget));
    struct rectangle clip, place, drawn;
    char *name, *key;
    int size = 0, scale;

    g_object_get(cell, "gicon", &icon, "size", &size, "launcher", &launcher, (void *)0);
    if (icon == (void *)0)
        return;
    name = g_icon_to_string(icon);
    if (name == (void *)0) {    /* an icon with no name: Whisker's own way */
        g_object_unref(icon);
        whisker_render(cell, cr, widget, background, area, flags);
        return;
    }
    scale = gtk_widget_get_scale_factor(widget);
    key = g_strdup_printf("%d %d %d %s", size, scale, launcher != (void *)0, name);
    g_free(name);
    if (g_hash_table_lookup_extended(icon_pictures, key, (void **)0, &found)) {
        picture = found;
        g_free(key);
    } else {
        picture = icon_picture(widget, theme, icon, size, launcher != (void *)0);
        g_hash_table_insert(icon_pictures, key, picture);
    }
    g_object_unref(icon);
    if (picture == (void *)0 || !gdk_cairo_get_clip_rectangle(cr, &clip))
        return;
    /* (in floating point: 32-bit ARM divides whole numbers only through
     * libgcc, which this does not link) */
    place.width = (int)(picture->width / (double)scale);
    place.height = (int)(picture->height / (double)scale);
    place.x = area->x + (area->width - place.width) / 2;
    place.y = area->y + (area->height - place.height) / 2;
    if (gdk_rectangle_intersect(&clip, &place, &drawn)) {
        cairo_set_source_surface(cr, picture->surface, place.x, place.y);
        cairo_rectangle(cr, drawn.x, drawn.y, drawn.width, drawn.height);
        cairo_fill(cr);
    }
}


/* The names under the programs' icons, likewise: GTK lays each one out
 * again for every frame (a third of the menu's time as a finger scrolled
 * the list, with the icons kept). In Whisker's grids, a name is drawn
 * from the picture GTK made of it at that size and state, made again when
 * the list's style changes. */
static void (*text_render)(void *, void *, void *, const struct rectangle *,
                           const struct rectangle *, int);
static void *text_pictures;     /* "CELL WIDTH HEIGHT WRAP FLAGS STATE SCALE TEXT" -> struct picture */
static void texts_changed(void)
{
    if (text_pictures != (void *)0)
        g_hash_table_remove_all(text_pictures);
}

/* What of a name's picture has the text: only that part is drawn, as the X
 * server blends all of what it is given. */
static void ink(struct picture *text)
{
    unsigned char *data;
    int width, height, stride, x, y, left, right, top = -1, bottom = -1;

    cairo_surface_flush(text->surface);
    data = cairo_image_surface_get_data(text->surface);
    width = cairo_image_surface_get_width(text->surface);
    height = cairo_image_surface_get_height(text->surface);
    stride = cairo_image_surface_get_stride(text->surface);
    left = width;
    right = -1;
    for (y = 0; data != (void *)0 && y < height; y++) {
        const unsigned int *row = (const unsigned int *)(data + (long)y * stride);

        for (x = 0; x < width; x++)
            if (row[x] >> 24 != 0) {
                if (x < left)
                    left = x;
                if (x > right)
                    right = x;
                if (top < 0)
                    top = y;
                bottom = y;
            }
    }
    text->x = left;
    text->y = top;
    text->width = right < 0 ? 0 : right - left + 1;
    text->height = bottom < 0 ? 0 : bottom - top + 1;
}

static void cached_text_render(void *cell, void *cr, void *widget, const struct rectangle *background,
                               const struct rectangle *area, int flags)
{
    struct rectangle at, behind;
    struct picture *picture;
    void *found, *drawing;
    char *text = (void *)0, *key;
    int wrap = -1, scale;

    if (text_pictures == (void *)0 || !g_type_check_instance_is_a(widget, gtk_icon_view_get_type()) ||
        g_object_get_data(widget, SMOOTH) == (void *)0 || area->width <= 0 || area->height <= 0 ||
        area->width > 2048 || area->height > 2048) {
        text_render(cell, cr, widget, background, area, flags);
        return;
    }
    g_object_get(cell, "text", &text, "wrap-width", &wrap, (void *)0);
    if (text == (void *)0) {
        text_render(cell, cr, widget, background, area, flags);
        return;
    }
    scale = gtk_widget_get_scale_factor(widget);
    key = g_strdup_printf("%p %d %d %d %d %d %d %s", cell, area->width, area->height, wrap, flags,
                          gtk_widget_get_state_flags(widget), scale, text);
    g_free(text);
    if (g_hash_table_lookup_extended(text_pictures, key, (void **)0, &found)) {
        picture = found;
        g_free(key);
    } else {
        if (g_hash_table_size(text_pictures) > 1000)
            g_hash_table_remove_all(text_pictures);
        picture = g_malloc0(sizeof *picture);
        picture->surface = cairo_image_surface_create(0 /* ARGB32 */, area->width * scale,
                                                      area->height * scale);
        cairo_surface_set_device_scale(picture->surface, scale, scale);
        drawing = cairo_create(picture->surface);
        at.x = 0;
        at.y = 0;
        at.width = area->width;
        at.height = area->height;
        behind = *background;
        behind.x -= area->x;
        behind.y -= area->y;
        text_render(cell, drawing, widget, &behind, &at, flags);
        cairo_destroy(drawing);
        ink(picture);
        picture->surface = on_server(gtk_widget_get_window(widget), picture->surface, scale);
        g_hash_table_insert(text_pictures, key, picture);
    }
    if (picture->width == 0)
        return;
    cairo_set_source_surface(cr, picture->surface, area->x, area->y);
    cairo_rectangle(cr, area->x + picture->x / (double)scale, area->y + picture->y / (double)scale,
                    picture->width / (double)scale, picture->height / (double)scale);
    cairo_fill(cr);
}

/* Once Whisker's icon cell is known. Its class begins as GtkCellRenderer's
 * does: GObject's class, then seven of GtkCellRenderer's functions, then
 * render, which GtkCellRenderer leaves empty, as it does the one before
 * (get_size). Where that is not so, Whisker draws its own way. */
static void cache_icons(void)
{
    static int done;
    unsigned long type, base, text;
    struct type_query object;
    void **cell, **plain;
    int i;

    if (done)
        return;
    type = g_type_from_name("WhiskerMenuIconRenderer");
    base = g_type_from_name("GtkCellRenderer");
    if (type == 0 || base == 0)
        return;
    done = 1;
    g_type_query(g_type_from_name("GInitiallyUnowned"), &object);
    if (object.class_size == 0)
        return;
    cell = (void **)((char *)g_type_class_ref(type) + object.class_size);
    plain = (void **)((char *)g_type_class_ref(base) + object.class_size);
    for (i = 0; i < 6; i++)
        if (plain[i] == (void *)0)
            return;
    if (plain[6] != (void *)0 || plain[7] != (void *)0 || cell[7] == (void *)0)
        return;
    whisker_render = (void (*)(void *, void *, void *, const struct rectangle *,
                               const struct rectangle *, int))cell[7];
    icon_pictures = g_hash_table_new_full(g_str_hash, g_str_equal, g_free, destroy_picture);
    g_signal_connect_data(gtk_icon_theme_get_default(), "changed", (void *)icons_changed,
                          (void *)0, (void *)0, 0);
    cell[7] = (void *)cached_icon_render;
    text = g_type_from_name("GtkCellRendererText");
    if (text != 0) {
        cell = (void **)((char *)g_type_class_ref(text) + object.class_size);
        if (cell[7] != (void *)0) {
            text_render = (void (*)(void *, void *, void *, const struct rectangle *,
                                    const struct rectangle *, int))cell[7];
            text_pictures = g_hash_table_new_full(g_str_hash, g_str_equal, g_free, destroy_picture);
            cell[7] = (void *)cached_text_render;
        }
    }
}

/* The menu has drawn itself once since it opened, on the category it opens
 * on: _TRIXIE_MENU_DRAWN (a count) on its window says so, once the picture
 * has gone to the X server, and trixie-text-focus, which keeps the menu
 * unseen until it is laid out and in its place, shows it then rather than
 * after a while with nothing changing. */
#define DRAWN_PENDING "trixie-whisker-drawn-pending"

static int whisker_mark_drawn(void *window)
{
    static unsigned long atom, count;
    void *display = gdk_x11_get_default_xdisplay(), *own = gtk_widget_get_window(window);

    if (display != (void *)0 && own != (void *)0 && gtk_widget_get_mapped(window)) {
        if (atom == 0)
            atom = XInternAtom(display, "_TRIXIE_MENU_DRAWN", 0);
        count++;
        XChangeProperty(display, gdk_x11_window_get_xid(own), atom, XA_CARDINAL, 32,
                        0 /* PropModeReplace */, (unsigned char *)&count, 1);
        XFlush(display);
    }
    g_object_unref(window);
    return 0;
}

static int whisker_drawn(void *window, void *cr, void *data)
{
    (void)cr; (void)data;
    /* not before the category last chosen is chosen again (category_back) */
    if (g_object_get_data(window, DRAWN_PENDING) == (void *)0)
        return 0;
    if (category_restoring) {
        g_object_set_data(window, DRAWN_PENDING, (void *)2L);
        return 0;
    }
    g_object_set_data(window, DRAWN_PENDING, (void *)0);
    g_timeout_add(0, whisker_mark_drawn, g_object_ref(window));
    return 0;
}

static void whisker_opens(void *window)
{
    smooth_lists(window);
    cache_icons();
    watch_menu();
    if (g_object_get_data(window, FAVORED) == (void *)0) {
        g_object_set_data(window, FAVORED, (void *)1L);
        g_signal_connect_data(window, "event", (void *)whisker_key, (void *)0, (void *)0, 0);
        g_signal_connect_data(window, "unmap", (void *)whisker_closes, (void *)0, (void *)0, 1 /* after */);
        g_signal_connect_data(window, "draw", (void *)whisker_drawn, (void *)0, (void *)0, 1 /* after */);
    }
    g_object_set_data(window, DRAWN_PENDING, (void *)1L);
    home_ungrab();
    unmark_button();
    whisker_favorites(window);
    whisker_phi(window);
    if (last_category != (void *)0 && !category_restoring) {
        category_restoring = 1;
        g_timeout_add(0, category_back, g_object_ref(window));
    }
    if (g_object_get_data(window, "trixie-divider-tries") == (void *)0) {
        g_object_set_data(window, "trixie-divider-tries", (void *)5L);
        g_timeout_add(200, button_to_divider, g_object_ref(window));
    }
}

/* The Whisker menu's programs, shown as icons with their names below: half
 * as much room again between an icon and its name. The view's "spacing" is
 * what GTK leaves between the two; the rest of that room is the cells' own,
 * about 10 of the screen's pixels with it, so 5 more are added, in GTK's
 * pixels for the window's scale, 2 at least. Once for each view. */
#define SPACED "trixie-whisker-spaced"

static void whisker_spaced(void *widget)
{
    unsigned long view = g_type_from_name("GtkIconView");
    int spacing = 0, scale, more;

    if (widget == (void *)0 || view == 0 || !g_type_check_instance_is_a(widget, view) ||
        !whisker_menu(gtk_widget_get_toplevel(widget)) ||
        g_object_get_data(widget, SPACED) != (void *)0)
        return;
    g_object_set_data(widget, SPACED, (void *)1L);
    scale = gtk_widget_get_scale_factor(widget);
    if (scale < 1)
        scale = 1;
    /* no division: the library has no helper for one on 32-bit ARM */
    more = scale == 1 ? 5 : scale == 2 ? 3 : 2;
    g_object_get(widget, "spacing", &spacing, (void *)0);
    g_object_set(widget, "spacing", spacing + more, (void *)0);
}

/* A window that has faded out: hidden. */
static void faded_out(void *window)
{
    g_object_set_data(window, FADING_OUT, (void *)2L);
    gtk_widget_hide(window);
    g_object_set_data(window, FADING_OUT, (void *)0);
}

/* Fades are the compositor's (trixie-fb): it draws them on every frame the
 * screen's viewer shows, where a program changing a window's opacity a step
 * at a time showed a few late pictures. _TRIXIE_DISSOLVE (ms) set on a
 * window has trixie-fb keep a picture of it as it is, take the property
 * away once it has, and draw the picture over everything where the window
 * was, fading away: what the window shows next comes through it, or the
 * screen without it, once it is hidden. The window is kept as it is until
 * then: hidden only then (the Whisker menu as it closes, FADING_OUT 1), or
 * not drawn until then (gdk_window_freeze_updates: the programs of a
 * category picked, which dissolve into those of the next). With no such
 * compositor, or none that answers by DISSOLVE_MOST_MS, it changes at once. */
#define DISSOLVE_MOST_MS 1000
#define DISSOLVING 8

static struct dissolving {
    unsigned long xid; /* 0: free */
    void *window;      /* the GtkWindow, held */
    void *own;         /* its GdkWindow, frozen if FROZEN */
    int frozen, hide;
    unsigned int timer;
} dissolving[DISSOLVING];
static unsigned long dissolve_atom;

/* Whether the compositor fades windows: trixie-fb writes _TRIXIE_FB_FADES on
 * the window that owns its selection. */
static int compositor_fades(void *display)
{
    static unsigned long selection, atom;
    unsigned long owner, type, items, left;
    unsigned char *data = (void *)0;
    int format, fades = 0;

    if (selection == 0) {
        char name[] = "_NET_WM_CM_S0";
        int screen = XDefaultScreen(display);

        if (screen > 0 && screen < 10)
            name[sizeof name - 2] = (char)('0' + screen);
        selection = XInternAtom(display, name, 0);
        atom = XInternAtom(display, "_TRIXIE_FB_FADES", 0);
    }
    owner = XGetSelectionOwner(display, selection);
    if (owner != 0 &&
        XGetWindowProperty(display, owner, atom, 0, 1, 0, XA_CARDINAL, &type, &format, &items,
                           &left, &data) == 0 && data != (void *)0) {
        fades = type == XA_CARDINAL && format == 32 && items == 1 &&
                *(unsigned long *)(void *)data == 1;
        XFree(data);
    }
    return fades;
}

static void dissolved(struct dissolving *d)
{
    void *window = d->window, *own = d->own;
    int frozen = d->frozen, hide = d->hide;

    if (d->timer != 0)
        g_source_remove(d->timer);
    d->xid = 0;
    d->window = d->own = (void *)0;
    d->timer = 0;
    TR("dissolved", frozen, hide);
    if (frozen)
        gdk_window_thaw_updates(own);
    if (hide)
        faded_out(window);
    g_object_unref(window);
}

static int dissolve_waited(void *data)
{
    struct dissolving *d = data;

    d->timer = 0;
    if (d->xid != 0)
        dissolved(d);
    return 0;
}

/* The compositor has its picture: the property is gone. */
static int dissolve_event(void *xevent, void *event, void *data)
{
    const struct x_property_event *property = xevent;
    int i;

    (void)event; (void)data;
    if (property->type == 28 /* PropertyNotify */ && property->atom == dissolve_atom &&
        property->state == 1 /* PropertyDelete */)
        for (i = 0; i < DISSOLVING; i++)
            if (dissolving[i].xid != 0 && dissolving[i].xid == property->window)
                dissolved(&dissolving[i]);
    return 0; /* GDK_FILTER_CONTINUE */
}

/* WINDOW, a GtkWindow on the screen, dissolves into what it shows next, or,
 * with HIDE, is hidden as it fades away. False when it does not: it
 * changes, or is to be hidden, at once. */
static int dissolve_window(void *window, int hide)
{
    void *display = gdk_x11_get_default_xdisplay();
    void *own = window != (void *)0 ? gtk_widget_get_window(window) : (void *)0;
    unsigned long xid, ms = FADE_MS;
    struct dissolving *d = (void *)0;
    static int filtered;
    int i;

    if (own == (void *)0 || !gdk_window_is_visible(own) || !compositor_fades(display))
        return 0;
    xid = gdk_x11_window_get_xid(own);
    for (i = 0; i < DISSOLVING; i++) {
        if (dissolving[i].xid == xid) {
            /* the picture is being taken already */
            dissolving[i].hide |= hide;
            return 1;
        }
        if (dissolving[i].xid == 0 && d == (void *)0)
            d = &dissolving[i];
    }
    if (d == (void *)0)
        return 0;
    if (!filtered) {
        filtered = 1;
        dissolve_atom = XInternAtom(display, "_TRIXIE_DISSOLVE", 0);
        gdk_window_add_filter((void *)0, (void *)dissolve_event, (void *)0);
    }
    d->xid = xid;
    d->window = g_object_ref(window);
    d->own = own;
    d->hide = hide;
    d->frozen = !hide;
    if (d->frozen)
        gdk_window_freeze_updates(own);
    XChangeProperty(display, xid, dissolve_atom, XA_CARDINAL, 32, 0 /* PropModeReplace */,
                    (unsigned char *)&ms, 1);
    XFlush(display);
    d->timer = g_timeout_add(DISSOLVE_MOST_MS, dissolve_waited, d);
    TR("dissolve", xid, hide);
    return 1;
}

/* Whether the Whisker menu is held open: trixie-text-focus writes
 * _TRIXIE_MENU_HOLD (1) on the root window while no program's window is
 * shown, and takes it away before it closes the menu itself. */
static int menu_held(void)
{
    static unsigned long atom;
    void *display = gdk_x11_get_default_xdisplay();
    unsigned long type, items, left;
    unsigned char *data = (void *)0;
    int format, held = 0;

    if (atom == 0)
        atom = XInternAtom(display, "_TRIXIE_MENU_HOLD", 0);
    if (XGetWindowProperty(display, XDefaultRootWindow(display), atom, 0, 1, 0, XA_CARDINAL, &type,
                           &format, &items, &left, &data) == 0 && data != (void *)0) {
        if (type == XA_CARDINAL && format == 32 && items == 1)
            held = *(unsigned long *)(void *)data != 0;
        XFree(data);
    }
    return held;
}

/* A window is hidden (GtkWindow's handler of "hide", in place of GTK's,
 * which it calls): the Whisker menu's, while it is on the screen, fades
 * first, and is hidden when it has faded; hidden again while it fades (the
 * panel's button pressed again), it goes on fading. Any other at once.
 * Held open (menu_held), the menu is not hidden at all: with no program's
 * window on the desktop it never goes, but for a button at its own foot,
 * once what the button started is there (foot_wait). */
static void hide_slowly(void *window)
{
    long fading = (long)g_object_get_data(window, FADING_OUT);

    if (foot_going == 1 && whisker_menu(window)) {
        /* its button's: the menu waits for what the button starts */
        foot_wait(window);
        g_signal_stop_emission_by_name(window, "hide");
        return;
    }
    if (fading == 0 && !foot_going && whisker_menu(window) && menu_held()) {
        TR("menu-held", 0, 0);
        /* nor does the menu's own handler hear of it: it would take the menu
         * for hidden just now, and pass over trixie-text-focus's closing it
         * in the next quarter of a second (a minimized window's icon tapped
         * in the panel came back under the menu) */
        g_signal_stop_emission_by_name(window, "hide");
        return;
    }
    if (whisker_menu(window) && fading != 2) {
        /* hidden again while it fades: it goes on fading */
        if (fading == 1)
            return;
        if (dissolve_window(window, 1)) {
            g_object_set_data(window, FADING_OUT, (void *)1L);
            return;
        }
    }
    g_signal_chain_from_overridden_handler(window);
}

/* The Whisker menu's programs dissolve as a category is picked: the
 * compositor keeps a picture of the window before the menu puts the new ones
 * in, and fades it away over them (dissolve_window). Not while the menu
 * itself fades in or out, as it picks a category then too. */
static void dissolve(void *pane)
{
    if (gtk_widget_get_mapped(pane))
        dissolve_window(gtk_widget_get_toplevel(pane), 0);
}

static int picked(void *hint, unsigned int count, const void *values, void *data)
{
    void *button = g_value_get_object(values);
    void *window, *list, *grid, *children;
    struct list *child;

    (void)hint; (void)count; (void)data;
    if (button == (void *)0 || !gtk_toggle_button_get_active(button))
        return 1;
    window = gtk_widget_get_ancestor(button, gtk_window_get_type());
    if (!whisker_menu(window) || g_object_get_data(window, FADING_OUT) != (void *)0)
        return 1;
    /* the categories' list, in a scrolled window in the grid with the programs */
    for (list = button; list != (void *)0; list = gtk_widget_get_parent(list))
        if (gtk_style_context_has_class(gtk_widget_get_style_context(list), "categories"))
            break;
    list = list != (void *)0 ? gtk_widget_get_ancestor(list, gtk_scrolled_window_get_type()) : (void *)0;
    grid = list != (void *)0 ? gtk_widget_get_parent(list) : (void *)0;
    if (grid == (void *)0 || !g_type_check_instance_is_a(grid, gtk_grid_get_type()))
        return 1;
    children = gtk_container_get_children(grid);
    for (child = children; child != (void *)0; child = child->next) {
        if (g_type_check_instance_is_a(child->data, gtk_stack_get_type())) {
            dissolve(child->data);
        }
    }
    g_list_free(children);
    return 1;
}

/* What a sidebar shows dissolves too, as a place in it is picked: a side
 * pane is a list (a tree view, as Thunar's places, or a list box, as a file
 * dialog's) on the left of a split window (a GtkPaned) narrower than what is
 * on its right, which shows what is picked there. Thunar opens a place as
 * the button is let go, or as Up or Down is; a list box as a row is
 * activated. The hooks see the event before the list does, so the right
 * side is copied as it was. A stack's own sidebar (GtkStackSidebar) has the
 * stack crossfade instead. */
struct key_event {
    int type;
    void *window;
    signed char send_event;
    unsigned int time;
    unsigned int state, keyval;
};
#define BUTTON_RELEASE 7 /* GDK_BUTTON_RELEASE */
#define KEY_RELEASE 9    /* GDK_KEY_RELEASE */
#define CROSSFADE 1      /* GTK_STACK_TRANSITION_TYPE_CROSSFADE */

static void sidebar_picked(void *list)
{
    void *paned = gtk_widget_get_ancestor(list, gtk_paned_get_type());
    void *side = paned != (void *)0 ? gtk_paned_get_child1(paned) : (void *)0;
    void *shown = paned != (void *)0 ? gtk_paned_get_child2(paned) : (void *)0;

    if (side == (void *)0 || shown == (void *)0 ||
        gtk_orientable_get_orientation(paned) != 0 /* horizontal */ ||
        (side != list && !gtk_widget_is_ancestor(list, side)) ||
        !gtk_widget_get_mapped(side) || !gtk_widget_get_mapped(shown) ||
        gtk_widget_get_allocated_width(side) >= gtk_widget_get_allocated_width(shown))
        return;
    dissolve(shown);
}

static void taskbar_released(void *button, const struct button_event *event);

static int sidebar_released(void *hint, unsigned int count, const void *values, void *data)
{
    void *list = g_value_get_object(values);
    const struct gvalue *given = values;
    const void *event = count > 1 ? g_value_get_boxed(&given[1]) : (void *)0;
    unsigned int key;

    (void)hint; (void)data;
    if (list != (void *)0 && event != (void *)0 && *(const int *)event == BUTTON_RELEASE)
        taskbar_released(list, event);
    if (list == (void *)0 || event == (void *)0 ||
        !g_type_check_instance_is_a(list, gtk_tree_view_get_type()))
        return 1;
    if (*(const int *)event == BUTTON_RELEASE) {
        if (((const struct button_event *)event)->button != 1)
            return 1;
    } else if (*(const int *)event == KEY_RELEASE) {
        key = ((const struct key_event *)event)->keyval;
        if (key != 0xff52 && key != 0xff54 && key != 0xff97 && key != 0xff99) /* Up, Down */
            return 1;
    } else {
        return 1;
    }
    sidebar_picked(list);
    return 1;
}

static int row_activated(void *hint, unsigned int count, const void *values, void *data)
{
    void *list = g_value_get_object(values);

    (void)hint; (void)count; (void)data;
    if (list != (void *)0 && g_type_check_instance_is_a(list, gtk_list_box_get_type()))
        sidebar_picked(list);
    return 1;
}

/* Another program's window comes to the front, opens, closes or is
 * minimized: the screen dissolves from what it showed to what it shows then.
 * The panel (xfce4-panel, whose taskbar has libwnck, and which sees every
 * program's windows, GTK or not) puts a picture of the screen over the
 * screen (the cover) before the windows change, lets them change, take
 * their sizes and draw under it, and has the picture fade away (FADE_MS;
 * taken away at once, with no fade, after a change from the taskbar)
 * once the window then in front has drawn and the device has little else to
 * do. So nothing of the change itself is seen: not the window in front for
 * a moment before it dissolves in, nor a window as low as the one that had
 * Android's keyboard growing back, nor the wallpaper under it, which an old
 * tablet (a Fire 7) showed for a second.
 *
 * The cover goes up where the change starts, before the window manager
 * hears of it:
 * - a button of the panel's taskbar is let go (taskbar_released): its
 *   window comes to the front, or, already in front, is minimized, as a
 *   desktop's taskbar does; only while Android's keyboard is open or has
 *   just closed, or for a minimized window: else no window changes size,
 *   and the compositor shows the one that comes to the front as it was;
 * - the title bar's buttons of the window in front are pressed (pressed):
 *   it is closed, minimized or sized; a press that does none of them takes
 *   the cover away again, which nobody saw, as it showed what the screen
 *   showed;
 * - a window is made (made): it is transparent until the taskbar has it
 *   (window_opened), when the cover goes up and it is opaque under it.
 * A window that comes to the front some other way (Alt+Tab) just does.
 *
 * The cover is a window of its own over everything (override-redirect),
 * with an alpha channel, drawn by the X server (XRender) from the picture,
 * a copy of the root window as the compositor painted it; it takes no
 * input (an empty input shape), so what is under it does. */
#define WINDOW_NORMAL 0 /* WNCK_WINDOW_NORMAL */
#define SWITCH_QUIET_US 3000000 /* windows the taskbar finds as the panel starts: not opened */
#define COVER_TICK_MS 16
#define COVER_GAP_US 30000 /* the cover drawn again this long after the last time at the earliest: the X server blends the whole screen each time */
#define COVER_GAP_MOST_US 150000 /* and this long at the latest, however slow the X server is */
#ifndef COVER_REST
#define COVER_REST 6 /* a step of the dissolve takes this many times what the X server takes to draw the cover: the compositor draws the screen then, and the screen's viewer is sent it and draws it */
#endif
#ifndef COVER_SLOW_US
#define COVER_SLOW_US 90000 /* a device that takes longer than this to show the screen once the cover is drawn again shows a dissolve as a few pictures, each late: it is shown the windows changed at once instead */
#endif
#define BELOW_ROWS 4 /* the row of the window in front, this far above its foot, that fills the cover where the keyboard was */
#define SHOWN_LATE_US 15000 /* the compositor has put what the X server drew on the screen this long after */
#define SHOWN_MOST_US 400000 /* a step of the dissolve has been shown this long after it was drawn, or nothing tells */
#ifndef COVER_STEPS
#define COVER_STEPS 3 /* the dissolve is made longer, when the X server is slow, for this many steps of it to be seen */
#endif
#define WAIT_MOST_US 700000 /* the change the cover went up for has happened by now, or does not */
#define PRESS_MOST_US 450000 /* a press on the title bar's buttons has closed, minimized or sized the window this long after it was let go, or did nothing */
#define SETTLED_US 60000 /* the window then in front has settled once it draws nothing for this long */
#define REDRAWN_MOST_US 500000 /* one given another size has drawn itself at it by now */
#define GROWS_MOST_US 900000 /* a window low above the room of a keyboard that has closed has its height back by now */
#define KEPT_US 350000 /* the keyboard's room still kept this long after a switch: the window stays that low */
#define CALM_MOST_US 250000 /* the device is waited for this long to have little else to do */
#define CALM_PERCENT 45 /* of its processors busy at most: fewer of the dissolve's frames are lost */
#define FIT_MOST_US 1100000 /* with Android's keyboard open, trixie-text-focus has fitted the window then in front above it by now, or the keyboard has closed */
#define FITTED_US 120000 /* and the window manager has given the windows their sizes this long after */
#define COVER_MOST_US 2200000 /* the cover fades by now whatever happens */
#define MADE 16 /* windows made, not open yet, kept track of */
#define MADE_MOST_US 1500000 /* one not open by now is made opaque again */


enum { COVER_NONE, COVER_WAIT, COVER_SETTLE, COVER_FADE };
enum { FOR_SWITCH, FOR_LEAVE, FOR_PRESS };

static struct {
    void *(*active)(void *screen);
    unsigned long (*xid)(void *window);
    int (*type)(void *window);
    int (*skips)(void *window);
    int (*minimized)(void *window);
    void *(*windows)(void *screen);
    const char *(*name)(void *window);
    int (*tall)(void *window);
    void (*geometry)(void *window, int *x, int *y, int *width, int *height);
    void (*inside)(void *window, int *x, int *y, int *width, int *height);
    int (*screen_height)(void *screen);
    void *screen;
    unsigned long atom;
    long long since;
    long long cost; /* what the cover last took the X server to draw */
    /* trixie-fb, which hands the screen's picture to the app's own client,
     * writes this on the root window when the client has shown a picture
     * of half the screen or more: how long that took, in ms. */
    unsigned long shown_atom;
    long long shown_at; /* when it last did */
    long long asked; /* the cover began to be drawn again, or taken down, then: not shown yet */
    long long drawn; /* and the X server had done it then */
    int partly; /* a picture taken between the two has been shown */
    long long cycle; /* from that to its being shown, of late */
    long long told; /* as last written on the root window (_TRIXIE_FB_CYCLE) */
    unsigned long cycle_atom, up_atom;
    /* trixie-text-focus has the first on the root window while Android's
     * keyboard is open, and writes the second when it has fitted the
     * window in front above it */
    unsigned long room_atom, fit_atom;
    /* a window that has drawn nothing yet has it, until it has */
    unsigned long undrawn_atom;
    int keyboard;
    long long closed; /* when Android's keyboard last closed */
    /* XDamage */
    int damage_base;
    unsigned long (*damage_create)(void *display, unsigned long drawable, int level);
    void (*damage_destroy)(void *display, unsigned long damage);
    void (*damage_subtract)(void *display, unsigned long damage, unsigned long repair,
                            unsigned long parts);
    unsigned long damage;
    /* XRender */
    void *(*visual_format)(void *display, void *visual);
    void *(*standard_format)(void *display, int format);
    unsigned long (*picture)(void *display, unsigned long drawable, void *format,
                             unsigned long mask, void *attributes);
    void (*free_picture)(void *display, unsigned long picture);
    void (*fill)(void *display, int op, unsigned long picture, void *color, int x, int y,
                 unsigned int width, unsigned int height);
    void (*composite)(void *display, int op, unsigned long source, unsigned long mask,
                      unsigned long target, int sx, int sy, int mx, int my, int x, int y,
                      unsigned int width, unsigned int height);
    /* XShape */
    void (*shape)(void *display, unsigned long window, int kind, int x, int y, void *rectangles,
                  int count, int op, int ordering);
    /* XInput 2 */
    int input;
    /* the windows made, transparent until they open */
    unsigned long made[MADE];
    long long made_at[MADE];
    unsigned int made_timer;
} wnck;

static struct {
    int phase, kind;
    unsigned long window, pixmap, source, buffer, drawn_on, mask, colormap;
    void *gc;
    unsigned long awaited; /* the window the cover is up for */
    unsigned long front;   /* the window whose drawing is waited for */
    int width, height;
    int short_of;          /* it is maximized, and ends far above the screen's foot */
    long long up, released, ready, drawn, moved, calm, faded, painted, gap, fitted, fit_from, configured;
    int steps, step; /* of the dissolve: 1 step is none */
    int taskbar; /* the change is the taskbar's: no dissolve, the windows change at once */
    unsigned int length; /* of the dissolve, in microseconds */
    int paced; /* each step waits for the one before to be shown */
    int hurried; /* no dissolve, or no more of it: the keyboard opens */
    int composited; /* the compositor fades it (trixie-fb, _TRIXIE_FADE) */
    int again; /* how many times the picture has been drawn again since the cover went up */
    int fits; /* the keyboard is open: the window in front is fitted above it yet */
    unsigned long busy, all; /* /proc/stat when last read */
    int percent;
    unsigned int timer;
} cover;

/* XDamageNotifyEvent */
struct damage_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long drawable, damage;
};

/* XCreateWindowEvent */
struct create_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long parent, window;
    int x, y, width, height, border, override_redirect;
};

/* XGenericEventCookie */
struct cookie_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    int extension, evtype;
    unsigned int cookie;
    void *data;
};

/* XSetWindowAttributes */
struct window_attributes {
    unsigned long background_pixmap, background_pixel, border_pixmap, border_pixel;
    int bit_gravity, win_gravity, backing_store;
    unsigned long backing_planes, backing_pixel;
    int save_under;
    long event_mask, do_not_propagate_mask;
    int override_redirect;
    unsigned long colormap, cursor;
};

/* XWindowAttributes */
struct root_attributes {
    int x, y, width, height, border_width, depth;
    void *visual;
    unsigned long root;
    int class, bit_gravity, win_gravity, backing_store;
    unsigned long backing_planes, backing_pixel;
    int save_under;
    unsigned long colormap;
    int map_installed, map_state;
    long all_event_masks, your_event_mask, do_not_propagate_mask;
    int override_redirect;
    void *screen;
};

/* XRenderPictureAttributes */
struct picture_attributes {
    int repeat;
    unsigned long alpha_map;
    int alpha_x_origin, alpha_y_origin, clip_x_origin, clip_y_origin;
    unsigned long clip_mask;
    int graphics_exposures, subwindow_mode, poly_edge, poly_mode;
    unsigned long dither;
    int component_alpha;
};

/* XRenderColor */
struct render_color {
    unsigned short red, green, blue, alpha;
};

/* XIEventMask */
struct input_mask {
    int device, length;
    unsigned char *mask;
};

#define CREATE_NOTIFY 16
#define GENERIC_EVENT 35
#define RAW_PRESS 15   /* XI_RawButtonPress */
#define RAW_RELEASE 16 /* XI_RawButtonRelease */
#define SRC 1          /* PictOpSrc */
#define OVER 3         /* PictOpOver */

static unsigned long frame_of(void *display, unsigned long window)
{
    unsigned long root, parent, *children;
    unsigned int count;

    while (XQueryTree(display, window, &root, &parent, &children, &count)) {
        if (children != (void *)0)
            XFree(children);
        if (parent == root || parent == 0)
            return window;
        window = parent;
    }
    return 0;
}

static void opacity(unsigned long xid, unsigned long thousandths)
{
    void *display = gdk_x11_get_default_xdisplay();
    unsigned long value = 0xffffffffUL / 1000 * thousandths;

    TR("opacity", xid, thousandths);
    if (thousandths >= 1000)
        XDeleteProperty(display, xid, wnck.atom);
    else
        XChangeProperty(display, xid, wnck.atom, XA_CARDINAL, 32, 0 /* replace */, &value, 1);
    XFlush(display);
}

static void unwatch_drawing(void)
{
    if (wnck.damage != 0) {
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        wnck.damage_destroy(gdk_x11_get_default_xdisplay(), wnck.damage);
        gdk_x11_display_error_trap_pop(gdk_display_get_default());
    }
    wnck.damage = 0;
}

/* What WINDOW (0: none) draws from now on is seen (drawn). */
static void watch_drawing(unsigned long window)
{
    void *display = gdk_x11_get_default_xdisplay();

    unwatch_drawing();
    if (window == 0 || wnck.damage_create == (void *)0)
        return;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    wnck.damage = wnck.damage_create(display, frame_of(display, window),
                                     3 /* XDamageReportNonEmpty */);
    if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0)
        wnck.damage = 0;
}

/* How much of the device's processors was busy of late, in percent, from
 * /proc/stat's first line ("cpu" and the time in user, nice, system, idle,
 * iowait, irq, softirq...): over the time since it was last worked out,
 * once that is long enough to tell. FROM_NOW: counted from now on, and all
 * of them taken as busy till then. */
static int busy(int from_now)
{
    char *text = (void *)0, *at;
    unsigned long all = 0, idle = 0, working;
    int n = 0;

    if (!g_file_get_contents("/proc/stat", &text, (void *)0, (void *)0) || text == (void *)0)
        return 0;
    for (at = text; *at != '\0' && *at != '\n' && n < 8; ) {
        unsigned long field = 0;

        if (*at < '0' || *at > '9') {
            at++;
            continue;
        }
        while (*at >= '0' && *at <= '9')
            field = field * 10 + (unsigned long)(*at++ - '0');
        all += field;
        if (n == 3 || n == 4) /* idle, and waiting for a disk */
            idle += field;
        n++;
    }
    g_free(text);
    working = all - idle;
    if (all - cover.all >= 20) { /* some hundredths of a second counted, on every processor */
        unsigned long part = (working - cover.busy) * 100, whole = all - cover.all;

        /* no division: 32-bit ARM has it in a library this does not link */
        for (cover.percent = 0; part >= whole && cover.percent < 100; cover.percent++)
            part -= whole;
        from_now = 1;
    } else if (from_now) {
        cover.percent = 100;
    }
    if (from_now) {
        cover.busy = working;
        cover.all = all;
    }
    return cover.percent;
}

/* The cover drawn at THOUSANDTHS of its picture: in a pixmap, cleared and
 * the picture put over it through that much of a mask, which the X server
 * has fast code for on ARM too (the same done at once, the picture "in" the
 * mask, took it 130 ms of a Fire 7's processor a time); then copied to the
 * window, whole, so that the compositor never shows it half done. */
static void cover_paint(unsigned long thousandths)
{
    void *display = gdk_x11_get_default_xdisplay();
    struct render_color color = { 0, 0, 0, 0 };
    long long began = g_get_monotonic_time(), took;

    wnck.fill(display, SRC, cover.drawn_on, &color, 0, 0, (unsigned int)cover.width,
              (unsigned int)cover.height);
    color.alpha = (unsigned short)(0xffffUL * thousandths / 1000);
    wnck.fill(display, SRC, cover.mask, &color, 0, 0, 1, 1);
    wnck.composite(display, OVER, cover.source, cover.mask, cover.drawn_on, 0, 0, 0, 0, 0, 0,
                   (unsigned int)cover.width, (unsigned int)cover.height);
    XCopyArea(display, cover.buffer, cover.window, cover.gc, 0, 0, (unsigned int)cover.width,
              (unsigned int)cover.height, 0, 0);
    XSync(display, 0);
    /* what it takes when the X server has nothing else to do: the least of
     * late, more only slowly */
    took = g_get_monotonic_time() - began;
    wnck.cost = took < wnck.cost || wnck.cost == 0 ? took : wnck.cost + (took - wnck.cost) / 8;
    wnck.asked = began;
    wnck.drawn = began + took + SHOWN_LATE_US;
    wnck.partly = 0;
    TR("paint", wnck.cost, thousandths);
}

static void cover_down(void)
{
    void *display = gdk_x11_get_default_xdisplay();

    TR("down", cover.window, cover.phase);
    unwatch_drawing();
    if (cover.window != 0) {
        wnck.free_picture(display, cover.source);
        wnck.free_picture(display, cover.drawn_on);
        wnck.free_picture(display, cover.mask);
        XFreeGC(display, cover.gc);
        XDestroyWindow(display, cover.window);
        XFreePixmap(display, cover.pixmap);
        XFreePixmap(display, cover.buffer);
        XFreeColormap(display, cover.colormap);
        XSync(display, 0);
        /* how long the screen takes to be shown is learnt from this too,
         * where there is no dissolve */
        wnck.asked = wnck.drawn = g_get_monotonic_time();
        wnck.partly = 1;
    }
    cover.window = 0;
    cover.phase = COVER_NONE;
}

/* The change the cover went up for has happened: WINDOW (0: none, or not
 * known yet) is in front then, and is waited for to have drawn. */
static void cover_ready(void *window)
{
    long long now = g_get_monotonic_time();

    cover.phase = COVER_SETTLE;
    cover.ready = cover.drawn = cover.calm = now;
    cover.moved = 0;
    cover.short_of = 0;
    cover.front = 0;
    cover.fitted = 0;
    cover.hurried = 0;
    cover.fits = wnck.keyboard;
    cover.fit_from = now;
    if (window != (void *)0 && wnck.type(window) == WINDOW_NORMAL && !wnck.minimized(window)) {
        cover.front = wnck.xid(window);
        if (wnck.tall(window)) {
            int x, y, width, height, screen = wnck.screen_height(wnck.screen);

            /* As low as the window that had Android's keyboard: the window
             * manager keeps every maximized window above the room
             * trixie-text-focus keeps for the keyboard, and gives them
             * their height back once the keyboard has closed, as it does
             * when the focus leaves the text. Far above the screen's foot,
             * where a panel there would end it. */
            wnck.geometry(window, &x, &y, &width, &height);
            cover.short_of = y + height < screen - screen / 8;
        }
    }
    watch_drawing(cover.front);
    TR("ready", cover.front, cover.short_of);
}

static int cover_tick(void *data)
{
    long long now = g_get_monotonic_time();

    (void)data;
    if (cover.phase == COVER_NONE) {
        cover.timer = 0;
        return 0;
    }
    /* The picture once more, twice: the compositor shows a window from the
     * first time it is drawn on after it has heard of it, which the first
     * time, in the same breath as the window was shown, is not. */
    if (cover.again < 2 && cover.phase != COVER_FADE) {
        cover.again++;
        XCopyArea(gdk_x11_get_default_xdisplay(), cover.pixmap, cover.window, cover.gc, 0, 0,
                  (unsigned int)cover.width, (unsigned int)cover.height, 0, 0);
        XFlush(gdk_x11_get_default_xdisplay());
        TR("again", cover.again, 0);
    }
    if (cover.phase == COVER_WAIT) {
        /* A press that did nothing, or a change that never came: away, as
         * unseen as it came. */
        if ((cover.kind == FOR_PRESS && cover.released != 0 &&
             now - cover.released > PRESS_MOST_US) ||
            now - cover.up > WAIT_MOST_US + (cover.kind == FOR_PRESS ? WAIT_MOST_US : 0)) {
            cover_down();
            cover.timer = 0;
            return 0;
        }
        return 1;
    }
    if (cover.phase == COVER_SETTLE) {
        int waits = 0;

        if (cover.front != 0) {
            /* still drawing */
            waits = now - cover.drawn < SETTLED_US;
            /* given another size: not drawn at it yet */
            if (cover.moved != 0 && cover.drawn <= cover.moved &&
                now - cover.moved < REDRAWN_MOST_US)
                waits = 1;
            /* low, and may yet get the keyboard's room back */
            if (cover.short_of && cover.moved == 0 && now - cover.ready < KEPT_US)
                waits = 1;
            /* low, and gets it back: the keyboard has closed. The window
             * manager, busy, may not have given it its height by KEPT_US,
             * and the panel, kept waiting, not have heard of it. */
            if (cover.short_of && cover.moved == 0 && wnck.closed > cover.up - GROWS_MOST_US &&
                now - (wnck.closed > cover.ready ? wnck.closed : cover.ready) < GROWS_MOST_US)
                waits = 1;
        }
        /* the keyboard is open: the windows get other sizes yet */
        if (cover.fits && (cover.fitted == 0 ? now - cover.fit_from < FIT_MOST_US
                                             : now - cover.fitted < FITTED_US))
            waits = 1;
        if (!waits) {
            /* a dissolve whose steps wait for each other loses none to a
             * busy device */
            if (wnck.shown_at > cover.up || busy(0) <= CALM_PERCENT ||
                now - cover.calm > CALM_MOST_US)
                waits = 0;
            else
                waits = 1;
        } else {
            cover.calm = now;
            busy(0);
        }
        if (waits && now - cover.up < COVER_MOST_US)
            return 1;
        TR("fade", cover.front, cover.percent);
        cover.phase = COVER_FADE;
        /* The dissolve is FADE_MS long (cover.length), by the
         * clock, in as many steps as the screen's viewer shows in that
         * time: each is drawn as opaque as the time left says, so a step
         * that takes long to show makes the next a larger one, not the
         * dissolve longer. With the app's own client each step waits for
         * the one before to be on the screen (the client says so, through
         * trixie-fb), and a device that takes too long over one
         * (COVER_SLOW_US) has no dissolve: the windows change at once. Nor
         * has a change from the taskbar, between the programs in the panel.
         * Another viewer is given COVER_REST times what the X server takes
         * to draw the cover for each. */
        cover.paced = wnck.shown_at > cover.up;
        cover.gap = cover.paced ? wnck.cycle : COVER_REST * wnck.cost;
        if (cover.gap < COVER_GAP_US)
            cover.gap = COVER_GAP_US;
        if (cover.gap > COVER_GAP_MOST_US)
            cover.gap = COVER_GAP_MOST_US;
        cover.steps = cover.taskbar || (cover.paced && wnck.cycle > COVER_SLOW_US) ? 1 : 2;
        cover.length = FADE_MS * 1000U;
        cover.faded = now;
        if (cover.paced)
            cover.gap = COVER_GAP_US;
        cover.step = 0;
        cover.painted = 0;
        wnck.asked = 0;
        unwatch_drawing();
        /* The compositor fades the cover itself, on every frame the
         * screen's viewer shows: it is told how long, and that the cover is
         * to be clear. */
        cover.composited = 0;
        if (!cover.hurried && cover.steps > 1 &&
            compositor_fades(gdk_x11_get_default_xdisplay())) {
            void *display = gdk_x11_get_default_xdisplay();
            unsigned long ms = FADE_MS, clear = 0;

            XChangeProperty(display, cover.window, XInternAtom(display, "_TRIXIE_FADE", 0),
                            XA_CARDINAL, 32, 0, (unsigned char *)&ms, 1);
            XChangeProperty(display, cover.window,
                            XInternAtom(display, "_NET_WM_WINDOW_OPACITY", 0), XA_CARDINAL, 32,
                            0, (unsigned char *)&clear, 1);
            XFlush(display);
            cover.composited = 1;
        }
    }
    if (cover.composited) {
        if (!cover.hurried && now - cover.faded < (long long)cover.length)
            return 1;
        cover_down();
        cover.timer = 0;
        return 0;
    }
    {
        /* 32 bits of it, and no 64-bit division: this is linked with nothing */
        unsigned int since = (unsigned int)(now - cover.faded), ahead;

        if (!cover.hurried && cover.steps > 1 && since < cover.length &&
            (now - cover.painted < cover.gap ||
             (cover.paced && wnck.asked != 0 &&
              now - cover.painted < (wnck.partly ? SHOWN_MOST_US / 4 : SHOWN_MOST_US))))
            return 1;
        /* what is drawn now is seen a step from now */
        ahead = since + (unsigned int)cover.gap;
        if (cover.hurried || cover.steps <= 1 || ahead >= cover.length) {
            cover_down();
            cover.timer = 0;
            return 0;
        }
        cover.step++;
        cover.painted = now;
        cover_paint((unsigned long)(1000.0 * (1.0 - (double)ahead / (double)cover.length)));
    }
    return 1;
}

/* With Android's keyboard open, the window in front ends above it, and the
 * desktop's own picture is under the keyboard: seen in the cover as soon
 * as the keyboard goes, which it does before the windows have their sizes
 * back. The cover's picture has the window's last rows there instead, as
 * if the window went on to the screen's foot. */
static void below_window(void *display)
{
    void *window = wnck.screen != (void *)0 ? wnck.active(wnck.screen) : (void *)0;
    int x, y, width, height, foot, rows;

    if (!wnck.keyboard || window == (void *)0 || wnck.type(window) != WINDOW_NORMAL)
        return;
    /* one across the screen: maximized, or fitted to it as Chromium is */
    wnck.geometry(window, &x, &y, &width, &height);
    foot = y + height;
    if (x > 0 || x + width < cover.width || foot < BELOW_ROWS + 1 || foot >= cover.height ||
        cover.height - foot > cover.height / 2)
        return;
    /* a few rows up: above the window's border */
    XCopyArea(display, cover.pixmap, cover.pixmap, cover.gc, 0, foot - BELOW_ROWS,
              (unsigned int)cover.width, 1, 0, foot);
    for (rows = 1; foot + rows < cover.height; rows *= 2)
        XCopyArea(display, cover.pixmap, cover.pixmap, cover.gc, 0, foot, (unsigned int)cover.width,
                  (unsigned int)(foot + 2 * rows <= cover.height ? rows : cover.height - foot - rows),
                  0, foot + rows);
}

/* What to copy for the screen as it is: the pixmap trixie-fb draws the
 * windows into, where it is the compositor, which is ahead of the screen
 * while the app shows that pixmap; or else the root window. trixie-fb has
 * the pixmap's number on the window that owns the compositor's selection. */
static unsigned long screen_drawable(void *display, int screen)
{
    static unsigned long selection, atom;
    unsigned long owner, type, items, left, pixmap = 0;
    unsigned char *data = (void *)0;
    char name[] = "_NET_WM_CM_S0";
    int format;

    if (selection == 0) {
        if (screen > 0 && screen < 10)
            name[sizeof name - 2] = (char)('0' + screen);
        selection = XInternAtom(display, name, 0);
        atom = XInternAtom(display, "_TRIXIE_FB_PICTURE", 0);
    }
    owner = XGetSelectionOwner(display, selection);
    if (owner != 0 &&
        XGetWindowProperty(display, owner, atom, 0, 1, 0, XA_CARDINAL, &type, &format, &items,
                           &left, &data) == 0 && data != (void *)0) {
        if (type == XA_CARDINAL && format == 32 && items == 1)
            pixmap = *(unsigned long *)(void *)data;
        XFree(data);
    }
    return pixmap != 0 ? pixmap : XDefaultRootWindow(display);
}

/* The picture of the screen put over it, for a change of KIND that AWAITED
 * (a window's number) is part of. With a cover up already, the change it
 * waits for is this one from now on: what it shows is still what was there
 * before the windows changed. */
static void cover_up(int kind, unsigned long awaited)
{
    void *display = gdk_x11_get_default_xdisplay();
    void *visual;
    struct window_attributes attributes;
    struct picture_attributes repeat, shown;
    unsigned long root = XDefaultRootWindow(display), dot, screen_picture, said;
    int screen = XDefaultScreen(display);

    if (wnck.composite == (void *)0 || wnck.shape == (void *)0 ||
        g_get_monotonic_time() - wnck.since < SWITCH_QUIET_US)
        return;
    cover.kind = kind;
    cover.taskbar = 0;
    cover.awaited = awaited;
    cover.released = 0;
    cover.up = g_get_monotonic_time();
    busy(1);
    if (cover.phase == COVER_FADE || cover.window == 0) {
        visual = gdk_screen_get_rgba_visual(gdk_screen_get_default());
        if (visual == (void *)0)
            return;
        if (cover.window != 0)
            cover_down();
        visual = gdk_x11_visual_get_xvisual(visual);
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        cover.width = XDisplayWidth(display, screen);
        cover.height = XDisplayHeight(display, screen);
        /* The screen as the compositor painted it, with an alpha channel
         * (all of it opaque), as the cover's window has. */
        shown.subwindow_mode = 1; /* IncludeInferiors */
        screen_picture = wnck.picture(display, screen_drawable(display, screen),
                                      wnck.visual_format(display, XDefaultVisual(display, screen)),
                                      1UL << 8 /* CPSubwindowMode */, &shown);
        cover.pixmap = XCreatePixmap(display, root, (unsigned int)cover.width,
                                     (unsigned int)cover.height, 32);
        cover.source = wnck.picture(display, cover.pixmap,
                                    wnck.standard_format(display, 0 /* PictStandardARGB32 */),
                                    0, (void *)0);
        wnck.composite(display, SRC, screen_picture, 0, cover.source, 0, 0, 0, 0, 0, 0,
                       (unsigned int)cover.width, (unsigned int)cover.height);
        wnck.free_picture(display, screen_picture);
        cover.gc = XCreateGC(display, cover.pixmap, 0, (void *)0);
        below_window(display);
        cover.buffer = XCreatePixmap(display, root, (unsigned int)cover.width,
                                     (unsigned int)cover.height, 32);
        cover.drawn_on = wnck.picture(display, cover.buffer,
                                      wnck.standard_format(display, 0), 0, (void *)0);
        cover.colormap = XCreateColormap(display, root, visual, 0 /* AllocNone */);
        attributes.background_pixel = 0;
        attributes.border_pixel = 0;
        attributes.override_redirect = 1;
        attributes.colormap = cover.colormap;
        cover.window = XCreateWindow(display, root, 0, 0, (unsigned int)cover.width,
                                     (unsigned int)cover.height, 0, 32, 1 /* InputOutput */,
                                     visual,
                                     (1UL << 1) | (1UL << 3) | (1UL << 9) | (1UL << 13),
                                     &attributes);
        /* no input: the windows under it get it */
        wnck.shape(display, cover.window, 2 /* ShapeInput */, 0, 0, (void *)0, 0,
                   0 /* ShapeSet */, 0);
        dot = XCreatePixmap(display, root, 1, 1, 8);
        repeat.repeat = 1;
        cover.mask = wnck.picture(display, dot, wnck.standard_format(display, 2 /* PictStandardA8 */),
                                  1 /* CPRepeat */, &repeat);
        XFreePixmap(display, dot);
        XMapRaised(display, cover.window);
        /* the picture as it is: what the screen shows */
        XCopyArea(display, cover.pixmap, cover.window, cover.gc, 0, 0,
                  (unsigned int)cover.width, (unsigned int)cover.height, 0, 0);
        if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0) {
            cover_down();
            return;
        }
        cover.painted = g_get_monotonic_time();
        cover.again = 0;
        /* for trixie-text-focus, which closes Android's keyboard once
         * the cover shows: when, in microseconds, their low 32 bits */
        said = (unsigned long)cover.up & 0xffffffffUL;
        XChangeProperty(display, root, wnck.up_atom, XA_CARDINAL, 32, 0, &said, 1);
    }
    cover.phase = COVER_WAIT;
    TR("up", cover.window, kind);
    if (cover.timer == 0)
        cover.timer = g_timeout_add(COVER_TICK_MS, cover_tick, (void *)0);
}

/* The window in front, if it is a program's own on the taskbar. */
static void *front_window(void)
{
    void *window = wnck.active(wnck.screen);

    if (window == (void *)0 || wnck.type(window) != WINDOW_NORMAL || wnck.skips(window))
        return (void *)0;
    return window;
}

static void window_moved(void *window, void *data)
{
    unsigned long xid = wnck.xid(window);

    (void)data;
    TR("moved", xid, cover.phase);
    /* libwnck tells of it later than the X server did: by then the window
     * may have drawn at its new size */
    if (cover.phase == COVER_SETTLE && xid == cover.front)
        cover.moved = cover.configured > cover.ready ? cover.configured : g_get_monotonic_time();
    else if (cover.phase == COVER_WAIT && cover.kind == FOR_PRESS && xid == cover.awaited)
        cover_ready(window); /* sized by its title bar's button */
}

static void state_changed(void *window, int changed, int state, void *data)
{
    (void)changed; (void)state; (void)data;
    TR("state", wnck.xid(window), state);
    if (cover.phase == COVER_WAIT && cover.kind != FOR_SWITCH &&
        wnck.xid(window) == cover.awaited && wnck.minimized(window))
        cover_ready(front_window());
}

/* A window's size and state are followed from when it is first seen. */
static void follow(void *window)
{
    if (g_object_get_data(window, FOLLOWED) != (void *)0)
        return;
    g_object_set_data(window, FOLLOWED, window);
    g_signal_connect_data(window, "geometry-changed", (void *)window_moved,
                          (void *)0, (void *)0, 0);
    g_signal_connect_data(window, "state-changed", (void *)state_changed,
                          (void *)0, (void *)0, 0);
}

static void switched(void *screen, void *before, void *data)
{
    void *now = front_window();

    (void)screen; (void)before; (void)data;
    TR("switched", now != (void *)0 ? wnck.xid(now) : 0, cover.phase);
    if (now == (void *)0)
        return;
    follow(now);
    if (cover.phase == COVER_WAIT && cover.kind == FOR_SWITCH && wnck.xid(now) == cover.awaited)
        cover_ready(now);
    else if (cover.phase == COVER_SETTLE && cover.front == 0)
        cover_ready(now); /* the one in front once another closed or was minimized */
}

static void window_closed(void *screen, void *window, void *data)
{
    (void)screen; (void)data;
    TR("closed", wnck.xid(window), cover.phase);
    if (cover.phase == COVER_WAIT && cover.kind != FOR_SWITCH &&
        wnck.xid(window) == cover.awaited)
        cover_ready((void *)0);
    else if (cover.phase == COVER_SETTLE && wnck.xid(window) == cover.front)
        cover_ready((void *)0);
}

/* The windows made and not open by MADE_MOST_US are opaque again: not
 * windows the taskbar gets. */
static int undrawn(unsigned long window);

static int made_late(void *data)
{
    long long now = g_get_monotonic_time();
    struct x_window_attributes attributes;
    int n, left = 0;

    (void)data;
    for (n = 0; n < MADE; n++) {
        if (wnck.made[n] == 0)
            continue;
        if (now - wnck.made_at[n] < MADE_MOST_US) {
            left++;
            continue;
        }
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        if (!XGetWindowAttributes(gdk_x11_get_default_xdisplay(), wnck.made[n], &attributes)) {
            gdk_x11_display_error_trap_pop(gdk_display_get_default());
            wnck.made[n] = 0; /* gone */
            continue;
        }
        if (attributes.map_state != 2 /* IsViewable */ || undrawn(wnck.made[n])) {
            /* not seen yet, or seen with nothing drawn: shown as it opens,
             * or once it has drawn (window_opened, x_event) */
            gdk_x11_display_error_trap_pop(gdk_display_get_default());
            continue;
        }
        opacity(wnck.made[n], 1000);
        gdk_x11_display_error_trap_pop(gdk_display_get_default());
        wnck.made[n] = 0;
    }
    if (left == 0)
        wnck.made_timer = 0;
    return left != 0;
}

/* Whether WINDOW was made transparent as it was made; no longer kept
 * track of. */
static int was_made(unsigned long window)
{
    int n;

    for (n = 0; n < MADE; n++)
        if (wnck.made[n] == window) {
            wnck.made[n] = 0;
            return 1;
        }
    return 0;
}

/* A program that is starting has a button of its own in the taskbar before
 * it has a window: its icon, dimmed, under a ring that turns, right of the
 * taskbar's buttons, where the program's button then comes. So a tap on a
 * slow device is seen to have been taken at once.
 *
 * trixie-text-focus, which hears of each start (Starting), has the icons
 * of the programs now starting on the root window (_TRIXIE_STARTING: names
 * or files, a line each), and takes each away as its window comes. The
 * button here goes as the taskbar has one more button of its own, in the
 * same drawing of the panel: the window may come well before that one, and
 * the place would be empty meanwhile. The taskbar itself knows windows only, so this draws over the panel's window
 * after the panel has drawn itself. The panel is as wide as what is in it:
 * the taskbar asks for the buttons' room while there are any. */
#define STARTING 4 /* programs starting at once, shown */
#define STARTING_NAME 256
#define TURN_MS 100 /* the ring turns a TURN_STEPS-th of a circle this often */
#define TURN_STEPS 12
#define STARTING_MOST_US 30000000 /* no button stays longer than this */
#define STARTING_LEFT_US 2000000 /* nor this, with no button of the taskbar's after the start is over */
#define PI 3.14159265358979323846
#define FORCE_SIZE 16 /* GTK_ICON_LOOKUP_FORCE_SIZE */
#define CONNECT_AFTER 1 /* G_CONNECT_AFTER */
#define ROUND 1 /* CAIRO_LINE_CAP_ROUND */

static struct {
    unsigned long atom;
    void *taskbar, *panel; /* XfceTasklist, and the window it is in */
    struct {
        char *name;
        void *icon; /* GdkPixbuf, or none */
        long long until; /* on the monotonic clock: it goes then at the latest */
        int over;   /* no longer in _TRIXIE_STARTING: waits for its button */
    } list[STARTING];
    int count, turn;
    int buttons; /* the taskbar's own, as last looked */
    int came;    /* of those, new ones whose start is still in _TRIXIE_STARTING */
    int right;   /* where the last of them ends, in the taskbar */
    int changed; /* the taskbar's room is to be set again */
    unsigned int timer;
    struct rectangle drawn; /* in the panel's window */
} starting;

static void starting_drop(int n)
{
    if (starting.list[n].icon != (void *)0)
        g_object_unref(starting.list[n].icon);
    g_free(starting.list[n].name);
    for (starting.count--; n < starting.count; n++)
        starting.list[n] = starting.list[n + 1];
    if (starting.came > starting.count)
        starting.came = starting.count;
    starting.changed = 1;
}

/* The taskbar has COUNT buttons. Each new one takes the place of a start:
 * one that is over, or else the first, until _TRIXIE_STARTING says which. */
static void starting_buttons(int count)
{
    int n;

    for (; starting.buttons < count; starting.buttons++) {
        for (n = 0; n < starting.count && !starting.list[n].over; n++)
            ;
        if (n < starting.count)
            starting_drop(n);
        else if (starting.came < starting.count) {
            starting.came++;
            starting.changed = 1;
        }
    }
    starting.buttons = count;
}

/* The room for the buttons, in the panel's window: right of the taskbar's
 * last button, each as wide as the panel is high. */
static int starting_room(struct rectangle *room)
{
    struct list *buttons, *button;
    struct rectangle at;
    int right = 0, count = 0, x, y;

    if (starting.taskbar == (void *)0 || starting.panel == (void *)0 ||
        !gtk_widget_get_mapped(starting.taskbar) ||
        !gtk_widget_translate_coordinates(starting.taskbar, starting.panel, 0, 0, &x, &y))
        return 0;
    room->height = gtk_widget_get_allocated_height(starting.taskbar);
    if (room->height <= 1) /* none yet, with no window open */
        room->height = gtk_widget_get_allocated_height(starting.panel);
    buttons = gtk_container_get_children(starting.taskbar);
    for (button = buttons; button != (void *)0; button = button->next) {
        int left, top;

        if (!gtk_widget_get_mapped(button->data) ||
            !gtk_widget_translate_coordinates(button->data, starting.taskbar, 0, 0, &left, &top))
            continue;
        count++;
        gtk_widget_get_allocation(button->data, &at);
        if (left + at.width > right)
            right = left + at.width;
    }
    g_list_free(buttons);
    starting_buttons(count);
    if (right != starting.right) {
        starting.right = right;
        starting.changed = 1;
    }
    room->x = x + right;
    room->y = y;
    room->width = room->height * (starting.count - starting.came);
    return room->height > 8;
}

/* What was drawn, and what is to be, drawn again. */
static void starting_redraw(void)
{
    struct rectangle room;

    if (starting.panel == (void *)0)
        return;
    if (starting.drawn.width > 0)
        gtk_widget_queue_draw_area(starting.panel, starting.drawn.x, starting.drawn.y,
                                   starting.drawn.width, starting.drawn.height);
    if (starting.count > 0 && starting_room(&room))
        gtk_widget_queue_draw_area(starting.panel, room.x, room.y, room.width, room.height);
}

/* The buttons have changed, the taskbar's own or these: the taskbar's room
 * for both. What it asks for by itself does not depend on the room it has,
 * as its buttons may, which can fill it. */
static void starting_changed(void)
{
    struct rectangle room;
    int least, width;

    if (starting.taskbar == (void *)0)
        return;
    gtk_widget_set_size_request(starting.taskbar, -1, -1);
    if (starting_room(&room) && room.width > 0) {
        gtk_widget_get_preferred_width(starting.taskbar, &least, &width);
        gtk_widget_set_size_request(starting.taskbar, width + room.width, -1);
    }
    starting.changed = 0;
    starting_redraw();
}

static int starting_draw(void *panel, void *cr, void *data)
{
    struct rectangle room;
    int n;

    (void)panel; (void)data;
    starting.drawn.width = 0;
    if (starting.count == 0 || !starting_room(&room))
        return 0;
    starting.drawn = room;
    for (n = starting.came; n < starting.count; n++) {
        double size = room.height, left = room.x + (n - starting.came) * size, top = room.y;
        void *icon = starting.list[n].icon;
        double x = left + size / 2, y = top + size / 2;
        double edge = size * 0.06, round = size * 0.1;
        double from = 2 * PI * starting.turn / TURN_STEPS - PI / 2;

        cairo_save(cr);
        /* the button */
        cairo_new_sub_path(cr);
        cairo_arc(cr, left + size - edge - round, top + edge + round, round, -PI / 2, 0);
        cairo_arc(cr, left + size - edge - round, top + size - edge - round, round, 0, PI / 2);
        cairo_arc(cr, left + edge + round, top + size - edge - round, round, PI / 2, PI);
        cairo_arc(cr, left + edge + round, top + edge + round, round, PI, PI * 3 / 2);
        cairo_close_path(cr);
        cairo_set_source_rgba(cr, 1, 1, 1, 0.1);
        cairo_fill(cr);
        if (icon != (void *)0) {
            gdk_cairo_set_source_pixbuf(cr, icon, (int)(x - gdk_pixbuf_get_width(icon) / 2.0),
                                        (int)(y - gdk_pixbuf_get_height(icon) / 2.0));
            cairo_paint_with_alpha(cr, 0.4);
        }
        /* the ring: all of it faint, and the third that turns */
        cairo_set_line_width(cr, size * 0.07);
        cairo_set_line_cap(cr, ROUND);
        cairo_new_sub_path(cr);
        cairo_arc(cr, x, y, size * 0.36, 0, 2 * PI);
        cairo_set_source_rgba(cr, 1, 1, 1, 0.15);
        cairo_stroke(cr);
        cairo_new_sub_path(cr);
        cairo_arc(cr, x, y, size * 0.36, from, from + PI * 2 / 3);
        cairo_set_source_rgba(cr, 1, 1, 1, 0.95);
        cairo_stroke(cr);
        cairo_restore(cr);
    }
    return 0;
}

static int starting_turn(void *data)
{
    long long now = g_get_monotonic_time();
    int n;

    (void)data;
    starting.turn++;
    for (n = starting.count - 1; n >= 0; n--)
        if (now >= starting.list[n].until)
            starting_drop(n);
    if (starting.changed)
        starting_changed();
    starting_redraw();
    if (starting.count > 0)
        return 1;
    starting.timer = 0;
    return 0;
}

/* _TRIXIE_STARTING has changed: the programs now in it. */
static void starting_read(void *display, unsigned long root)
{
    unsigned long type, items, left, at;
    unsigned char *data = (void *)0;
    long long now = g_get_monotonic_time();
    char name[STARTING_NAME];
    int kept[STARTING] = { 0 };
    int format = 0, length = 0, size = 0, n;

    if (starting.panel == (void *)0)
        return;
    size = gtk_widget_get_allocated_height(starting.panel) * 7 / 10;
    if (size <= 0 ||
        XGetWindowProperty(display, root, starting.atom, 0, 1024, 0, 0, &type, &format, &items,
                           &left, &data) != 0)
        return;
    for (at = 0; data != (void *)0 && format == 8 && at < items; at++) {
        if (data[at] != '\n') {
            if (length < STARTING_NAME - 1)
                name[length++] = (char)data[at];
            continue;
        }
        name[length] = 0;
        length = 0;
        for (n = 0; n < starting.count; n++)
            if (!kept[n] && !starting.list[n].over && g_strcmp0(starting.list[n].name, name) == 0)
                break;
        if (n == STARTING)
            continue;
        kept[n] = 1;
        if (n < starting.count)
            continue;
        starting.list[n].name = g_strdup(name);
        starting.list[n].until = now + STARTING_MOST_US;
        starting.list[n].over = 0;
        starting.list[n].icon = name[0] == '/' ?
            gdk_pixbuf_new_from_file_at_size(name, size, size, (void **)0) :
            gtk_icon_theme_load_icon(gtk_icon_theme_get_default(), name, size, FORCE_SIZE,
                                     (void **)0);
        starting.count++;
    }
    if (data != (void *)0)
        XFree(data);
    for (n = starting.count - 1; n >= 0; n--) {
        if (kept[n] || starting.list[n].over)
            continue;
        if (starting.came > 0) { /* its button is there */
            starting.came--;
            starting_drop(n);
        } else {
            starting.list[n].over = 1;
            if (starting.list[n].until > now + STARTING_LEFT_US)
                starting.list[n].until = now + STARTING_LEFT_US;
        }
    }
    if (starting.count > 0 && starting.timer == 0)
        starting.timer = g_timeout_add(TURN_MS, starting_turn, (void *)0);
    starting_changed();
}

/* The panel's taskbar, as it is shown. */
static void starting_taskbar(void *widget)
{
    static unsigned long taskbar;

    if (widget == (void *)0 || widget == starting.taskbar)
        return;
    if (taskbar == 0)
        taskbar = g_type_from_name("XfceTasklist");
    if (taskbar == 0 || !g_type_check_instance_is_a(widget, taskbar))
        return;
    starting.taskbar = widget;
    if (gtk_widget_get_toplevel(widget) == starting.panel)
        return;
    starting.panel = gtk_widget_get_toplevel(widget);
    g_signal_connect_data(starting.panel, "draw", (void *)starting_draw, (void *)0, (void *)0,
                          CONNECT_AFTER);
}

/* Whether WINDOW says that it has drawn nothing yet (_TRIXIE_UNDRAWN, which
 * Resources has on its window: a slow device takes a second or more from
 * there to the first drawing, and would show a black window meanwhile). */
static int undrawn(unsigned long window)
{
    unsigned long type = 0, items = 0, left;
    unsigned char *data = (void *)0;
    int format, failed;

    gdk_x11_display_error_trap_push(gdk_display_get_default());
    failed = XGetWindowProperty(gdk_x11_get_default_xdisplay(), window, wnck.undrawn_atom, 0, 1, 0,
                                XA_CARDINAL, &type, &format, &items, &left, &data);
    if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0)
        failed = 1;
    if (data != (void *)0)
        XFree(data);
    return !failed && items > 0;
}

static void window_shows(void *window, int made);

static void window_opened(void *screen, void *window, void *data)
{
    unsigned long xid = wnck.xid(window);
    int made = was_made(xid);

    (void)screen; (void)data;
    TR("opened", xid, made);
    follow(window);
    /* transparent until it has drawn (x_event); libwnck has asked for the
     * window's properties by now, so that is heard of */
    if (made && undrawn(xid))
        return;
    window_shows(window, made);
}

/* WINDOW, transparent since it was MADE, is seen from here on. */
static void window_shows(void *window, int made)
{
    unsigned long xid = wnck.xid(window);

    if (made && wnck.type(window) == WINDOW_NORMAL && !wnck.skips(window) &&
        !wnck.minimized(window)) {
        cover_up(FOR_SWITCH, xid);
        if (cover.phase == COVER_WAIT)
            cover_ready(window);
    }
    if (made) {
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        opacity(xid, 1000);
        gdk_x11_display_error_trap_pop(gdk_display_get_default());
    }
}

/* A press on a button in the title bar of the window in front (the window
 * manager's, which close, maximize and minimize it): the cover goes up,
 * unseen, before the window manager acts as the press is let go. A press on
 * the bar beside the buttons drags the window: under the cover the window
 * would stay where it was, as the cover is a picture of the screen, until
 * the cover gave up waiting. The frame's windows tell the two apart: a
 * button's is about as wide as it is high, the bar's is the window's width. */
static void pressed(void)
{
    void *display = gdk_x11_get_default_xdisplay(), *window = front_window();
    unsigned long root, child, xid, button = 0;
    struct root_attributes part;
    int x, y, wx, wy, left, top, width, height, in_left, in_top, in_width, in_height;
    unsigned int mask;

    if (window == (void *)0 || cover.phase != COVER_NONE || wnck.minimized(window))
        return;
    xid = wnck.xid(window);
    if (!XQueryPointer(display, XDefaultRootWindow(display), &root, &child, &x, &y, &wx, &wy,
                       &mask))
        return;
    wnck.geometry(window, &left, &top, &width, &height);
    wnck.inside(window, &in_left, &in_top, &in_width, &in_height);
    /* its title bar, the half its buttons are in, and nothing over it there */
    if (in_top <= top || y < top || y >= in_top || x < left + width / 2 || x >= left + width)
        return;
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    if (child != frame_of(display, xid))
        child = 0;
    if (child != 0 &&
        (!XQueryPointer(display, child, &root, &button, &x, &y, &wx, &wy, &mask) || button == 0 ||
         !XGetWindowAttributes(display, button, &part) || part.width > part.height * 2))
        child = 0;
    if (gdk_x11_display_error_trap_pop(gdk_display_get_default()) != 0 || child == 0)
        return;
    cover_up(FOR_PRESS, xid);
}

#define CONFIGURE_NOTIFY 22
struct configure_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long event, window;
};

#define PROPERTY_NOTIFY 28
struct property_event {
    int type;
    unsigned long serial;
    int send_event;
    void *display;
    unsigned long window, atom, time;
    int state;
};

/* The app's client has shown a picture of the screen that took it so long
 * (trixie-fb): one begun after the cover was last drawn has the cover as
 * it is now, or will have with the next. */
static void frame_shown(void *display, unsigned long root)
{
    unsigned long type, items, left;
    unsigned char *data = (void *)0;
    long long now = g_get_monotonic_time(), took;
    int format;

    wnck.shown_at = now;
    /* nothing was shown of it: the screen was the same after as before */
    if (wnck.asked != 0 && now - wnck.asked > 2 * SHOWN_MOST_US)
        wnck.asked = 0;
    if (wnck.asked == 0)
        return;
    if (XGetWindowProperty(display, root, wnck.shown_atom, 0, 1, 0, XA_CARDINAL, &type, &format,
                           &items, &left, &data) != 0 || data == (void *)0)
        return;
    if (type == XA_CARDINAL && format == 32 && items == 1) {
        long long began = now - (long long)*(unsigned long *)(void *)data * 1000;

        /* A picture taken while the cover was being drawn, or before the
         * compositor had it on the screen, may not have it: the next one
         * has. */
        if (began >= wnck.drawn || (began >= wnck.asked && wnck.partly)) {
            /* how long of late: at once as short as the shortest, longer
             * only slowly, and one that took very long, as when the
             * device was busy with something else, counts for little */
            took = now - wnck.asked;
            if (took > 2 * COVER_SLOW_US)
                took = 2 * COVER_SLOW_US;
            wnck.cycle = wnck.cycle == 0 || took < wnck.cycle ? took
                                                              : wnck.cycle + (took - wnck.cycle) / 4;
            wnck.asked = 0;
            TR("shown", took, wnck.cycle);
            /* for the Whisker menu's fades, in other programs */
            if (wnck.cycle - wnck.told > 4000 || wnck.told - wnck.cycle > 4000) {
                /* in ms; no more than twice COVER_SLOW_US */
                unsigned long value = (unsigned long)wnck.cycle / 1000;

                wnck.told = wnck.cycle;
                XChangeProperty(display, root, wnck.cycle_atom, XA_CARDINAL, 32, 0, &value, 1);
            }
        } else if (began >= wnck.asked) {
            wnck.partly = 1;
            TR("partly", now - wnck.asked, 0);
        }
    }
    XFree(data);
}

/* What the X server tells the panel: a window draws (XDamage), is made, or
 * the pointer's button goes down or up anywhere (XInput 2's raw events). */
static int x_event(void *xevent, void *event, void *data)
{
    const struct damage_event *damage = xevent;
    const struct create_event *create = xevent;
    const struct cookie_event *cookie = xevent;
    const struct property_event *property = xevent;
    const struct configure_event *configure = xevent;

    (void)event; (void)data;
    if (property->type == PROPERTY_NOTIFY && property->atom != 0 &&
        property->atom == wnck.undrawn_atom) {
        struct list *window;

        /* it has drawn; one not open yet is shown as it opens */
        if (property->state != 0 /* PropertyDelete */)
            for (window = wnck.windows(wnck.screen); window != (void *)0; window = window->next)
                if (wnck.xid(window->data) == property->window) {
                    TR("drawn", property->window, 0);
                    window_shows(window->data, 1);
                    break;
                }
    } else if (property->type == PROPERTY_NOTIFY && property->atom != 0 &&
        property->atom == starting.atom) {
        starting_read(property->display, property->window);
    } else if (property->type == PROPERTY_NOTIFY && property->atom != 0 &&
        property->atom == wnck.shown_atom) {
        if (property->state == 0 /* PropertyNewValue */)
            frame_shown(property->display, property->window);
    } else if (property->type == PROPERTY_NOTIFY && property->atom != 0 &&
        (property->atom == wnck.room_atom || property->atom == wnck.fit_atom)) {
        /* A keyboard that opens for the window now in front is not
         * waited for: it takes a second to be open and the window fitted
         * above it. Nor does the cover dissolve while it opens, as Android
         * slides the keyboard up at the same time and a slow device shows
         * both in jerks: the windows change at once. */
        if (property->atom == wnck.room_atom) {
            if (property->state == 0 && !wnck.keyboard &&
                (cover.phase == COVER_SETTLE || cover.phase == COVER_FADE))
                cover.hurried = 1;
            if (wnck.keyboard && property->state != 0)
                wnck.closed = g_get_monotonic_time();
            wnck.keyboard = property->state == 0 /* PropertyNewValue */;
        }
        if (cover.phase == COVER_SETTLE && cover.fitted == 0 &&
            (property->atom == wnck.fit_atom || !wnck.keyboard))
            cover.fitted = g_get_monotonic_time();
        TR("fit", property->atom == wnck.fit_atom, wnck.keyboard);
    } else if (wnck.damage != 0 && damage->type == wnck.damage_base /* XDamageNotify */ &&
        damage->damage == wnck.damage) {
        cover.drawn = g_get_monotonic_time();
        TR("drew", 0, 0);
        wnck.damage_subtract(damage->display, wnck.damage, 0, 0);
    } else if (configure->type == CONFIGURE_NOTIFY) {
        if (cover.phase == COVER_SETTLE && configure->window == cover.front) {
            cover.configured = g_get_monotonic_time();
            TR("configured", configure->window, 0);
        }
    } else if (create->type == CREATE_NOTIFY && !create->override_redirect &&
               create->parent == XDefaultRootWindow(create->display) &&
               create->window != cover.window &&
               g_get_monotonic_time() - wnck.since > SWITCH_QUIET_US) {
        int n, at = 0;

        /* A program's window, or one it never shows: transparent before
         * the window manager shows it, so that it is not seen before the
         * cover is up (window_opened). */
        for (n = 0; n < MADE; n++)
            if (wnck.made[n] == 0 || wnck.made_at[n] < wnck.made_at[at])
                at = n;
        for (n = 0; n < MADE; n++)
            if (wnck.made[n] == 0)
                at = n;
        gdk_x11_display_error_trap_push(gdk_display_get_default());
        if (wnck.made[at] != 0)
            opacity(wnck.made[at], 1000);
        opacity(create->window, 0);
        gdk_x11_display_error_trap_pop(gdk_display_get_default());
        wnck.made[at] = create->window;
        wnck.made_at[at] = g_get_monotonic_time();
        if (wnck.made_timer == 0)
            wnck.made_timer = g_timeout_add(500, made_late, (void *)0);
    } else if (cookie->type == GENERIC_EVENT && wnck.input != 0 &&
               cookie->extension == wnck.input) {
        if (cookie->evtype == RAW_PRESS)
            pressed();
        else if (cookie->evtype == RAW_RELEASE && cover.phase == COVER_WAIT &&
                 cover.kind == FOR_PRESS && cover.released == 0)
            cover.released = g_get_monotonic_time();
    }
    return 0; /* GDK_FILTER_CONTINUE */
}

/* A button of the panel's taskbar is let go, before the taskbar hears of
 * it and has the window manager bring its window to the front, or minimize
 * it if it is the one in front: the cover goes up now, and comes down on
 * the window then in front. The button's tooltip is its window's name; the window that has it, if only one has. */
static void taskbar_released(void *button, const struct button_event *event)
{
    static unsigned long taskbar;
    struct list *window;
    void *found = (void *)0;
    char *name;
    int same = 0;

    if (wnck.screen == (void *)0 || event->button != 1 ||
        !g_type_check_instance_is_a(button, gtk_toggle_button_get_type()))
        return;
    if (taskbar == 0)
        taskbar = g_type_from_name("XfceTasklist");
    if (taskbar == 0 || gtk_widget_get_ancestor(button, taskbar) == (void *)0 ||
        event->x < 0 || event->y < 0 || event->x >= gtk_widget_get_allocated_width(button) ||
        event->y >= gtk_widget_get_allocated_height(button))
        return;
    name = gtk_widget_get_tooltip_text(button);
    if (name == (void *)0)
        return;
    for (window = wnck.windows(wnck.screen); window != (void *)0; window = window->next)
        if (wnck.type(window->data) == WINDOW_NORMAL && !wnck.skips(window->data) &&
            named(wnck.name(window->data), name)) {
            found = window->data;
            same++;
        }
    g_free(name);
    if (same != 1)
        return;
    follow(found);
    /* With Android's keyboard closed, and closed a while, no window changes
     * size, and a window already on the screen comes to the front as the
     * compositor (trixie-fb) keeps it: the change is shown at once, with no
     * cover. A Fire 7 took 0.4 s longer with it. A minimized window is
     * drawn again as it is shown: under the cover. */
    if (!wnck.keyboard && g_get_monotonic_time() - wnck.closed > GROWS_MOST_US &&
        !wnck.minimized(found) && cover.phase == COVER_NONE &&
        compositor_fades(gdk_x11_get_default_xdisplay()))
        return;
    cover_up(wnck.active(wnck.screen) == found ? FOR_LEAVE : FOR_SWITCH, wnck.xid(found));
    cover.taskbar = 1;
}

/* Once, in the panel, when its taskbar has loaded libwnck. */
static void watch_switches(void)
{
    static int watching;
    void *self, *(*screen)(void);
    struct root_attributes root;
    int (*query)(void *display, int *events, int *errors), errors, first;
    int (*select_input)(void *display, unsigned long window, void *masks, int count);
    void *display;
    struct list *window;

    if (watching || !named(g_get_prgname(), "xfce4-panel"))
        return;
    self = g_module_open((void *)0, 0);
    if (self == (void *)0 || !g_module_symbol(self, "wnck_screen_get_default", (void **)&screen) ||
        !g_module_symbol(self, "wnck_screen_get_active_window", (void **)&wnck.active) ||
        !g_module_symbol(self, "wnck_window_get_xid", (void **)&wnck.xid) ||
        !g_module_symbol(self, "wnck_window_get_window_type", (void **)&wnck.type) ||
        !g_module_symbol(self, "wnck_window_is_skip_tasklist", (void **)&wnck.skips) ||
        !g_module_symbol(self, "wnck_window_is_minimized", (void **)&wnck.minimized) ||
        !g_module_symbol(self, "wnck_screen_get_windows", (void **)&wnck.windows) ||
        !g_module_symbol(self, "wnck_window_get_name", (void **)&wnck.name) ||
        !g_module_symbol(self, "wnck_window_is_maximized_vertically", (void **)&wnck.tall) ||
        !g_module_symbol(self, "wnck_window_get_geometry", (void **)&wnck.geometry) ||
        !g_module_symbol(self, "wnck_window_get_client_window_geometry",
                         (void **)&wnck.inside) ||
        !g_module_symbol(self, "wnck_screen_get_height", (void **)&wnck.screen_height) ||
        screen() == (void *)0)
        return;
    watching = 1;
    wnck.screen = screen();
    display = gdk_x11_get_default_xdisplay();
    /* what windows draw: libXdamage, which GTK has loaded */
    self = g_module_open("libXdamage.so.1", 0);
    if (self == (void *)0 ||
        !g_module_symbol(self, "XDamageQueryExtension", (void **)&query) ||
        !g_module_symbol(self, "XDamageCreate", (void **)&wnck.damage_create) ||
        !g_module_symbol(self, "XDamageDestroy", (void **)&wnck.damage_destroy) ||
        !g_module_symbol(self, "XDamageSubtract", (void **)&wnck.damage_subtract) ||
        !query(display, &wnck.damage_base, &errors))
        wnck.damage_create = (void *)0;
    /* the cover, drawn by libXrender, which cairo has loaded */
    self = g_module_open("libXrender.so.1", 0);
    if (self == (void *)0 ||
        !g_module_symbol(self, "XRenderFindVisualFormat", (void **)&wnck.visual_format) ||
        !g_module_symbol(self, "XRenderFindStandardFormat", (void **)&wnck.standard_format) ||
        !g_module_symbol(self, "XRenderCreatePicture", (void **)&wnck.picture) ||
        !g_module_symbol(self, "XRenderFreePicture", (void **)&wnck.free_picture) ||
        !g_module_symbol(self, "XRenderFillRectangle", (void **)&wnck.fill) ||
        !g_module_symbol(self, "XRenderComposite", (void **)&wnck.composite))
        wnck.composite = (void *)0;
    /* its empty input shape: libXext, which GDK has loaded */
    self = g_module_open("libXext.so.6", 0);
    if (self == (void *)0 ||
        !g_module_symbol(self, "XShapeCombineRectangles", (void **)&wnck.shape))
        wnck.shape = (void *)0;
    wnck.atom = XInternAtom(display, "_NET_WM_WINDOW_OPACITY", 0);
    wnck.room_atom = XInternAtom(display, "_TRIXIE_KEYBOARD_ROOM", 0);
    wnck.fit_atom = XInternAtom(display, "_TRIXIE_KEYBOARD_FIT", 0);
    wnck.undrawn_atom = XInternAtom(display, "_TRIXIE_UNDRAWN", 0);
    wnck.shown_atom = XInternAtom(display, "_TRIXIE_FB_SHOWN", 0);
    wnck.cycle_atom = XInternAtom(display, "_TRIXIE_FB_CYCLE", 0);
    wnck.up_atom = XInternAtom(display, "_TRIXIE_COVER_UP", 0);
    {
        /* the keyboard open already, as the panel starts again */
        unsigned long type = 0, items = 0, left;
        unsigned char *data = (void *)0;
        int format;

        if (XGetWindowProperty(display, XDefaultRootWindow(display), wnck.room_atom, 0, 1, 0,
                               0 /* AnyPropertyType */, &type, &format, &items, &left,
                               &data) == 0)
            wnck.keyboard = type != 0;
        if (data != (void *)0)
            XFree(data);
    }
    starting.atom = XInternAtom(display, "_TRIXIE_STARTING", 0);
    wnck.since = g_get_monotonic_time();
    /* opaque, should a panel stopped as one opened have left it not */
    gdk_x11_display_error_trap_push(gdk_display_get_default());
    for (window = wnck.windows(wnck.screen); window != (void *)0; window = window->next) {
        opacity(wnck.xid(window->data), 1000);
        follow(window->data);
    }
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
    /* The windows made: the root window's CreateNotify, with what the
     * panel asks of the root window already (libwnck its properties, by
     * which it knows the windows). */
    if (XGetWindowAttributes(display, XDefaultRootWindow(display), &root))
        XSelectInput(display, XDefaultRootWindow(display),
                     root.your_event_mask | (1L << 19) | (1L << 22) /* SubstructureNotifyMask, PropertyChangeMask */);
    /* presses anywhere: libXi, which GDK has loaded */
    self = g_module_open("libXi.so.6", 0);
    if (self != (void *)0 && g_module_symbol(self, "XISelectEvents", (void **)&select_input) &&
        XQueryExtension(display, "XInputExtension", &wnck.input, &first, &errors)) {
        unsigned char bits[4] = { 0, 0, 0, 0 };
        struct input_mask mask;

        bits[RAW_PRESS >> 3] |= (unsigned char)(1 << (RAW_PRESS & 7));
        bits[RAW_RELEASE >> 3] |= (unsigned char)(1 << (RAW_RELEASE & 7));
        mask.device = 1; /* XIAllMasterDevices */
        mask.length = 4;
        mask.mask = bits;
        select_input(display, XDefaultRootWindow(display), &mask, 1);
    } else {
        wnck.input = 0;
    }
    gdk_window_add_filter((void *)0, (void *)x_event, (void *)0);
    g_signal_connect_data(wnck.screen, "active-window-changed", (void *)switched,
                          (void *)0, (void *)0, 0);
    g_signal_connect_data(wnck.screen, "window-opened", (void *)window_opened,
                          (void *)0, (void *)0, 0);
    g_signal_connect_data(wnck.screen, "window-closed", (void *)window_closed,
                          (void *)0, (void *)0, 0);
}

/* The Whisker menu framed as Thunar's window is: flush with the screen's
 * edges where the panel's menu button opens it, its categories beside its
 * programs with only a line between them, as Thunar's side pane is beside
 * its files. Its window's frame holds a stack whose "contents" is a grid of
 * the handles that resize the menu (6 pixels wide, around it) and, in its
 * middle, a box of the menu's parts; one of them, the stack "contents", has
 * a grid ("contents") with the categories and the pages of programs, 6
 * pixels apart. The handles are hidden, the categories and the pages put
 * together; the frame and the pages' own frames, but for the line beside the
 * categories, are left out by the style sheet trixie-scale writes. */
static void whisker_framed(void *window)
{
    void *frame = gtk_bin_get_child(window);
    void *stack = frame != (void *)0 && g_type_check_instance_is_a(frame, gtk_bin_get_type()) ?
                  gtk_bin_get_child(frame) : (void *)0;
    void *grid = stack != (void *)0 && g_type_check_instance_is_a(stack, gtk_stack_get_type()) ?
                 gtk_stack_get_child_by_name(stack, "contents") : (void *)0;
    void *box, *parts;
    struct list *part;
    int column, row;

    if (grid == (void *)0 || !g_type_check_instance_is_a(grid, gtk_grid_get_type()))
        return;
    for (column = 0; column < 3; column++) {
        for (row = 0; row < 3; row++) {
            void *handle = gtk_grid_get_child_at(grid, column, row);

            if (handle != (void *)0 && (column != 1 || row != 1))
                gtk_widget_hide(handle);
        }
    }
    box = gtk_grid_get_child_at(grid, 1, 1);
    if (box == (void *)0 || !g_type_check_instance_is_a(box, gtk_container_get_type()))
        return;
    parts = gtk_container_get_children(box);
    for (part = parts; part != (void *)0; part = part->next) {
        if (g_type_check_instance_is_a(part->data, gtk_stack_get_type()) &&
            gtk_style_context_has_class(gtk_widget_get_style_context(part->data), "contents")) {
            void *contents = gtk_stack_get_child_by_name(part->data, "contents");

            if (contents != (void *)0 && g_type_check_instance_is_a(contents, gtk_grid_get_type()))
                gtk_grid_set_column_spacing(contents, 0);
        }
    }
    g_list_free(parts);
}

/* A GTK 3 list (GtkTreeView, as in Thunar's file list and the file
 * dialogs) keeps a picture of its rows, so that a scroll only moves the
 * picture and draws the rows that came into view. But a scroll also marks
 * all of the list's window as changed (gdk_window_scroll), and the list
 * takes that as all its rows changed: every frame of a scroll drew every
 * row on the screen again, which kept a core busy and held Thunar to 24
 * frames a second on the N200. Such a mark, of the whole window as the
 * list has moved, is passed over here: the picture follows the move by
 * itself. Any other change still reaches the list as before. */
#define ROWS_KEPT "trixie-rows-kept"
struct rows_kept {
    void (*handler)(void *window, void *region);    /* the list's own */
    double value;               /* where the list was, as last marked */
};
static long handler_slot = -1;  /* where in a GdkWindow its handler is, in pointers */

static void no_handler(void *window, void *region)
{
    (void)window;
    (void)region;
}

static void rows_marked(void *window, void *region)
{
    struct rows_kept *kept = g_object_get_data(window, ROWS_KEPT);
    struct rectangle all = { 0, 0, 0, 0 };
    void *tree = (void *)0;
    double value = 0;

    if (kept == (void *)0)
        return;
    gdk_window_get_user_data(window, &tree);
    if (tree != (void *)0 && gtk_scrollable_get_vadjustment(tree) != (void *)0)
        value = gtk_adjustment_get_value(gtk_scrollable_get_vadjustment(tree));
    all.width = gdk_window_get_width(window);
    all.height = gdk_window_get_height(window);
    if (value != kept->value && cairo_region_contains_rectangle(region, &all) == 0 /* IN */) {
        kept->value = value;
        return;
    }
    kept->value = value;
    kept->handler(window, region);
}

static void keep_rows(void *tree)
{
    void *window = gtk_tree_view_get_bin_window(tree), **words, **before;
    struct rows_kept *kept;
    struct type_query query;
    long i, count, found = -1;

    if (window == (void *)0 || handler_slot == -2 || g_object_get_data(window, ROWS_KEPT) != (void *)0)
        return;
    words = window;
    kept = g_malloc0(sizeof *kept);
    if (handler_slot < 0) {
        /* GTK has no way to ask for a window's handler: it is found as
         * the one word of the window that changes as it is set */
        g_type_query(gdk_window_get_type(), &query);
        count = query.instance_size / (long)sizeof(void *);
        before = g_malloc0(query.instance_size);
        for (i = 0; i < count; i++)
            before[i] = words[i];
        gdk_window_set_invalidate_handler(window, no_handler);
        for (i = 0; i < count; i++)
            if (words[i] != before[i]) {
                if (found >= 0 || words[i] != (void *)no_handler)
                    found = -2;
                else
                    found = i;
            }
        if (found < 0) {        /* not as expected: the list as it was */
            for (i = 0; i < count; i++)
                words[i] = before[i];
            handler_slot = -2;
            g_free(before);
            g_free(kept);
            return;
        }
        handler_slot = found;
        kept->handler = before[found];
        g_free(before);
    } else {
        kept->handler = words[handler_slot];
    }
    if (kept->handler == (void *)0 || kept->handler == (void *)no_handler) {
        gdk_window_set_invalidate_handler(window, kept->handler);
        g_free(kept);
        return;
    }
    kept->value = -1;
    g_object_set_data_full(window, ROWS_KEPT, kept, g_free);
    gdk_window_set_invalidate_handler(window, rows_marked);
}

/*
 * The panel's plugins are in place (_TRIXIE_PANEL_SETTLED on the root
 * window, 1): trixie-text-focus opens the session's first Whisker menu
 * then, and the app's client takes its tricerasplash away as the menu is
 * open. The panel's own plugins (the taskbar, the tray) are in it as it
 * starts; the others (the menu, the CPU meter) run in programs of their own
 * and come into it a moment later, each in a GtkSocket, and each changes
 * the panel's layout as it comes: an open menu closed with it. Settled is
 * when every socket of the panel has its plugin, as wide as it asks, and
 * the panel's window is as large as its layout; looked at once GTK has
 * laid out and drawn (an idle below both), after the panel or a socket
 * changes, and every SETTLED_POLL ms until then. Once for each panel's
 * start, which takes the property away.
 *
 * A plug is 1 pixel wide until its plugin has asked for its size, and an
 * empty tray stays so: this module, in each plugin's wrapper-2.0, marks the
 * plug's window with the width its plugin asks for (_TRIXIE_PLUG_SIZED),
 * and a socket is in place once it has that mark and is that wide.
 */
#define SETTLED_LOOK 200 /* G_PRIORITY_DEFAULT_IDLE: after GTK's layout and drawing */
#define SETTLED_POLL 100 /* ms: the wrappers' marks come without a change in the panel */
#define SETTLED_POLLS 300 /* then no more: a panel without the marks never settles */

static struct {
    int said;
    unsigned int look;
    unsigned long panel_type;
    unsigned long sized_atom;
    int polls;
} settle;

/* The width a socket's plug was marked with by its wrapper, or -1. */
static long plug_sized(void *plug)
{
    void *display = gdk_x11_get_default_xdisplay();
    unsigned long type = 0, items = 0, left = 0;
    unsigned char *data = (void *)0;
    int format = 0;
    long width = -1;

    gdk_x11_display_error_trap_push(gdk_display_get_default());
    if (XGetWindowProperty(display, gdk_x11_window_get_xid(plug), settle.sized_atom, 0, 1, 0,
                           6 /* XA_CARDINAL */, &type, &format, &items, &left, &data) != 0)
        data = (void *)0;
    gdk_x11_display_error_trap_pop(gdk_display_get_default());
    if (data != (void *)0) {
        if (format == 32 && items == 1)
            width = (long)((unsigned long *)data)[0];
        XFree(data);
    }
    return width;
}

static void settle_count(void *widget, void *data)
{
    int *counts = data; /* sockets, and those not in place */

    if (g_type_check_instance_is_a(widget, gtk_socket_get_type())) {
        int minimum = 0, natural = 0, width = gtk_widget_get_allocated_width(widget);
        void *plug = gtk_socket_get_plug_window(widget);
        long sized;

        counts[0]++;
        gtk_widget_get_preferred_width(widget, &minimum, &natural);
        if (plug == (void *)0 || !gtk_widget_get_mapped(widget) || width < minimum ||
            (sized = plug_sized(plug)) < 0 || width < sized)
            counts[1]++;
    } else if (g_type_check_instance_is_a(widget, gtk_container_get_type()))
        gtk_container_forall(widget, settle_count, data);
}

static int settle_looked(void *data)
{
    struct list *windows, *window;
    int counts[2] = { 0, 0 }, panels = 0;

    (void)data;
    settle.look = 0;
    if (settle.said)
        return 0;
    windows = gtk_window_list_toplevels();
    for (window = windows; window != (void *)0; window = window->next) {
        void *own;

        if (!g_type_check_instance_is_a(window->data, settle.panel_type) ||
            !gtk_widget_get_mapped(window->data))
            continue;
        panels++;
        own = gtk_widget_get_window(window->data);
        if (own == (void *)0 || gdk_window_get_width(own) != gtk_widget_get_allocated_width(window->data) ||
            gdk_window_get_height(own) != gtk_widget_get_allocated_height(window->data))
            counts[1]++;
        settle_count(window->data, counts);
    }
    g_list_free(windows);
    if (panels > 0 && counts[0] > 0 && counts[1] == 0) {
        void *display = gdk_x11_get_default_xdisplay();
        unsigned long one = 1;

        settle.said = 1;
        XChangeProperty(display, XDefaultRootWindow(display),
                        XInternAtom(display, "_TRIXIE_PANEL_SETTLED", 0), XA_CARDINAL, 32,
                        0 /* PropModeReplace */, (void *)&one, 1);
        XFlush(display);
    }
    return 0;
}

static void settle_soon(void *widget, void *data)
{
    (void)widget; (void)data;
    if (!settle.said && settle.look == 0)
        settle.look = g_idle_add_full(SETTLED_LOOK, settle_looked, (void *)0, (void *)0);
}

static int settle_poll(void *data)
{
    (void)data;
    if (settle.said || ++settle.polls > SETTLED_POLLS)
        return 0;
    settle_soon((void *)0, (void *)0);
    return 1;
}

/* In a plugin's wrapper: its plug's window is marked with the width the
 * plugin asks for, each time it is laid out. */
static void plug_mark(void *widget, void *allocation, void *data)
{
    static unsigned long atom;
    void *display = gdk_x11_get_default_xdisplay(), *own;
    int minimum = 0, natural = 0;
    unsigned long width;

    (void)allocation; (void)data;
    own = gtk_widget_get_window(gtk_widget_get_toplevel(widget));
    if (display == (void *)0 || own == (void *)0)
        return;
    if (atom == 0)
        atom = XInternAtom(display, "_TRIXIE_PLUG_SIZED", 0);
    gtk_widget_get_preferred_width(widget, &minimum, &natural);
    width = minimum > 0 ? (unsigned long)minimum : 0;
    XChangeProperty(display, gdk_x11_window_get_xid(own), atom, XA_CARDINAL, 32,
                    0 /* PropModeReplace */, (void *)&width, 1);
    XFlush(display);
}

static void plug_marks(void *widget)
{
    static unsigned long plugin_type;

    if (widget == (void *)0 || !named(g_get_prgname(), "wrapper-2.0"))
        return;
    if (plugin_type == 0)
        plugin_type = g_type_from_name("XfcePanelPlugin");
    if (plugin_type == 0 || !g_type_check_instance_is_a(widget, plugin_type))
        return;
    if (g_object_get_data(widget, "trixie-marks") == (void *)0) {
        g_object_set_data(widget, "trixie-marks", (void *)1);
        g_signal_connect_data(widget, "size-allocate", (void *)plug_mark, (void *)0, (void *)0, 0);
    }
    plug_mark(widget, (void *)0, (void *)0);
}

/* Each widget the panel maps: its windows and sockets are watched. */
static void panel_settles(void *widget)
{
    static int started;

    if (settle.said || widget == (void *)0 || !named(g_get_prgname(), "xfce4-panel"))
        return;
    if (!started) {
        void *display = gdk_x11_get_default_xdisplay();

        started = 1;
        /* XfcePanelWindow in xfce4-panel 4.20, PanelWindow before */
        settle.panel_type = g_type_from_name("XfcePanelWindow");
        if (settle.panel_type == 0)
            settle.panel_type = g_type_from_name("PanelWindow");
        if (display == (void *)0 || settle.panel_type == 0) {
            settle.said = 1;
            return;
        }
        XDeleteProperty(display, XDefaultRootWindow(display),
                        XInternAtom(display, "_TRIXIE_PANEL_SETTLED", 0));
        settle.sized_atom = XInternAtom(display, "_TRIXIE_PLUG_SIZED", 0);
        g_timeout_add(SETTLED_POLL, settle_poll, (void *)0);
    }
    if (g_object_get_data(widget, "trixie-settles") == (void *)0) {
        int socket = g_type_check_instance_is_a(widget, gtk_socket_get_type());

        if (socket || g_type_check_instance_is_a(widget, settle.panel_type)) {
            g_object_set_data(widget, "trixie-settles", (void *)1);
            g_signal_connect_data(widget, "size-allocate", (void *)settle_soon, (void *)0, (void *)0, 0);
        }
        if (socket)
            g_signal_connect_data(widget, "plug-added", (void *)settle_soon, (void *)0, (void *)0, 0);
    }
    settle_soon(widget, (void *)0);
}

static int mapped(void *hint, unsigned int count, const void *values, void *data)
{
    void *widget = g_value_get_object(values);
    static unsigned long thunar_window;

    (void)hint; (void)count; (void)data;
    mark(widget);
    if (thunar_window == 0)
        thunar_window = g_type_from_name("ThunarWindow");
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_menu_get_type()))
        tappable(widget);
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_tree_view_get_type()))
        keep_rows(widget);
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_viewport_get_type()))
        band_watch(widget);
    watch_switches();
    starting_taskbar(widget);
    panel_settles(widget);
    plug_marks(widget);
    if (whisker_menu(widget)) {
        whisker_framed(widget);
        whisker_opens(widget);
    }
    home_plugin(widget);
    whisker_hold(widget);
    whisker_spaced(widget);
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_stack_sidebar_get_type()) &&
        gtk_stack_sidebar_get_stack(widget) != (void *)0) {
        gtk_stack_set_transition_type(gtk_stack_sidebar_get_stack(widget), CROSSFADE);
        gtk_stack_set_transition_duration(gtk_stack_sidebar_get_stack(widget), FADE_MS);
    }
    if (widget != (void *)0 && thunar_window != 0 &&
        g_type_check_instance_is_a(widget, gtk_toolbar_get_type()) &&
        gtk_widget_get_ancestor(widget, thunar_window) != (void *)0)
        g_timeout_add(0, toolbar_in, g_object_ref(widget));
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_paned_get_type()) &&
        gtk_widget_get_ancestor(widget, gtk_file_chooser_widget_get_type()) != (void *)0)
        g_timeout_add(100, divide, g_object_ref(widget));
    /* a bar's buttons fitted again as the bar shows: as their labels were
     * realized, the bar was hidden, and the window seemed to have room */
    if (widget != (void *)0 && g_type_check_instance_is_a(widget, gtk_button_box_get_type()) &&
        g_object_get_data(widget, FOLLOWED) != (void *)0) {
        g_object_set_data(widget, REFITTED, (void *)0);
        fit_bar(g_object_ref(widget));
    }
    if (volume_control(widget) && g_object_get_data(widget, FITTING) == (void *)0) {
        if (g_object_get_data(widget, MOVES_SEEN) == (void *)0) {
            g_object_set_data(widget, MOVES_SEEN, (void *)1L);
            g_signal_connect_data(widget, "configure-event", (void *)configured,
                                  (void *)0, (void *)0, 0);
        }
        g_object_set_data(widget, FITTING, (void *)1L);
        g_timeout_add(SETTLE_MS, keep_fitted, g_object_ref(widget));
    }
    if (widget != (void *)0 && g_object_get_data(widget, HIDDEN) != (void *)0) {
        g_object_set_data(widget, HIDDEN, (void *)0);
        g_timeout_add(LATEST, show, g_object_ref(widget));
    }
    return 1;
}

/* GTK calls this as the program starts. */
EXPORT void gtk_module_init(int *count, char ***arguments)
{
    unsigned long widget;

    (void)count; (void)arguments;
    /* A GTK 2 program (gksu, which is also the image's pkexec and gksudo)
     * loads the modules of GTK_MODULES too. This one is for GTK 3: it uses
     * what GTK 2 does not have, and the first such call would end the
     * program ("symbol lookup error ... gtk_list_box_get_type"). There it
     * does nothing. */
    if (gtk_check_version(3, 0, 0) != (void *)0)
        return;
    /* The panel sets GDK_CORE_DEVICE_EVENTS for itself before GTK starts,
     * and its plugins, the menu's among them, have it from the panel: GTK
     * then has the X server's old pointer, whose wheel turns only in whole
     * steps, and the menu's lists jumped a row at a time as a finger
     * dragged. GTK starts this module with the panel's display open, so the
     * panel keeps the old pointer and the plugins it starts from now on have
     * the X server's devices, as other programs do (where the variable was
     * not set before the panel set it: PANEL_GDK_CORE_DEVICE_EVENTS). */
    if (named(g_get_prgname(), "xfce4-panel") && g_getenv("PANEL_GDK_CORE_DEVICE_EVENTS") != (void *)0)
        g_unsetenv("GDK_CORE_DEVICE_EVENTS");
    widget = gtk_widget_get_type();
    g_type_class_ref(widget);
    g_signal_add_emission_hook(g_signal_lookup("realize", widget), 0, realized,
                               (void *)0, (void *)0);
    g_signal_add_emission_hook(g_signal_lookup("map", widget), 0, mapped,
                               (void *)0, (void *)0);
    g_signal_add_emission_hook(g_signal_lookup("hierarchy-changed", widget), 0, joined,
                               (void *)0, (void *)0);
    g_type_class_ref(gtk_window_get_type());
    g_signal_override_class_handler("hide", gtk_window_get_type(), (void *)hide_slowly);
    g_signal_add_emission_hook(g_signal_lookup("button-release-event", widget), 0,
                               sidebar_released, (void *)0, (void *)0);
    g_signal_add_emission_hook(g_signal_lookup("key-release-event", widget), 0,
                               sidebar_released, (void *)0, (void *)0);
    g_type_class_ref(gtk_list_box_get_type());
    g_signal_add_emission_hook(g_signal_lookup("row-activated", gtk_list_box_get_type()), 0,
                               row_activated, (void *)0, (void *)0);
    g_type_class_ref(gtk_toggle_button_get_type());
    g_signal_add_emission_hook(g_signal_lookup("toggled", gtk_toggle_button_get_type()), 0, picked,
                               (void *)0, (void *)0);
}
