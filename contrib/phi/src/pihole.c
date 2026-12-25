/* SPDX-License-Identifier: GPL-3.0-only
 * One Pi-hole, asked over its web API.
 *
 * From Phi, the Pi-hole indicator for GNOME Shell (client6.js)
 * Copyright (C) 2026 Ziya Genç
 * Copyright (C) 2026 DesktopECHO */

#include "pihole.h"

#include <gio/gio.h>
#include <json-glib/json-glib.h>
#include <libsoup/soup.h>
#include <string.h>

#define UNREACHABLE "Pi-hole can't be reached at\n%s\nCheck its address in Settings."
#define NO_LOCAL "This device's Pi-hole doesn't answer.\nIs it running?"
#define NEEDS_SECRET "Pi-hole asks for a password.\nEnter it in Settings."
#define WRONG_SECRET "Pi-hole refused the password.\nWith two-factor login, use an app password."
#define TOO_MANY "Pi-hole has too many logins open.\nTry again in a while."
#define BAD_CERTIFICATE "Pi-hole's certificate isn't trusted.\nSettings can allow a self-signed one."

/* how many of the latest queries */
#define QUERIES "50"

typedef enum
{
  ASK_PADD, /* from here to ASK_CLIENTS one after the other for the page */
  ASK_TIMER,
  ASK_HISTORY,
  ASK_BLOCKED,
  ASK_CLIENTS,
  ASK_QUERIES,
  ASK_BLOCKING,
  ASK_LOGIN,
} Ask;

/* by Ask: what phi-pihole calls each part of its answer for the page, and
 * where the API has it */
static const char *const parts[] = {
  [ASK_PADD] = "padd", [ASK_TIMER] = "blocking", [ASK_HISTORY] = "history",
  [ASK_BLOCKED] = "blocked", [ASK_CLIENTS] = "clients",
};
static const char *const paths[] = {
  [ASK_PADD] = "/api/padd", [ASK_TIMER] = "/api/dns/blocking", [ASK_HISTORY] = "/api/history",
  [ASK_BLOCKED] = "/api/stats/top_domains?blocked=true&count=5", [ASK_CLIENTS] = "/api/stats/top_clients?count=5",
  [ASK_QUERIES] = "/api/queries?length=" QUERIES, [ASK_BLOCKING] = "/api/dns/blocking", [ASK_LOGIN] = "/api/auth",
};

struct _Pihole
{
  PiholeConfig config;
  PiholeChanged changed;
  gpointer data;

  SoupSession *session;
  GCancellable *cancel;
  char *base;
  char *sid; /* Pi-hole allows 16 sessions at a time, so one is kept */
  gboolean refused;

  gboolean busy;
  gboolean logged_in; /* for this question */
  Ask question;
  gboolean detailed; /* this question is for the page */
  gboolean on;    /* what ASK_BLOCKING asks for */
  int seconds;
  /* asked for while busy */
  gboolean next_switch, next_details, next_queries;

  PiholeStats *stats;
  PiholeDetails *details;
  PiholeStats *coming; /* until all parts are here */
  PiholeDetails *coming_details;
  GPtrArray *queries;
  gint64 back_on; /* when a pause ends, in monotonic time, or 0 */
  PiholeLists lists;
  const char *error;
  char *unreachable; /* what it says then */
};

typedef struct
{
  Pihole *p;
  Ask ask;
  SoupMessage *message;
} Request;

static void send_request (Pihole *p, Ask ask);
static void begin (Pihole *p, Ask ask);

static void
stats_free (PiholeStats *s)
{
  if (!s)
    return;
  g_free (s->queries);
  g_free (s->blocked);
  g_free (s->percent);
  g_free (s->domains);
  g_free (s->version);
  g_free (s->cpu);
  g_free (s->memory);
  g_free (s->temperature);
  g_free (s);
}

static PiholeDetails *
details_new (void)
{
  PiholeDetails *d = g_new0 (PiholeDetails, 1);
  d->history = g_array_new (FALSE, TRUE, sizeof (PiholeSpan));
  return d;
}

