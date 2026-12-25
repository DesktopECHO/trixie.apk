/* SPDX-License-Identifier: GPL-3.0-only
 * One Pi-hole, asked over its web API. */
#pragma once

#include <glib.h>

typedef enum
{
  PIHOLE_LOCAL, /* this device's, by phi-pihole */
  PIHOLE_REMOTE,
} PiholeKind;

typedef struct
{
  PiholeKind kind;
  char *name;
  char *address;
  char *secret; /* the password */
  gboolean self_signed;
} PiholeConfig;

typedef struct
{
  gboolean blocking;
  gboolean broken; /* its DNS server does not run */
  gboolean update;
  char *queries, *blocked, *percent, *domains, *version;
  char *cpu, *memory, *temperature;
} PiholeStats;

/* ten minutes */
typedef struct
{
  gint64 time; /* where they start */
  int total, blocked;
} PiholeSpan;

typedef struct
{
  char *name;
  gint64 count;
} PiholeTop;

#define PIHOLE_TOPS 5

/* what only the page shows */
typedef struct
{
  GArray *history; /* of PiholeSpan */
  PiholeTop blocked[PIHOLE_TOPS], clients[PIHOLE_TOPS]; /* fewer: no name */
} PiholeDetails;

typedef struct
{
  gint64 time;
  gboolean blocked;
  char *domain, *client;
} PiholeQuery;

typedef enum
{
  LISTS_IDLE,
  LISTS_UPDATING,
  LISTS_FAILED,
  LISTS_NOT_ALLOWED, /* to an app password */
} PiholeLists;

typedef struct _Pihole Pihole;
typedef void (*PiholeChanged) (gpointer data);

/* changed is called whenever stats or error are other than they were */
Pihole *pihole_new (const PiholeConfig *config, PiholeChanged changed, gpointer data);
void pihole_free (Pihole *p);

/* the stats, and with details those too */
void pihole_fetch (Pihole *p, gboolean details);
void pihole_fetch_queries (Pihole *p);
/* off for this many seconds, or with 0 until it is turned on */
void pihole_set_blocking (Pihole *p, gboolean on, int seconds);
/* has Pi-hole fetch its blocklists again */
void pihole_update_lists (Pihole *p);
PiholeLists pihole_lists (Pihole *p);
/* a refused password is not tried again until this */
void pihole_retry_login (Pihole *p);

/* NULL until there is an answer, or after an error */
const PiholeStats *pihole_stats (Pihole *p);
const PiholeDetails *pihole_details (Pihole *p);
/* the latest ones, newest first: of PiholeQuery */
GPtrArray *pihole_queries (Pihole *p);
/* the seconds until blocking is on again, 0 if nothing turns it on */
int pihole_paused (Pihole *p);
/* NULL if all is well */
const char *pihole_error (Pihole *p);
gboolean pihole_unreachable (Pihole *p);

const PiholeConfig *pihole_config (Pihole *p);
char *pihole_base_url (const char *address);
