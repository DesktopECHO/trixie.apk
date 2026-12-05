/*
 * libtrixie-dialogs.so: a GTK 3 program's dialog is not drawn until it is
 * where it stays.
 *
 * Xfce's window manager opens a dialog in the middle of the screen, and the
 * session's rule for dialogs (fit_dialogs.lua of devilspie2) then moves a
 * small one high up, clear of Android's keyboard, and maximizes a large
 * one. The rule hears of a window once the window manager has shown it, so
 * the dialog was seen in the middle of the screen for a moment and then
 * jumped.
 *
 * This is a GTK module: the session names it in GTK_MODULES (startwm.sh),
 * and every GTK 3 program in the session loads it as it starts. As a
 * program makes a dialog's window, before the window is shown, the module
 * has it fully transparent (_NET_WM_WINDOW_OPACITY, which Xfce's compositor
 * follows). The rule takes that off once it has moved a small
 * dialog, and trixie-fit-dialog once it has maximized a large one. With no rule running, or
 * a script that fails, the module takes it off itself LATEST milliseconds
 * after the dialog was shown, so no dialog stays unseen.
 *
 * Where the window manager does not draw through its compositor the
 * property does nothing, and a dialog is seen to move as before. A program
 * of another toolkit does not load the module.
 *
 * It links no C library (no DT_NEEDED): what it calls comes from the GLib,
 * GObject, GDK and GTK libraries of the program that loads it.
 * contrib/dialogs/build.sh builds it.
 */

#define EXPORT __attribute__((visibility("default")))

#define DIALOG 1    /* GDK_WINDOW_TYPE_HINT_DIALOG */
#define TOPLEVEL 0  /* GTK_WINDOW_TOPLEVEL */
#define LATEST 350  /* milliseconds a shown dialog stays transparent at most */
#define HIDDEN "trixie-dialogs-hidden"

extern unsigned long gtk_widget_get_type(void);
extern unsigned long gtk_window_get_type(void);
extern void *g_type_class_ref(unsigned long type);
extern int g_type_check_instance_is_a(void *instance, unsigned long type);
extern unsigned int g_signal_lookup(const char *name, unsigned long type);
extern unsigned long g_signal_add_emission_hook(unsigned int signal, unsigned int detail,
                                                int (*hook)(void *, unsigned int,
                                                            const void *, void *),
                                                void *data, void (*destroy)(void *));
extern void *g_value_get_object(const void *value);
extern void *g_object_ref(void *object);
extern void g_object_unref(void *object);
extern void g_object_set_data(void *object, const char *key, void *data);
extern void *g_object_get_data(void *object, const char *key);
extern unsigned int g_timeout_add(unsigned int milliseconds, int (*function)(void *), void *data);
extern int gtk_window_get_type_hint(void *window);
extern int gtk_window_get_window_type(void *window);
extern void *gtk_widget_get_window(void *widget);
extern void gdk_window_set_opacity(void *window, double opacity);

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

/* A dialog's window has been made and is not shown yet: transparent. */
static int realized(void *hint, unsigned int count, const void *values, void *data)
{
    void *widget = dialog(values);
    void *window = widget != (void *)0 ? gtk_widget_get_window(widget) : (void *)0;

    (void)hint; (void)count; (void)data;
    if (window != (void *)0) {
        gdk_window_set_opacity(window, 0.0);
        g_object_set_data(widget, HIDDEN, widget);
    }
    return 1;
}

/* The dialog is drawn again, if no script has done so. */
static int show(void *widget)
{
    void *window = gtk_widget_get_window(widget);

    if (window != (void *)0)
        gdk_window_set_opacity(window, 1.0);
    g_object_unref(widget);
    return 0;
}

/* A transparent dialog is shown: drawn again in LATEST milliseconds. */
static int mapped(void *hint, unsigned int count, const void *values, void *data)
{
    void *widget = g_value_get_object(values);

    (void)hint; (void)count; (void)data;
    if (widget != (void *)0 && g_object_get_data(widget, HIDDEN) != (void *)0) {
        g_object_set_data(widget, HIDDEN, (void *)0);
        g_timeout_add(LATEST, show, g_object_ref(widget));
    }
    return 1;
}

/* GTK calls this as the program starts. */
EXPORT void gtk_module_init(int *count, char ***arguments)
{
    unsigned long widget = gtk_widget_get_type();

    (void)count; (void)arguments;
    g_type_class_ref(widget);
    g_signal_add_emission_hook(g_signal_lookup("realize", widget), 0, realized,
                               (void *)0, (void *)0);
    g_signal_add_emission_hook(g_signal_lookup("map", widget), 0, mapped,
                               (void *)0, (void *)0);
}
