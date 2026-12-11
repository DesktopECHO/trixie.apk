#ifndef SC_IKA_TITLEBAR_H
#define SC_IKA_TITLEBAR_H

#include "common.h"

#include <stdbool.h>
#include <SDL3/SDL.h>

/**
 * Trixie.apk: the title bar of an Android app window, drawn by the window
 * itself, for a Back button where the window manager has a Close button.
 *
 * IKA_TITLE_BAR names a folder of the window manager's title bar images, as
 * xfwm4's theme has them (Trixie.apk's scaled theme): title-3-*.png give the
 * bar's colour and its height, hide-*.png the Minimize button (which a
 * portrait screen's windows do not have) and back-*.png
 * (Trixie.apk's own) the Back button, each in its four states (active,
 * inactive, prelight, pressed). The window is borderless; the bar goes across
 * its top, above the content, with Minimize and Back at its right, as the
 * window manager's Minimize and Close. A drag on the rest of the bar moves the
 * window, as the window manager's own title bar does: a maximized window
 * leaves maximize, at 100% x 45% of the desktop in portrait, 50% x 100% in
 * landscape, under the pointer,
 * and one let go at the top of the screen
 * is maximized. The window moves itself (it asks the window manager for each
 * new place): asked to move it, the window manager needs the pointer before
 * it has moved, which a finger on a phone does not leave it time for. A right
 * click on the bar opens the window manager's window menu. The window is
 * resized from edges as wide as the theme's borders (left-*.png), and from
 * corners as large as its bottom corners (bottom-left-*.png).
 */

enum sc_ika_titlebar_button {
    SC_IKA_TITLEBAR_NONE = -1,
    SC_IKA_TITLEBAR_MINIMIZE,
    SC_IKA_TITLEBAR_BACK,
    SC_IKA_TITLEBAR_BUTTON_COUNT,
};

#define SC_IKA_TITLEBAR_STATE_COUNT 4

struct sc_ika_titlebar {
    // In pixels of the images; 0 without a title bar
    int height_px;
    int button_width_px;
    // The resize edges and corners, as the theme's borders (0: not given)
    int edge_px;
    int corner_px;
    SDL_Surface *images[SC_IKA_TITLEBAR_BUTTON_COUNT][SC_IKA_TITLEBAR_STATE_COUNT];
    SDL_Texture *textures[SC_IKA_TITLEBAR_BUTTON_COUNT][SC_IKA_TITLEBAR_STATE_COUNT];
    SDL_Renderer *renderer; // the textures', once made
    uint8_t color[2][3]; // the bar's, active and inactive

    bool active; // the window has the focus
    // No Minimize button: on a portrait screen, as the window manager's own
    // title bars have none there (trixie-screen-fit)
    bool no_minimize;
    enum sc_ika_titlebar_button hover;
    enum sc_ika_titlebar_button pressed;
    // The bar looks different (hover, press, focus): to be drawn again
    bool dirty;
};

// Load the images IKA_TITLE_BAR names. Without it, or if they cannot be
// loaded, the window has no title bar (height_px is 0).
void
sc_ika_titlebar_init(struct sc_ika_titlebar *tb);

void
sc_ika_titlebar_destroy(struct sc_ika_titlebar *tb);

static inline bool
sc_ika_titlebar_enabled(const struct sc_ika_titlebar *tb) {
    return tb->height_px > 0;
}

// The button at (x, y), in pixels from the window's top-left corner, of a
// window w pixels wide; SC_IKA_TITLEBAR_NONE elsewhere in the bar
enum sc_ika_titlebar_button
sc_ika_titlebar_button_at(const struct sc_ika_titlebar *tb, int w, float x,
                          float y);

// Draw the bar across the top of a window w pixels wide (viewport: the window)
void
sc_ika_titlebar_render(struct sc_ika_titlebar *tb, SDL_Renderer *renderer,
                       int w);

#endif