static void
details_free (PiholeDetails *d)
{
  if (!d)
    return;
  g_array_unref (d->history);
  for (int i = 0; i < PIHOLE_TOPS; i++)
    {
      g_free (d->blocked[i].name);
      g_free (d->clients[i].name);
    }
  g_free (d);
}

static void
query_free (gpointer data)
{
  PiholeQuery *q = data;
  g_free (q->domain);
  g_free (q->client);
  g_free (q);
}

/* the member at the end of these names, or NULL */
static JsonNode *
at (JsonNode *node, ...)
{
  va_list names;
  const char *name;

  va_start (names, node);
  while (node && (name = va_arg (names, const char *)))
    node = JSON_NODE_HOLDS_OBJECT (node)
               ? json_object_get_member (json_node_get_object (node), name)
               : NULL;
  va_end (names);
  return node && !JSON_NODE_HOLDS_NULL (node) ? node : NULL;
}

static char *
text (JsonNode *node)
{
  if (!node || !JSON_NODE_HOLDS_VALUE (node))
    return NULL;
  if (json_node_get_value_type (node) == G_TYPE_STRING)
    return g_strstrip (json_node_dup_string (node));
  if (json_node_get_value_type (node) == G_TYPE_INT64)
    return g_strdup_printf ("%" G_GINT64_FORMAT, json_node_get_int (node));
  return g_strdup_printf ("%.1f", json_node_get_double (node));
}

static char *
number (JsonNode *node, const char *unit)
{
  if (!node || !JSON_NODE_HOLDS_VALUE (node)
      || json_node_get_value_type (node) == G_TYPE_STRING)
    return g_strdup ("n/a");
  return g_strdup_printf ("%.1f%s", json_node_get_double (node), unit);
}

/* 0 if it is none */
static gint64
count (JsonNode *node)
{
  if (!node || !JSON_NODE_HOLDS_VALUE (node) || json_node_get_value_type (node) == G_TYPE_STRING)
    return 0;
  if (json_node_get_value_type (node) == G_TYPE_DOUBLE)
    return (gint64) json_node_get_double (node);
  return json_node_get_int (node);
}

static gboolean
is_enabled (JsonNode *node)
{
  g_autofree char *state = text (node);
  return g_strcmp0 (state, "enabled") == 0;
}

static gboolean
is_newer (JsonNode *part, const char *key)
{
  g_autofree char *local = text (key ? at (part, "local", key, NULL) : at (part, "local", NULL));
  g_autofree char *remote = text (key ? at (part, "remote", key, NULL) : at (part, "remote", NULL));
  return local && *local && remote && *remote && strcmp (local, remote) != 0;
}

static PiholeStats *
read_padd (JsonNode *root)
{
  PiholeStats *s;
  JsonNode *version = at (root, "version", NULL);
  g_autofree char *state = NULL;
  g_autofree char *unit = text (at (root, "sensors", "unit", NULL));
  const char *degrees = g_strcmp0 (unit, "F") == 0 ? " °F" : g_strcmp0 (unit, "K") == 0 ? " K" : " °C";

  if (!at (root, "queries", "total", NULL) || !at (root, "blocking", NULL))
    return NULL;
  s = g_new0 (PiholeStats, 1);
  s->blocking = is_enabled (at (root, "blocking", NULL));
  state = text (at (root, "blocking", NULL));
  s->broken = !s->blocking && g_strcmp0 (state, "disabled") != 0;
  s->queries = text (at (root, "queries", "total", NULL));
  s->blocked = text (at (root, "queries", "blocked", NULL));
  s->percent = number (at (root, "queries", "percent_blocked", NULL), " %");
  s->domains = text (at (root, "gravity_size", NULL));
  s->version = text (at (version, "core", "local", "version", NULL));
  s->update = is_newer (at (version, "core", NULL), "version")
              || is_newer (at (version, "web", NULL), "version")
              || is_newer (at (version, "ftl", NULL), "version")
              || is_newer (at (version, "docker", NULL), NULL);
  s->cpu = number (at (root, "%cpu", NULL), " %");
  s->memory = number (at (root, "%mem", NULL), " %");
  s->temperature = number (at (root, "sensors", "cpu_temp", NULL), degrees);
  return s;
}

