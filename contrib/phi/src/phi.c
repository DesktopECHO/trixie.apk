/* SPDX-License-Identifier: GPL-3.0-only
 * Phi for Xfce's Whisker menu: a button for Pi-hole after its categories, whose
 * page takes the place of a category's programs.
 *
 * A port of Phi, the Pi-hole indicator for GNOME Shell
 * (https://github.com/ziyagenc/phi)
 * Copyright (C) 2026 Ziya Genç
 * Copyright (C) 2026 DesktopECHO */

#include "page.h"

#include <glib/gstdio.h>
#include <gmodule.h>
#include <gtk/gtk.h>
#include <stdlib.h>
#include <string.h>

#define MAX_PIHOLES 2
#define ICON "phi"
#define OFFLINE "This device is offline."
#define UNKNOWN_NETWORK "Monitoring is off on this network."

/* while only the button shows, Pi-hole is asked this much less often, and with
 * the menu closed not at all: every question wakes a phone */
#define IDLE_FACTOR 6

typedef struct
{
  PiholeConfig piholes[MAX_PIHOLES];
  gboolean second;
  int interval;
  gboolean notify;
  gboolean only_network;
  gboolean hide;
  char *network;
} Settings;

typedef struct
{
  GtkWidget *menu, *sidebar;
  GtkWidget *button, *icon, *label;
  GtkWidget *panes; /* the menu's stack of programs, and the page */
  Page *page;
  GtkWidget *dialog;

  Settings settings;
  int count;
  Pihole *piholes[MAX_PIHOLES];
  gboolean told[MAX_PIHOLES]; /* of an update */

  GNetworkMonitor *monitor;
  GCancellable *cancel;
  char *network; /* the connection in use, for NetworkManager */
  gboolean away;
  guint timer, network_timer, move;
} Phi;

static void refresh (Phi *phi);

/* Settings: a file for this user alone to read, as it holds the passwords */

/* in the file, by PiholeKind */
static const char *const kinds[] = { "local", "remote" };

static void
settings_clear (Settings *s)
{
  for (int i = 0; i < MAX_PIHOLES; i++)
    {
      g_free (s->piholes[i].name);
      g_free (s->piholes[i].address);
      g_free (s->piholes[i].secret);
    }
  g_free (s->network);
  memset (s, 0, sizeof *s);
}

static char *
get_text (GKeyFile *file, const char *group, const char *key, const char *otherwise)
{
  char *value = g_key_file_get_string (file, group, key, NULL);
  return value ? value : g_strdup (otherwise);
}

static gboolean
get_switch (GKeyFile *file, const char *group, const char *key, gboolean otherwise)
{
  g_autoptr (GError) error = NULL;
  gboolean value = g_key_file_get_boolean (file, group, key, &error);
  return error ? otherwise : value;
}

static char *
settings_path (void)
{
  return g_build_filename (g_get_user_config_dir (), "xfce4", "phi.rc", NULL);
}

static void
settings_load (Phi *phi)
{
  g_autoptr (GKeyFile) file = g_key_file_new ();
  g_autofree char *path = settings_path ();
  gboolean here = g_file_test ("/usr/bin/pihole-FTL", G_FILE_TEST_EXISTS);
  Settings *s = &phi->settings;

  g_key_file_load_from_file (file, path, G_KEY_FILE_NONE, NULL);
  settings_clear (s);
  for (int i = 0; i < MAX_PIHOLES; i++)
    {
      g_autofree char *group = g_strdup_printf ("pihole%d", i + 1);
      g_autofree char *kind = get_text (file, group, "pihole", i || !here ? "remote" : "local");
      s->piholes[i].name = get_text (file, group, "name", g_str_equal (kind, "local") ? "Local" : "Remote");
      s->piholes[i].address = get_text (file, group, "address", "http://pi.hole");
      s->piholes[i].secret = get_text (file, group, "password", "");
      s->piholes[i].kind = PIHOLE_REMOTE;
      for (int k = 0; k < (int) G_N_ELEMENTS (kinds); k++)
        if (g_str_equal (kind, kinds[k]))
          s->piholes[i].kind = k;
      s->piholes[i].self_signed = get_switch (file, group, "self-signed", FALSE);
    }
  s->second = get_switch (file, "general", "second", FALSE);
  s->interval = g_key_file_get_integer (file, "general", "interval", NULL);
  s->interval = s->interval ? CLAMP (s->interval, 3, 3600) : 10;
  s->notify = get_switch (file, "general", "notify", FALSE);
  s->only_network = get_switch (file, "general", "only-network", FALSE);
  s->network = get_text (file, "general", "network", "");
  s->hide = get_switch (file, "general", "hide", FALSE);
}

