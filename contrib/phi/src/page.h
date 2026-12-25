/* SPDX-License-Identifier: GPL-3.0-only
 * The menu's page for one or two Pi-holes, in place of a category's programs. */
#pragma once

#include "pihole.h"

#include <gtk/gtk.h>

typedef struct _Page Page;

typedef struct
{
  void (*settings) (gpointer data); /* its button is used */
  void (*refresh) (gpointer data);  /* what it shows is out of date */
  gpointer data;
} PageCalls;

Page *page_new (PageCalls calls);
void page_free (Page *page);
/* for the menu, which may destroy it before the page is freed */
GtkWidget *page_widget (Page *page);
/* sensors: with CPU, memory and temperature */
void page_set (Page *page, Pihole **piholes, int count, gboolean sensors);
/* the numbers, or trouble in their place */
void page_show (Page *page, const char *trouble);
/* asks for what the page shows of Pi-hole number i */
void page_fetch (Page *page, int i);