static JsonArray *
list_at (JsonNode *root, const char *name)
{
  JsonNode *node = at (root, name, NULL);
  return node && JSON_NODE_HOLDS_ARRAY (node) ? json_node_get_array (node) : NULL;
}

/* Pi-hole gives the middle of the ten minutes */
static gint64
span_start (gint64 time)
{
  return time - time % 600;
}

static void
read_history (JsonNode *root, GArray *history)
{
  JsonArray *spans = list_at (root, "history");

  for (guint i = 0; spans && i < json_array_get_length (spans); i++)
    {
      JsonNode *node = json_array_get_element (spans, i);
      PiholeSpan span = { span_start (count (at (node, "timestamp", NULL))), count (at (node, "total", NULL)),
                          count (at (node, "blocked", NULL)) };
      g_array_append_val (history, span);
    }
}

/* a device without a name goes by its address */
static void
read_tops (JsonNode *root, const char *list, const char *name, PiholeTop *tops)
{
  JsonArray *items = list_at (root, list);

  for (guint i = 0; items && i < MIN (json_array_get_length (items), PIHOLE_TOPS); i++)
    {
      JsonNode *node = json_array_get_element (items, i);
      tops[i].name = text (at (node, name, NULL));
      if (!tops[i].name || !*tops[i].name)
        {
          g_free (tops[i].name);
          tops[i].name = text (at (node, "ip", NULL));
        }
      tops[i].count = count (at (node, "count", NULL));
    }
}

/* the states of a blocked query, as Pi-hole's own web pages have them */
static gboolean
is_blocked (const char *status)
{
  return status && (g_str_has_prefix (status, "GRAVITY") || g_str_has_prefix (status, "REGEX")
                    || g_str_has_prefix (status, "DENYLIST") || g_str_has_prefix (status, "EXTERNAL_BLOCKED")
                    || g_str_equal (status, "SPECIAL_DOMAIN"));
}

static GPtrArray *
read_queries (JsonNode *root)
{
  GPtrArray *queries = g_ptr_array_new_with_free_func (query_free);
  JsonArray *items = list_at (root, "queries");

  for (guint i = 0; items && i < json_array_get_length (items); i++)
    {
      JsonNode *node = json_array_get_element (items, i);
      PiholeQuery *q = g_new0 (PiholeQuery, 1);
      g_autofree char *status = text (at (node, "status", NULL));
      q->time = count (at (node, "time", NULL));
      q->blocked = is_blocked (status);
      q->domain = text (at (node, "domain", NULL));
      q->client = text (at (node, "client", "name", NULL));
      if (!q->client || !*q->client)
        {
          g_free (q->client);
          q->client = text (at (node, "client", "ip", NULL));
        }
      g_ptr_array_add (queries, q);
    }
  return queries;
}

/* The question is answered, with new stats or an error, or with neither
 * after a switch or for the queries. */
static void
done (Pihole *p, PiholeStats *stats, const char *error)
{
  p->busy = FALSE;
  if (stats || error)
    {
      stats_free (p->stats);
      p->stats = stats;
    }
  if (stats && p->coming_details)
    {
      details_free (p->details);
      p->details = g_steal_pointer (&p->coming_details);
    }
  if (stats && stats->blocking)
    p->back_on = 0;
  g_clear_pointer (&p->coming, stats_free);
  g_clear_pointer (&p->coming_details, details_free);
  p->error = error;
  if (p->next_switch && p->stats)
    {
      p->next_switch = FALSE;
      pihole_set_blocking (p, p->on, p->seconds);
      return;
    }
  p->next_switch = FALSE;
  if (p->next_details)
    pihole_fetch (p, TRUE);
  else if (p->next_queries)
    pihole_fetch_queries (p);
  p->changed (p->data);
}