static void
settings_save (Phi *phi)
{
  g_autoptr (GKeyFile) file = g_key_file_new ();
  g_autofree char *path = settings_path ();
  g_autofree char *folder = g_path_get_dirname (path);
  g_autofree char *text = NULL;
  g_autoptr (GError) error = NULL;
  Settings *s = &phi->settings;
  gsize size;

  for (int i = 0; i < MAX_PIHOLES; i++)
    {
      g_autofree char *group = g_strdup_printf ("pihole%d", i + 1);
      g_key_file_set_string (file, group, "name", s->piholes[i].name);
      g_key_file_set_string (file, group, "address", s->piholes[i].address);
      g_key_file_set_string (file, group, "pihole", kinds[s->piholes[i].kind]);
      g_key_file_set_string (file, group, "password", s->piholes[i].secret);
      g_key_file_set_boolean (file, group, "self-signed", s->piholes[i].self_signed);
    }
  g_key_file_set_boolean (file, "general", "second", s->second);
  g_key_file_set_integer (file, "general", "interval", s->interval);
  g_key_file_set_boolean (file, "general", "notify", s->notify);
  g_key_file_set_boolean (file, "general", "only-network", s->only_network);
  g_key_file_set_string (file, "general", "network", s->network);
  g_key_file_set_boolean (file, "general", "hide", s->hide);
  text = g_key_file_to_data (file, &size, NULL);

  /* the mode is for a new file; one that was there keeps its own */
  g_mkdir_with_parents (folder, 0700);
  if (g_file_set_contents_full (path, text, size, G_FILE_SET_CONTENTS_CONSISTENT, 0600, &error))
    g_chmod (path, 0600);
  if (error)
    {
      GtkWidget *dialog = gtk_message_dialog_new (NULL, 0, GTK_MESSAGE_ERROR, GTK_BUTTONS_CLOSE,
                                                  "The settings can't be saved.");
      gtk_message_dialog_format_secondary_text (GTK_MESSAGE_DIALOG (dialog), "%s", error->message);
      g_signal_connect (dialog, "response", G_CALLBACK (gtk_widget_destroy), NULL);
      gtk_widget_show (dialog);
    }
}

/* What shows */

/* what to say in place of the numbers, or NULL */
static const char *
problem (Phi *phi)
{
  if (phi->away)
    return UNKNOWN_NETWORK;
  for (int i = 0; i < phi->count; i++)
    if (!pihole_error (phi->piholes[i]))
      return NULL;
  if (pihole_unreachable (phi->piholes[0]) && !g_network_monitor_get_network_available (phi->monitor))
    return OFFLINE;
  return pihole_error (phi->piholes[0]);
}

static void
notify_update (Phi *phi, int i)
{
  g_autoptr (GDBusConnection) bus = g_bus_get_sync (G_BUS_TYPE_SESSION, NULL, NULL);
  g_autofree char *title = NULL;

  if (!bus)
    return;
  title = g_strdup_printf ("Update available for %s", phi->count > 1 ? phi->settings.piholes[i].name : "Pi-hole");
  g_dbus_connection_call (bus, "org.freedesktop.Notifications", "/org/freedesktop/Notifications",
                          "org.freedesktop.Notifications", "Notify",
                          g_variant_new ("(susssasa{sv}i)", "Pi-hole", 0, ICON, title, "", NULL, NULL, -1),
                          NULL, G_DBUS_CALL_FLAGS_NONE, -1, NULL, NULL, NULL);
}

static void
show (Phi *phi)
{
  const char *trouble = problem (phi);
  gboolean paused = FALSE, off = FALSE;
  const char *name, *now = NULL;
  g_autoptr (GString) tip = g_string_new ("Pi-hole");

  for (int i = 0; i < phi->count; i++)
    {
      const PiholeStats *s = pihole_stats (phi->piholes[i]);
      gboolean on = s && s->blocking;

      if (s && !on)
        *(pihole_paused (phi->piholes[i]) > 0 ? &paused : &off) = TRUE;
      if (s && s->update && phi->settings.notify && !phi->told[i])
        {
          phi->told[i] = TRUE;
          notify_update (phi, i);
        }
      g_string_append_c (tip, '\n');
      if (phi->count > 1)
        g_string_append_printf (tip, "%s: ", phi->settings.piholes[i].name);
      if (s)
        g_string_append_printf (tip, "%s, %s blocked", s->broken ? "DNS is not running" : on ? "Blocking is on" : "Blocking is off", s->percent);
      else
        g_string_append (tip, pihole_error (phi->piholes[i]) ? "Error" : "Asking Pi-hole…");
    }
  if (trouble)
    {
      g_string_assign (tip, "Pi-hole\n");
      g_string_append_len (tip, trouble, strcspn (trouble, "\n"));
    }
  /* the badge on the berry says whether blocking is on, paused or off; the
   * icon is set only when that changes, as setting it lays out the sidebar
   * again, which stalls a swipe through it */
  name = off ? ICON "-off" : paused ? ICON "-paused" : ICON;
  gtk_image_get_icon_name (GTK_IMAGE (phi->icon), &now, NULL);
  if (g_strcmp0 (now, name) != 0)
    gtk_image_set_from_icon_name (GTK_IMAGE (phi->icon), name, GTK_ICON_SIZE_BUTTON);
  gtk_widget_set_opacity (phi->icon, trouble ? 0.35 : 1.0);
  gtk_widget_set_tooltip_text (phi->button, tip->str);
  page_show (phi->page, trouble);
}

static void
changed (gpointer data)
{
  show (data);
}

/* Asking */

static gboolean
tick (gpointer data)
{
  Phi *phi = data;
  phi->timer = 0;
  refresh (phi);
  return G_SOURCE_REMOVE;
}

static void
wait_for_next (Phi *phi)
{
  int wait = phi->settings.interval;

  g_clear_handle_id (&phi->timer, g_source_remove);
  if (phi->away || !gtk_widget_get_mapped (phi->menu))
    return;
  if (!gtk_widget_get_mapped (page_widget (phi->page)))
    wait *= IDLE_FACTOR;
  phi->timer = g_timeout_add_seconds (wait, tick, phi);
}

static void
refresh (Phi *phi)
{
  if (!phi->away && gtk_widget_get_mapped (phi->menu))
    for (int i = 0; i < phi->count; i++)
      page_fetch (phi->page, i);
  wait_for_next (phi);
}

static void
asked (gpointer data)
{
  refresh (data);
}

/* Another category in place of the page: the first one */
static void
leave (Phi *phi)
{
  g_autoptr (GList) buttons = gtk_container_get_children (GTK_CONTAINER (phi->sidebar));

  if (gtk_toggle_button_get_active (GTK_TOGGLE_BUTTON (phi->button)))
    for (GList *b = buttons; b; b = b->next)
      if (GTK_IS_RADIO_BUTTON (b->data) && b->data != phi->button)
        {
          gtk_toggle_button_set_active (b->data, TRUE);
          break;
        }
}

/* The network: NetworkManager's name for the connection in use */

static void
found_network (Phi *phi)
{
  phi->away = phi->settings.only_network && g_strcmp0 (phi->network, phi->settings.network) != 0;
  gtk_widget_set_visible (phi->button, !(phi->away && phi->settings.hide));
  if (!gtk_widget_get_visible (phi->button))
    leave (phi);
  refresh (phi);
  show (phi);
}

static GVariant *
network_property (GObject *bus, GAsyncResult *result, gboolean *cancelled)
{
  g_autoptr (GError) error = NULL;
  g_autoptr (GVariant) answer = g_dbus_connection_call_finish (G_DBUS_CONNECTION (bus), result, &error);
  GVariant *value = NULL;

  *cancelled = g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED);
  if (answer)
    g_variant_get (answer, "(v)", &value);
  return value;
}

static void
ask_network (Phi *phi, GDBusConnection *bus, const char *path, const char *interface, const char *name,
             GAsyncReadyCallback answered)
{
  g_dbus_connection_call (bus, "org.freedesktop.NetworkManager", path, "org.freedesktop.DBus.Properties", "Get",
                          g_variant_new ("(ss)", interface, name), G_VARIANT_TYPE ("(v)"),
                          G_DBUS_CALL_FLAGS_NONE, 5000, phi->cancel, answered, phi);
}

static void
got_name (GObject *bus, GAsyncResult *result, gpointer data)
{
  Phi *phi = data;
  gboolean cancelled;
  g_autoptr (GVariant) value = network_property (bus, result, &cancelled);

  if (cancelled)
    return;
  if (value && g_variant_is_of_type (value, G_VARIANT_TYPE_STRING))
    phi->network = g_variant_dup_string (value, NULL);
  found_network (phi);
}

static void
got_connection (GObject *bus, GAsyncResult *result, gpointer data)
{
  Phi *phi = data;
  gboolean cancelled;
  g_autoptr (GVariant) value = network_property (bus, result, &cancelled);

  if (cancelled)
    return;
  if (value && g_variant_is_of_type (value, G_VARIANT_TYPE_OBJECT_PATH))
    ask_network (phi, G_DBUS_CONNECTION (bus), g_variant_get_string (value, NULL),
                 "org.freedesktop.NetworkManager.Connection.Active", "Id", got_name);
  else
    found_network (phi);
}

static void
got_bus (GObject *source, GAsyncResult *result, gpointer data)
{
  g_autoptr (GError) error = NULL;
  g_autoptr (GDBusConnection) bus = g_bus_get_finish (result, &error);

  if (bus)
    ask_network (data, bus, "/org/freedesktop/NetworkManager", "org.freedesktop.NetworkManager",
                 "PrimaryConnection", got_connection);
  else if (!g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED))
    found_network (data);
}

static void
find_network (Phi *phi)
{
  g_cancellable_cancel (phi->cancel);
  g_object_unref (phi->cancel);
  phi->cancel = g_cancellable_new ();
  g_clear_pointer (&phi->network, g_free);
  if (phi->settings.only_network)
    g_bus_get (G_BUS_TYPE_SYSTEM, phi->cancel, got_bus, phi);
  else
    found_network (phi);
}

static gboolean
network_settled (gpointer data)
{
  Phi *phi = data;
  phi->network_timer = 0;
  find_network (phi);
  return G_SOURCE_REMOVE;
}

static void
network_changed (Phi *phi)
{
  /* several changes come at once */
  g_clear_handle_id (&phi->network_timer, g_source_remove);
  phi->network_timer = g_timeout_add_seconds (1, network_settled, phi);
}

/* The page */

static void
page_opened (Phi *phi)
{
  for (int i = 0; i < phi->count; i++)
    pihole_retry_login (phi->piholes[i]);
  refresh (phi);
  show (phi);
}

/* The button is one of the menu's categories to GTK, so the menu's others
 * go off as it goes on, and the other way round. Each has the menu show its
 * own programs as it goes on or off; this one goes on after the last went off. */
static void
toggled (Phi *phi)
{
  if (gtk_toggle_button_get_active (GTK_TOGGLE_BUTTON (phi->button)))
    gtk_stack_set_visible_child (GTK_STACK (phi->panes), page_widget (phi->page));
}