/* one part of what the page shows, or all there is for the button */
static gboolean
take (Pihole *p, Ask ask, JsonNode *root)
{
  switch (ask)
    {
    case ASK_PADD:
      stats_free (p->coming);
      p->coming = read_padd (root);
      if (p->detailed && !p->coming_details)
        p->coming_details = details_new ();
      return p->coming != NULL;
    case ASK_TIMER:
      {
        gint64 seconds = count (at (root, "timer", NULL));
        p->back_on = seconds > 0 ? g_get_monotonic_time () + seconds * G_USEC_PER_SEC : 0;
        return TRUE;
      }
    case ASK_HISTORY:
      read_history (root, p->coming_details->history);
      return TRUE;
    case ASK_BLOCKED:
      read_tops (root, "domains", "domain", p->coming_details->blocked);
      return TRUE;
    case ASK_CLIENTS:
      read_tops (root, "clients", "name", p->coming_details->clients);
      return TRUE;
    default:
      return FALSE;
    }
}

static void
login (Pihole *p)
{
  g_clear_pointer (&p->sid, g_free);
  if (!*p->config.secret)
    done (p, NULL, NEEDS_SECRET);
  else if (p->refused) /* Pi-hole locks out who keeps trying */
    done (p, NULL, WRONG_SECRET);
  else if (p->logged_in)
    done (p, NULL, p->unreachable);
  else
    send_request (p, ASK_LOGIN);
}

static void
answered (Pihole *p, Ask ask, guint status, JsonNode *root)
{
  if (ask == ASK_LOGIN)
    {
      if (status == 429)
        done (p, NULL, TOO_MANY);
      else if (status == 400 || status == 401)
        {
          p->refused = TRUE;
          done (p, NULL, WRONG_SECRET);
        }
      else if (status != 200 || !(p->sid = text (at (root, "session", "sid", NULL))))
        done (p, NULL, p->unreachable);
      else
        {
          p->logged_in = TRUE;
          send_request (p, p->question);
        }
      return;
    }

  if (status == 401)
    {
      login (p);
      return;
    }
  if (status != 200 || !root)
    {
      done (p, NULL, p->unreachable);
      return;
    }
  switch (ask)
    {
    case ASK_PADD:
    case ASK_TIMER:
    case ASK_HISTORY:
    case ASK_BLOCKED:
    case ASK_CLIENTS:
      if (!take (p, ask, root))
        done (p, NULL, p->unreachable);
      else if (p->detailed && ask < ASK_CLIENTS)
        send_request (p, p->question = ask + 1);
      else
        done (p, g_steal_pointer (&p->coming), NULL);
      break;
    case ASK_QUERIES:
      g_clear_pointer (&p->queries, g_ptr_array_unref);
      p->queries = read_queries (root);
      done (p, NULL, NULL);
      break;
    case ASK_BLOCKING:
      if (p->stats)
        p->stats->blocking = is_enabled (at (root, "blocking", NULL));
      if (p->stats && p->stats->blocking)
        p->back_on = 0;
      done (p, NULL, NULL);
      break;
    default:
      g_assert_not_reached ();
    }
}

static void
received (GObject *session, GAsyncResult *result, gpointer data)
{
  Request *r = data;
  g_autoptr (GError) error = NULL;
  g_autoptr (GBytes) body = soup_session_send_and_read_finish (SOUP_SESSION (session), result, &error);
  g_autoptr (JsonParser) parser = json_parser_new ();

  /* p is gone once its requests are cancelled */
  if (!g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED))
    {
      if (error)
        done (r->p, NULL, error->domain == G_TLS_ERROR ? BAD_CERTIFICATE : r->p->unreachable);
      else
        {
          gsize size;
          const char *json = g_bytes_get_data (body, &size);
          gboolean read = size && json_parser_load_from_data (parser, json, size, NULL);
          answered (r->p, r->ask, soup_message_get_status (r->message),
                    read ? json_parser_get_root (parser) : NULL);
        }
    }
  g_object_unref (r->message);
  g_free (r);
}