static GtkWidget *
label_new (const char *text, float align)
{
  GtkWidget *label = gtk_label_new (text);
  gtk_label_set_xalign (GTK_LABEL (label), align);
  return label;
}

static void
stop (Phi *phi)
{
  for (int i = 0; i < phi->count; i++)
    g_clear_pointer (&phi->piholes[i], pihole_free);
  phi->count = 0;
}

static void
start (Phi *phi)
{
  stop (phi);
  phi->count = phi->settings.second ? 2 : 1;
  for (int i = 0; i < phi->count; i++)
    {
      phi->piholes[i] = pihole_new (&phi->settings.piholes[i], changed, phi);
      phi->told[i] = FALSE;
    }
  page_set (phi->page, phi->piholes, phi->count, TRUE);
  show (phi);
  find_network (phi);
}

/* The settings: used and saved as their window is closed, as a password in
 * the middle of being typed is a wrong one */

typedef struct
{
  Phi *phi;
  GtkWidget *name[MAX_PIHOLES], *address[MAX_PIHOLES], *kind[MAX_PIHOLES];
  GtkWidget *secret[MAX_PIHOLES], *self_signed[MAX_PIHOLES];
  GtkWidget *second, *interval, *notify, *only_network, *network, *hide;
  GtkWidget *scroll, *grid, *first, *other, *behavior;
  int width, height;
  guint laying_out;
} Form;

static GtkWidget *
card_new (void)
{
  GtkWidget *box = gtk_box_new (GTK_ORIENTATION_VERTICAL, 20);
  gtk_style_context_add_class (gtk_widget_get_style_context (box), "phi-card"); /* as on the page */
  gtk_widget_set_valign (box, GTK_ALIGN_START);
  return box;
}

static GtkWidget *
title_new (const char *title)
{
  GtkWidget *label = label_new (NULL, 0);
  g_autofree char *bold = g_markup_printf_escaped ("<b>%s</b>", title);

  gtk_label_set_markup (GTK_LABEL (label), bold);
  gtk_style_context_add_class (gtk_widget_get_style_context (label), "phi-title");
  return label;
}

static GtkWidget *
section (GtkWidget *box, const char *title)
{
  GtkWidget *grid = gtk_grid_new ();

  gtk_grid_set_column_spacing (GTK_GRID (grid), 24);
  gtk_grid_set_row_spacing (GTK_GRID (grid), 20);
  if (title)
    gtk_grid_attach (GTK_GRID (grid), title_new (title), 0, 0, 2, 1);
  gtk_container_add (GTK_CONTAINER (box), grid);
  return grid;
}

static GtkWidget *
add_row (GtkWidget *grid, int line, const char *name, GtkWidget *widget)
{
  GtkWidget *label = label_new (name, 0);
  gtk_style_context_add_class (gtk_widget_get_style_context (label), "phi-name");
  gtk_label_set_line_wrap (GTK_LABEL (label), TRUE); /* on a narrow screen */
  gtk_widget_set_hexpand (widget, TRUE);
  gtk_grid_attach (GTK_GRID (grid), label, 0, line, 1, 1);
  gtk_grid_attach (GTK_GRID (grid), widget, 1, line, 1, 1);
  return label;
}

static GtkWidget *
check_new (const char *name, gboolean on)
{
  GtkWidget *button = gtk_check_button_new ();
  GtkWidget *label = label_new (name, 0);

  gtk_label_set_line_wrap (GTK_LABEL (label), TRUE);
  gtk_container_add (GTK_CONTAINER (button), label);
  gtk_toggle_button_set_active (GTK_TOGGLE_BUTTON (button), on);
  return button;
}

static GtkWidget *
add_check (GtkWidget *grid, int line, const char *name, gboolean on)
{
  GtkWidget *button = check_new (name, on);
  gtk_grid_attach (GTK_GRID (grid), button, 0, line, 2, 1);
  return button;
}

static GtkWidget *
entry_new (const char *text)
{
  GtkWidget *entry = gtk_entry_new ();
  gtk_entry_set_text (GTK_ENTRY (entry), text);
  return entry;
}

static int
seconds (GtkWidget *entry)
{
  int typed = atoi (gtk_entry_get_text (GTK_ENTRY (entry)));
  return typed > 0 ? CLAMP (typed, 3, 3600) : 10;
}

static void
step_seconds (GtkWidget *entry, int by)
{
  g_autofree char *text = g_strdup_printf ("%d", CLAMP (seconds (entry) + by, 3, 3600));
  gtk_entry_set_text (GTK_ENTRY (entry), text);
}

static void
less (GtkWidget *entry)
{
  step_seconds (entry, -1);
}

static void
more (GtkWidget *entry)
{
  step_seconds (entry, 1);
}

/* Not a GtkSpinButton: its buttons are in its text field, so a finger on
 * them opens the keyboard */
static GtkWidget *
seconds_new (GtkWidget **entry, int value)
{
  static const struct
  {
    const char *text;
    void (*pressed) (GtkWidget *entry);
  } buttons[] = { { "\342\210\222", less }, { "+", more } };
  GtkWidget *box = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 0);
  g_autofree char *text = g_strdup_printf ("%d", value);

  gtk_style_context_add_class (gtk_widget_get_style_context (box), "linked");
  *entry = entry_new (text);
  gtk_entry_set_input_purpose (GTK_ENTRY (*entry), GTK_INPUT_PURPOSE_DIGITS);
  gtk_entry_set_width_chars (GTK_ENTRY (*entry), 4);
  gtk_box_pack_start (GTK_BOX (box), *entry, TRUE, TRUE, 0);
  for (guint i = 0; i < G_N_ELEMENTS (buttons); i++)
    {
      GtkWidget *button = gtk_button_new_with_label (buttons[i].text);
      gtk_widget_set_focus_on_click (button, FALSE);
      g_signal_connect_swapped (button, "clicked", G_CALLBACK (buttons[i].pressed), *entry);
      gtk_box_pack_start (GTK_BOX (box), button, FALSE, FALSE, 0);
    }
  return box;
}

/* where it is and its password are asked only for one elsewhere */
static void
kind_changed (GtkComboBox *kind, GtkWidget *elsewhere)
{
  gtk_widget_set_visible (elsewhere, gtk_combo_box_get_active (kind) != PIHOLE_LOCAL);
}

static GtkWidget *
pihole_section (Form *form, GtkWidget *box, int i, const char *title)
{
  const PiholeConfig *config = &form->phi->settings.piholes[i];
  GtkWidget *grid = section (box, title);
  GtkWidget *elsewhere = gtk_grid_new ();
  g_autoptr (GtkSizeGroup) labels = NULL;
  AtkObject *list;

  form->name[i] = entry_new (config->name);
  form->address[i] = entry_new (config->address);
  form->secret[i] = entry_new (config->secret);
  gtk_entry_set_visibility (GTK_ENTRY (form->secret[i]), FALSE);
  gtk_entry_set_input_purpose (GTK_ENTRY (form->secret[i]), GTK_INPUT_PURPOSE_PASSWORD);
  form->kind[i] = gtk_combo_box_text_new ();
  gtk_combo_box_text_append_text (GTK_COMBO_BOX_TEXT (form->kind[i]), "On this device");
  gtk_combo_box_text_append_text (GTK_COMBO_BOX_TEXT (form->kind[i]), "Elsewhere");
  list = gtk_combo_box_get_popup_accessible (GTK_COMBO_BOX (form->kind[i]));
  if (GTK_IS_ACCESSIBLE (list) && gtk_accessible_get_widget (GTK_ACCESSIBLE (list)))
    gtk_style_context_add_class (gtk_widget_get_style_context (gtk_accessible_get_widget (GTK_ACCESSIBLE (list))),
                                 "phi-list");

  gtk_grid_set_column_spacing (GTK_GRID (elsewhere), 24);
  gtk_grid_set_row_spacing (GTK_GRID (elsewhere), 20);
  labels = gtk_size_group_new (GTK_SIZE_GROUP_HORIZONTAL);
  gtk_size_group_add_widget (labels, add_row (elsewhere, 1, "Address", form->address[i]));
  gtk_size_group_add_widget (labels, add_row (elsewhere, 2, "Password", form->secret[i]));
  form->self_signed[i] = add_check (elsewhere, 3, "Allow a self-signed certificate", config->self_signed);
  gtk_widget_show_all (elsewhere);
  gtk_widget_set_no_show_all (elsewhere, TRUE);

  gtk_size_group_add_widget (labels, add_row (grid, 1, "Name", form->name[i]));
  gtk_size_group_add_widget (labels, add_row (grid, 2, "Pi-hole", form->kind[i]));
  gtk_grid_attach (GTK_GRID (grid), elsewhere, 0, 3, 2, 1);
  g_signal_connect (form->kind[i], "changed", G_CALLBACK (kind_changed), elsewhere);
  gtk_combo_box_set_active (GTK_COMBO_BOX (form->kind[i]), config->kind);
  return grid;
}

static void
only_network_toggled (GtkToggleButton *button, Form *form)
{
  gboolean on = gtk_toggle_button_get_active (button);
  gtk_widget_set_sensitive (form->network, on);
  gtk_widget_set_sensitive (form->hide, on);
}

static gboolean
is_on (GtkWidget *button)
{
  return gtk_toggle_button_get_active (GTK_TOGGLE_BUTTON (button));
}

static char *
typed (GtkWidget *entry)
{
  return g_strdup (gtk_entry_get_text (GTK_ENTRY (entry)));
}

static void
settings_closed (GtkDialog *dialog, int response, Form *form)
{
  Phi *phi = form->phi;
  Settings *s = &phi->settings;

  settings_clear (s);
  for (int i = 0; i < MAX_PIHOLES; i++)
    {
      s->piholes[i].name = typed (form->name[i]);
      s->piholes[i].address = pihole_base_url (gtk_entry_get_text (GTK_ENTRY (form->address[i])));
      s->piholes[i].secret = typed (form->secret[i]);
      s->piholes[i].kind = gtk_combo_box_get_active (GTK_COMBO_BOX (form->kind[i]));
      s->piholes[i].self_signed = is_on (form->self_signed[i]);
    }
  s->second = is_on (form->second);
  s->interval = seconds (form->interval);
  s->notify = is_on (form->notify);
  s->only_network = is_on (form->only_network);
  s->network = typed (form->network);
  s->hide = is_on (form->hide);

  phi->dialog = NULL;
  g_clear_handle_id (&form->laying_out, g_source_remove);
  gtk_widget_destroy (GTK_WIDGET (dialog)); /* and form with it */
  start (phi);
  settings_save (phi);
}