static SoupSession *
new_session (guint timeout)
{
  /* a proxy has no business with a machine on this network */
  return g_object_new (SOUP_TYPE_SESSION, "timeout", timeout, "proxy-resolver", NULL,
                       "user-agent", "Phi-Xfce/" VERSION, NULL);
}

static gboolean
accept_certificate (void)
{
  return TRUE;
}

static SoupMessage *
new_message (Pihole *p, Ask ask)
{
  g_autofree char *url = g_strconcat (p->base, paths[ask], NULL);
  g_autofree char *body = NULL;
  SoupMessage *message;

  if (ask == ASK_LOGIN)
    {
      g_autoptr (JsonBuilder) builder = json_builder_new ();
      g_autoptr (JsonNode) root = NULL;
      json_builder_begin_object (builder);
      json_builder_set_member_name (builder, "password");
      json_builder_add_string_value (builder, p->config.secret);
      json_builder_end_object (builder);
      root = json_builder_get_root (builder);
      body = json_to_string (root, FALSE);
    }
  else if (ask == ASK_BLOCKING)
    body = p->on || !p->seconds ? g_strdup_printf ("{\"blocking\":%s,\"timer\":null}", p->on ? "true" : "false")
                                : g_strdup_printf ("{\"blocking\":false,\"timer\":%d}", p->seconds);

  message = soup_message_new (body ? "POST" : "GET", url);
  if (!message)
    return NULL;
  if (body)
    {
      g_autoptr (GBytes) bytes = g_bytes_new (body, strlen (body));
      soup_message_set_request_body_from_bytes (message, "application/json", bytes);
    }
  if (p->sid && ask != ASK_LOGIN)
    soup_message_headers_append (soup_message_get_request_headers (message), "X-FTL-SID", p->sid);
  if (p->config.self_signed)
    g_signal_connect (message, "accept-certificate", G_CALLBACK (accept_certificate), NULL);
  return message;
}

static void
send_request (Pihole *p, Ask ask)
{
  Request *r = g_new0 (Request, 1);

  r->p = p;
  r->ask = ask;
  r->message = new_message (p, ask);
  if (!r->message)
    {
      g_free (r);
      done (p, NULL, p->unreachable);
      return;
    }
  soup_session_send_and_read_async (p->session, r->message, G_PRIORITY_DEFAULT, p->cancel, received, r);
}

/* This device's Pi-hole: phi-pihole logs in and gives the answer */

static void
helped (GObject *process, GAsyncResult *result, gpointer data)
{
  Pihole *p = data;
  g_autoptr (GError) error = NULL;
  g_autoptr (JsonParser) parser = json_parser_new ();
  g_autofree char *out = NULL;
  JsonNode *root;

  g_subprocess_communicate_utf8_finish (G_SUBPROCESS (process), result, &out, NULL, &error);
  if (g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED))
    return;
  if (error || !g_subprocess_get_successful (G_SUBPROCESS (process)) || !out
      || !json_parser_load_from_data (parser, out, -1, NULL) || !(root = json_parser_get_root (parser)))
    {
      done (p, NULL, NO_LOCAL);
      return;
    }
  /* the parts of the page's answer come together */
  if (p->question == ASK_PADD && p->detailed)
    {
      gboolean taken = TRUE;
      for (Ask ask = ASK_PADD; taken && ask <= ASK_CLIENTS; ask++)
        taken = take (p, ask, at (root, parts[ask], NULL));
      done (p, taken ? g_steal_pointer (&p->coming) : NULL, taken ? NULL : NO_LOCAL);
    }
  else
    answered (p, p->question, 200, root);
}

static GSubprocess *
helper_new (const char *word, const char *number)
{
  return g_subprocess_new (G_SUBPROCESS_FLAGS_STDOUT_PIPE | G_SUBPROCESS_FLAGS_STDERR_SILENCE, NULL,
                           "sudo", "-n", HELPER, word, number, NULL);
}