/* The settings fill the screen: one column of them on an upright one, two
 * on a wide one, in text of up to 1.4 times the usual size */

#define COLUMN 17.0 /* the width that a column needs, in ems */

static void
place (GtkWidget *grid, GtkWidget *child, int left, int top, int height)
{
  gtk_container_child_set (GTK_CONTAINER (grid), child, "left-attach", left, "top-attach", top, "height", height, NULL);
}

static gboolean
lay_out (gpointer data)
{
  static GtkCssProvider *style;
  Form *form = data;
  g_autofree char *font = NULL;
  g_autofree char *css = NULL;
  PangoFontDescription *description;
  GtkWidget *focus;
  int dpi, wide, y;
  double em, scale;

  form->laying_out = 0;
  g_object_get (gtk_widget_get_settings (form->grid), "gtk-font-name", &font, "gtk-xft-dpi", &dpi, NULL);
  description = pango_font_description_from_string (font);
  em = (double) pango_font_description_get_size (description) / PANGO_SCALE;
  if (!pango_font_description_get_size_is_absolute (description))
    em *= (dpi > 0 ? dpi / 1024.0 : 96) / 72;
  pango_font_description_free (description);
  em = MAX (em, 1);

  wide = form->width > form->height && form->width >= 2 * COLUMN * 1.25 * em;
  scale = CLAMP (form->width / (wide ? 2 : 1) / (COLUMN * em), 1, 1.4);
  place (form->grid, form->first, 0, 0, 1);
  place (form->grid, form->other, wide, !wide, wide ? 2 : 1);
  place (form->grid, form->behavior, 0, wide ? 1 : 2, 1);

  if (!style)
    {
      style = gtk_css_provider_new ();
      gtk_style_context_add_provider_for_screen (gtk_widget_get_screen (form->grid), GTK_STYLE_PROVIDER (style),
                                                 GTK_STYLE_PROVIDER_PRIORITY_APPLICATION);
    }
  css = g_strdup_printf (".phi-settings { font-size: %d%%; }"
                         ".phi-settings .phi-card { border-radius: 14px; padding: 1em 1.1em 1.1em; }"
                         ".phi-settings check { min-width: 1.1em; min-height: 1.1em; margin-right: 0.4em; }"
                         ".phi-settings entry, .phi-settings button { min-height: 2em; padding: 0 0.6em; border-radius: 8px; }"
                         ".phi-settings .linked button { min-width: 2.2em; }"
                         ".phi-settings .linked entry { border-radius: 8px 0 0 8px; }"
                         ".phi-settings .linked button { border-radius: 0; }"
                         ".phi-settings .linked button:last-child { border-radius: 0 8px 8px 0; }"
                         ".phi-title { font-size: 1.15em; }"
                         ".phi-name { opacity: 0.75; }"
                         ".phi-list { font-size: %dpx; }", (int) (scale * 100), (int) (scale * em));
  gtk_css_provider_load_from_data (style, css, -1, NULL);

  /* the keyboard has opened: the text being typed stays in view above it */
  focus = gtk_window_get_focus (GTK_WINDOW (gtk_widget_get_toplevel (form->grid)));
  if (focus && gtk_widget_translate_coordinates (focus, form->grid, 0, 0, NULL, &y))
    gtk_adjustment_clamp_page (gtk_scrolled_window_get_vadjustment (GTK_SCROLLED_WINDOW (form->scroll)),
                               y, y + 2 * gtk_widget_get_allocated_height (focus));
  return G_SOURCE_REMOVE;
}

/* as it opens, and as the screen is turned */
static void
settings_sized (GtkWidget *dialog, GdkRectangle *size, Form *form)
{
  if (size->width == form->width && size->height == form->height)
    return;
  form->width = size->width;
  form->height = size->height;
  if (!form->laying_out)
    form->laying_out = g_idle_add (lay_out, form);
}

static void
configure (gpointer data)
{
  Phi *phi = data;
  Settings *s = &phi->settings;
  GtkWidget *dialog, *grid, *second;
  GdkRectangle area;
  Form *form;

  if (phi->dialog)
    {
      gtk_window_present (GTK_WINDOW (phi->dialog));
      return;
    }
  form = g_new0 (Form, 1);
  form->phi = phi;

  /* a header of its own: the window manager's theme may show no title */
  dialog = phi->dialog = gtk_dialog_new_with_buttons ("Pi-hole Monitor", NULL, GTK_DIALOG_USE_HEADER_BAR, NULL, NULL);
  gtk_window_set_icon_name (GTK_WINDOW (dialog), ICON);
  gtk_window_set_type_hint (GTK_WINDOW (dialog), GDK_WINDOW_TYPE_HINT_NORMAL);
  g_signal_connect_data (dialog, "response", G_CALLBACK (settings_closed), form, (GClosureNotify) (void (*) (void)) g_free, 0);

  /* they may be higher than the screen, and as it is turned upright two columns
   * are wider than it: the window gets narrow all the same, and then has one */
  form->scroll = gtk_scrolled_window_new (NULL, NULL);
  gtk_scrolled_window_set_policy (GTK_SCROLLED_WINDOW (form->scroll), GTK_POLICY_EXTERNAL, GTK_POLICY_AUTOMATIC);
  gtk_box_pack_start (GTK_BOX (gtk_dialog_get_content_area (GTK_DIALOG (dialog))), form->scroll, TRUE, TRUE, 0);
  form->grid = gtk_grid_new ();
  g_object_set (form->grid, "margin", 28, "column-spacing", 28, "row-spacing", 28, "column-homogeneous", TRUE, NULL);
  gtk_container_add (GTK_CONTAINER (form->scroll), form->grid);
  form->first = card_new ();
  form->other = card_new ();
  form->behavior = card_new ();
  gtk_grid_attach (GTK_GRID (form->grid), form->first, 0, 0, 1, 1);
  gtk_grid_attach (GTK_GRID (form->grid), form->other, 0, 1, 1, 1);
  gtk_grid_attach (GTK_GRID (form->grid), form->behavior, 0, 2, 1, 1);

  pihole_section (form, form->first, 0, "Pi-hole");
  /* its title is the check button that turns it on */
  form->second = gtk_check_button_new ();
  gtk_container_add (GTK_CONTAINER (form->second), title_new ("Second Pi-hole"));
  gtk_widget_set_margin_start (gtk_bin_get_child (GTK_BIN (form->second)), 12);
  gtk_toggle_button_set_active (GTK_TOGGLE_BUTTON (form->second), s->second);
  gtk_container_add (GTK_CONTAINER (form->other), form->second);
  second = pihole_section (form, form->other, 1, NULL);

  grid = section (form->behavior, "Behavior");
  add_row (grid, 1, "Refresh (seconds)", seconds_new (&form->interval, s->interval));
  form->notify = add_check (grid, 2, "Tell me about Pi-hole updates", s->notify);
  form->only_network = add_check (grid, 3, "Only on this network:", s->only_network);
  form->network = entry_new (s->network);
  gtk_entry_set_placeholder_text (GTK_ENTRY (form->network), "Name of the connection");
  gtk_grid_attach (GTK_GRID (grid), form->network, 0, 4, 2, 1);
  form->hide = add_check (grid, 5, "Hide the button on other networks", s->hide);
  g_signal_connect (form->only_network, "toggled", G_CALLBACK (only_network_toggled), form);
  only_network_toggled (GTK_TOGGLE_BUTTON (form->only_network), form);

  gtk_widget_show_all (form->scroll);
  if (!s->only_network && !g_file_test ("/usr/sbin/NetworkManager", G_FILE_TEST_EXISTS))
    {
      gtk_widget_hide (form->only_network);
      gtk_widget_hide (form->network);
      gtk_widget_hide (form->hide);
    }
  g_object_bind_property (form->second, "active", second, "visible", G_BINDING_SYNC_CREATE);
  gtk_style_context_add_class (gtk_widget_get_style_context (dialog), "phi-settings");
  gdk_monitor_get_workarea (gdk_display_get_monitor_at_window (gtk_widget_get_display (phi->button),
                                                               gtk_widget_get_window (phi->menu)), &area);
  form->width = area.width;
  form->height = area.height;
  lay_out (form);
  g_signal_connect (dialog, "size-allocate", G_CALLBACK (settings_sized), form);
  gtk_window_set_default_size (GTK_WINDOW (dialog), area.width, area.height);
  gtk_window_maximize (GTK_WINDOW (dialog));
  gtk_widget_show (dialog);
  gtk_window_set_focus (GTK_WINDOW (dialog), NULL); /* no text, and no keyboard, until one is tapped */
  gtk_editable_select_region (GTK_EDITABLE (form->name[0]), 0, 0);
}

/* The button, after the categories and as they are */

/* the size of their icons, and whether their names show, are Whisker's settings */
static void
match_categories (Phi *phi)
{
  g_autoptr (GList) buttons = gtk_container_get_children (GTK_CONTAINER (phi->sidebar));

  for (GList *b = buttons; b; b = b->next)
    if (GTK_IS_RADIO_BUTTON (b->data) && b->data != phi->button && GTK_IS_BOX (gtk_bin_get_child (b->data)))
      {
        g_autoptr (GList) parts = gtk_container_get_children (GTK_CONTAINER (gtk_bin_get_child (b->data)));
        GtkWidget *box = gtk_bin_get_child (GTK_BIN (phi->button));
        gboolean named = FALSE;

        for (GList *part = parts; part; part = part->next)
          if (GTK_IS_IMAGE (part->data))
            gtk_image_set_pixel_size (GTK_IMAGE (phi->icon), gtk_image_get_pixel_size (part->data));
          else if (GTK_IS_LABEL (part->data))
            named = gtk_widget_get_visible (part->data);
        gtk_widget_set_visible (phi->label, named);
        gtk_box_set_child_packing (GTK_BOX (box), phi->icon, !named, !named, 0, GTK_PACK_START);
        break;
      }
}

static void
menu_opened (Phi *phi)
{
  match_categories (phi);
  refresh (phi);
}

static void
menu_closed (Phi *phi)
{
  g_clear_handle_id (&phi->timer, g_source_remove);
}

static gboolean
move_last (gpointer data)
{
  Phi *phi = data;
  phi->move = 0;
  gtk_box_reorder_child (GTK_BOX (phi->sidebar), phi->button, -1);
  match_categories (phi);
  return G_SOURCE_REMOVE;
}