static void
run_helper (Pihole *p, Ask ask)
{
  g_autofree char *seconds = p->seconds ? g_strdup_printf ("%d", p->seconds) : NULL;
  gboolean pause = ask == ASK_BLOCKING && !p->on && seconds;
  g_autoptr (GSubprocess) process = helper_new (ask == ASK_QUERIES ? "queries"
                                                : ask == ASK_PADD  ? (p->detailed ? "page" : "padd")
                                                : p->on            ? "enable"
                                                : pause            ? "pause"
                                                                   : "disable",
                                                pause ? seconds : NULL);
  if (process)
    g_subprocess_communicate_utf8_async (process, NULL, p->cancel, helped, p);
  else
    done (p, NULL, NO_LOCAL);
}

static void
begin (Pihole *p, Ask ask)
{
  p->busy = TRUE;
  p->logged_in = FALSE;
  p->question = ask;
  if (p->config.kind == PIHOLE_LOCAL)
    run_helper (p, ask);
  else
    send_request (p, ask);
}

void
pihole_fetch (Pihole *p, gboolean details)
{
  if (p->busy)
    {
      /* the answer on its way will do, unless it lacks them */
      p->next_details = p->next_details || (details && !p->detailed);
      return;
    }
  p->next_details = FALSE;
  p->detailed = details;
  begin (p, ASK_PADD);
}

void
pihole_fetch_queries (Pihole *p)
{
  p->next_queries = p->busy;
  if (!p->busy)
    begin (p, ASK_QUERIES);
}

void
pihole_set_blocking (Pihole *p, gboolean on, int seconds)
{
  if (!p->stats)
    return;
  p->stats->blocking = on;
  p->back_on = !on && seconds ? g_get_monotonic_time () + seconds * G_USEC_PER_SEC : 0;
  p->on = on;
  p->seconds = on ? 0 : seconds;
  p->next_switch = p->busy;
  if (!p->busy)
    begin (p, ASK_BLOCKING);
  p->changed (p->data);
}

/* The blocklists: this takes minutes, beside the other questions */

static void
lists_updated (Pihole *p, PiholeLists how)
{
  p->lists = how;
  pihole_fetch (p, TRUE);
  p->changed (p->data);
}

static void
lists_helped (GObject *process, GAsyncResult *result, gpointer data)
{
  g_autoptr (GError) error = NULL;
  gboolean well = g_subprocess_wait_check_finish (G_SUBPROCESS (process), result, &error);

  if (!g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED))
    lists_updated (data, well ? LISTS_IDLE : LISTS_FAILED);
}

static void
lists_received (GObject *session, GAsyncResult *result, gpointer data)
{
  Request *r = data;
  g_autoptr (GError) error = NULL;
  g_autoptr (GBytes) body = soup_session_send_and_read_finish (SOUP_SESSION (session), result, &error);
  guint status = soup_message_get_status (r->message);

  if (!g_error_matches (error, G_IO_ERROR, G_IO_ERROR_CANCELLED))
    lists_updated (r->p, status == 403              ? LISTS_NOT_ALLOWED
                         : error || status != 200 ? LISTS_FAILED
                                                  : LISTS_IDLE);
  g_object_unref (r->message);
  g_free (r);
}

void
pihole_update_lists (Pihole *p)
{
  if (p->lists == LISTS_UPDATING)
    return;
  p->lists = LISTS_FAILED;
  if (p->config.kind == PIHOLE_LOCAL)
    {
      g_autoptr (GSubprocess) process = helper_new ("lists", NULL);
      if (process)
        {
          p->lists = LISTS_UPDATING;
          g_subprocess_wait_check_async (process, p->cancel, lists_helped, p);
        }
    }
  else
    {
      g_autofree char *url = g_strconcat (p->base, "/api/action/gravity", NULL);
      SoupMessage *message = soup_message_new ("POST", url);
      if (message)
        {
          /* it may say nothing for a while */
          g_autoptr (SoupSession) session = new_session (300);
          Request *r = g_new0 (Request, 1);
          r->p = p;
          r->message = message;
          if (p->sid)
            soup_message_headers_append (soup_message_get_request_headers (message), "X-FTL-SID", p->sid);
          if (p->config.self_signed)
            g_signal_connect (message, "accept-certificate", G_CALLBACK (accept_certificate), NULL);
          p->lists = LISTS_UPDATING;
          soup_session_send_and_read_async (session, message, G_PRIORITY_DEFAULT, p->cancel, lists_received, r);
        }
    }
  p->changed (p->data);
}

PiholeLists
pihole_lists (Pihole *p)
{
  return p->lists;
}

void
pihole_retry_login (Pihole *p)
{
  p->refused = FALSE;
}

const PiholeStats *
pihole_stats (Pihole *p)
{
  return p->stats;
}

const PiholeDetails *
pihole_details (Pihole *p)
{
  return p->details;
}

GPtrArray *
pihole_queries (Pihole *p)
{
  return p->queries;
}

int
pihole_paused (Pihole *p)
{
  gint64 left = p->back_on - g_get_monotonic_time ();
  return p->back_on ? MAX (left / G_USEC_PER_SEC, 0) + 1 : 0;
}

const PiholeConfig *
pihole_config (Pihole *p)
{
  return &p->config;
}

const char *
pihole_error (Pihole *p)
{
  return p->error;
}

gboolean
pihole_unreachable (Pihole *p)
{
  return p->error == p->unreachable;
}

/* The address up to the API: "pi.hole" and what the browser shows on the
 * admin page will do. */
char *
pihole_base_url (const char *address)
{
  static const char *const ends[] = { "/admin/login", "/admin", "/api" };
  char *url = g_strdup (address);
  int length = 0;

  /* a phone's keyboard puts a space after a "." and a ":" */
  for (const char *c = address; *c; c++)
    if (!g_ascii_isspace (*c))
      url[length++] = *c;
  url[length] = '\0';

  if (!strstr (url, "://"))
    {
      char *with = g_strconcat ("http://", url, NULL);
      g_free (url);
      url = with;
    }
  url[strcspn (url, "?#")] = '\0';
  while (g_str_has_suffix (url, "/"))
    url[strlen (url) - 1] = '\0';
  for (guint i = 0; i < G_N_ELEMENTS (ends); i++)
    if (g_str_has_suffix (url, ends[i]))
      {
        url[strlen (url) - strlen (ends[i])] = '\0';
        break;
      }
  return url;
}

Pihole *
pihole_new (const PiholeConfig *config, PiholeChanged changed, gpointer data)
{
  Pihole *p = g_new0 (Pihole, 1);

  p->config.name = g_strdup (config->name);
  p->config.address = g_strdup (config->address);
  p->config.secret = g_strdup (config->secret);
  p->config.kind = config->kind;
  p->config.self_signed = config->self_signed;
  p->changed = changed;
  p->data = data;
  p->base = pihole_base_url (config->address);
  p->unreachable = g_strdup_printf (UNREACHABLE, p->base);
  p->cancel = g_cancellable_new ();
  p->session = new_session (10);
  return p;
}

void
pihole_free (Pihole *p)
{
  g_cancellable_cancel (p->cancel);
  if (p->sid)
    {
      /* log out; the program may be about to end, so wait for it, briefly */
      g_autofree char *url = g_strconcat (p->base, "/api/auth", NULL);
      g_autoptr (SoupMessage) message = soup_message_new ("DELETE", url);
      g_autoptr (SoupSession) session = new_session (2);
      soup_message_headers_append (soup_message_get_request_headers (message), "X-FTL-SID", p->sid);
      if (p->config.self_signed)
        g_signal_connect (message, "accept-certificate", G_CALLBACK (accept_certificate), NULL);
      g_bytes_unref (soup_session_send_and_read (session, message, NULL, NULL));
    }
  g_object_unref (p->session);
  g_object_unref (p->cancel);
  stats_free (p->stats);
  stats_free (p->coming);
  details_free (p->details);
  details_free (p->coming_details);
  g_clear_pointer (&p->queries, g_ptr_array_unref);
  g_free (p->sid);
  g_free (p->base);
  g_free (p->unreachable);
  g_free (p->config.name);
  g_free (p->config.address);
  g_free (p->config.secret);
  g_free (p);
}