/* Whisker adds its categories after this button, as the session starts and
 * when the menu's programs change, and says so to nobody */
static void
sidebar_sized (Phi *phi)
{
  g_autoptr (GList) buttons = gtk_container_get_children (GTK_CONTAINER (phi->sidebar));

  if (!phi->move && g_list_last (buttons)->data != phi->button)
    phi->move = g_idle_add (move_last, phi);
}

static void
free_data (Phi *phi)
{
  g_cancellable_cancel (phi->cancel);
  g_signal_handlers_disconnect_by_data (phi->monitor, phi);
  g_signal_handlers_disconnect_by_data (phi->menu, phi);
  g_signal_handlers_disconnect_by_data (phi->sidebar, phi);
  g_signal_handlers_disconnect_by_data (page_widget (phi->page), phi);
  if (phi->dialog)
    gtk_widget_destroy (phi->dialog);
  page_free (phi->page);
  stop (phi);
  g_clear_handle_id (&phi->timer, g_source_remove);
  g_clear_handle_id (&phi->network_timer, g_source_remove);
  g_clear_handle_id (&phi->move, g_source_remove);
  g_object_unref (phi->cancel);
  g_object_unref (phi->panes);
  g_object_unref (phi->sidebar);
  g_object_unref (phi->menu);
  g_free (phi->network);
  settings_clear (&phi->settings);
  g_free (phi);
}

/* the stack the menu has its programs in: the one with its favorites */
static GtkWidget *
find_panes (GtkWidget *widget)
{
  g_autoptr (GList) children = NULL;
  GtkWidget *found = NULL;

  if (!GTK_IS_CONTAINER (widget) || (GTK_IS_STACK (widget) && gtk_stack_get_child_by_name (GTK_STACK (widget), "favorites")))
    return GTK_IS_CONTAINER (widget) ? widget : NULL;
  children = gtk_container_get_children (GTK_CONTAINER (widget));
  for (GList *c = children; c && !found; c = c->next)
    found = find_panes (c->data);
  return found;
}

/* What the Whisker menu's process calls as the menu opens (Trixie's
 * libtrixie-dialogs.so): its window, and the box with its categories. */
G_MODULE_EXPORT void
phi_sidebar (GtkWidget *menu, GtkWidget *sidebar)
{
  Phi *phi;
  GtkWidget *box, *panes = find_panes (menu), *category = NULL;
  g_autoptr (GList) buttons = NULL;

  if (!panes || !GTK_IS_BOX (sidebar) || g_object_get_data (G_OBJECT (sidebar), "phi"))
    return;
  buttons = gtk_container_get_children (GTK_CONTAINER (sidebar));
  for (GList *b = buttons; b && !category; b = b->next)
    if (GTK_IS_RADIO_BUTTON (b->data))
      category = b->data;
  if (!category)
    return;
  phi = g_new0 (Phi, 1);
  g_object_set_data (G_OBJECT (sidebar), "phi", phi);
  phi->menu = g_object_ref (menu);
  phi->sidebar = g_object_ref (sidebar);
  phi->panes = g_object_ref (panes);
  phi->cancel = g_cancellable_new ();
  phi->monitor = g_network_monitor_get_default ();

  phi->button = gtk_radio_button_new_from_widget (GTK_RADIO_BUTTON (category));
  gtk_toggle_button_set_mode (GTK_TOGGLE_BUTTON (phi->button), FALSE);
  gtk_button_set_relief (GTK_BUTTON (phi->button), GTK_RELIEF_NONE);
  gtk_widget_set_focus_on_click (phi->button, FALSE);
  gtk_style_context_add_class (gtk_widget_get_style_context (phi->button), "category-button");
  box = gtk_box_new (GTK_ORIENTATION_HORIZONTAL, 4);
  phi->icon = gtk_image_new_from_icon_name (ICON, GTK_ICON_SIZE_BUTTON);
  phi->label = gtk_label_new ("Pi-hole");
  gtk_box_pack_start (GTK_BOX (box), phi->icon, FALSE, FALSE, 0);
  gtk_box_pack_start (GTK_BOX (box), phi->label, FALSE, TRUE, 0);
  gtk_container_add (GTK_CONTAINER (phi->button), box);
  gtk_widget_show_all (phi->button);
  gtk_box_pack_start (GTK_BOX (sidebar), phi->button, FALSE, FALSE, 0);

  phi->page = page_new ((PageCalls){ configure, asked, phi });
  gtk_stack_add_named (GTK_STACK (panes), page_widget (phi->page), "pi-hole");

  settings_load (phi);
  start (phi);
  menu_opened (phi);

  g_signal_connect_swapped (phi->button, "toggled", G_CALLBACK (toggled), phi);
  g_signal_connect_swapped (phi->button, "destroy", G_CALLBACK (free_data), phi);
  g_signal_connect_swapped (page_widget (phi->page), "map", G_CALLBACK (page_opened), phi);
  g_signal_connect_swapped (phi->monitor, "network-changed", G_CALLBACK (network_changed), phi);
  g_signal_connect_swapped (menu, "map", G_CALLBACK (menu_opened), phi);
  g_signal_connect_swapped (menu, "unmap", G_CALLBACK (menu_closed), phi);
  g_signal_connect_swapped (sidebar, "size-allocate", G_CALLBACK (sidebar_sized), phi);
}
