#include "titlebar.h"

#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

#include "icon.h"
#include "util/log.h"

static const char *const sc_ika_titlebar_names[SC_IKA_TITLEBAR_BUTTON_COUNT] = {
    [SC_IKA_TITLEBAR_MINIMIZE] = "hide",
    [SC_IKA_TITLEBAR_BACK] = "back",
};

// In the order of the images: the window has the focus, has not, the pointer
// is over the button, the button is held down
enum sc_ika_titlebar_state {
    SC_IKA_TITLEBAR_ACTIVE,
    SC_IKA_TITLEBAR_INACTIVE,
    SC_IKA_TITLEBAR_PRELIGHT,
    SC_IKA_TITLEBAR_PRESSED,
};

static const char *const sc_ika_titlebar_states[SC_IKA_TITLEBAR_STATE_COUNT] = {
    "active", "inactive", "prelight", "pressed",
};

static SDL_Surface *
sc_ika_titlebar_load(const char *dir, const char *name, const char *state) {
    char path[4096];
    int n = snprintf(path, sizeof(path), "%s/%s-%s.png", dir, name, state);
    if (n < 0 || (size_t) n >= sizeof(path)) {
        return NULL;
    }
    SDL_Surface *image = sc_icon_load_path(path);
    if (!image) {
        LOGW("Title bar: could not load %s", path);
    }
    return image;
}

// The width of one of the theme's images, 0 if it has none
static int
sc_ika_titlebar_width(const char *dir, const char *name) {
    char path[4096];
    int n = snprintf(path, sizeof(path), "%s/%s-active.png", dir, name);
    if (n < 0 || (size_t) n >= sizeof(path) || access(path, R_OK)) {
        return 0;
    }
    SDL_Surface *image = sc_icon_load_path(path);
    if (!image) {
        return 0;
    }
    int w = image->w;
    sc_icon_destroy(image);
    return w;
}

// The bar's colour: the middle of the theme's title image
static bool
sc_ika_titlebar_load_color(const char *dir, const char *state,
                           uint8_t color[3]) {
    SDL_Surface *image = sc_ika_titlebar_load(dir, "title-3", state);
    if (!image) {
        return false;
    }
    uint8_t a;
    bool ok = SDL_ReadSurfacePixel(image, image->w / 2, image->h / 2,
                                   &color[0], &color[1], &color[2], &a);
    sc_icon_destroy(image);
    return ok;
}

void
sc_ika_titlebar_init(struct sc_ika_titlebar *tb) {
    *tb = (struct sc_ika_titlebar) {
        .active = true,
        .hover = SC_IKA_TITLEBAR_NONE,
        .pressed = SC_IKA_TITLEBAR_NONE,
    };

    const char *dir = getenv("IKA_TITLE_BAR");
    if (!dir || !*dir) {
        return;
    }

    if (!sc_ika_titlebar_load_color(dir, "active", tb->color[0])
            || !sc_ika_titlebar_load_color(dir, "inactive", tb->color[1])) {
        goto error;
    }
    for (int b = 0; b < SC_IKA_TITLEBAR_BUTTON_COUNT; ++b) {
        for (int s = 0; s < SC_IKA_TITLEBAR_STATE_COUNT; ++s) {
            SDL_Surface *image =
                sc_ika_titlebar_load(dir, sc_ika_titlebar_names[b],
                                     sc_ika_titlebar_states[s]);
            if (!image) {
                goto error;
            }
            tb->images[b][s] = image;
        }
    }

    // The buttons are as high as the bar, and as wide as the first one
    tb->height_px = tb->images[0][0]->h;
    tb->button_width_px = tb->images[0][0]->w;
    tb->edge_px = sc_ika_titlebar_width(dir, "left");
    tb->corner_px = sc_ika_titlebar_width(dir, "bottom-left");
    LOGI("Title bar: %d pixels high, from %s", tb->height_px, dir);
    return;

error:
    LOGW("Title bar: not drawn, with the window manager's instead");
    sc_ika_titlebar_destroy(tb);
    tb->height_px = 0;
}

static void
sc_ika_titlebar_destroy_textures(struct sc_ika_titlebar *tb) {
    for (int b = 0; b < SC_IKA_TITLEBAR_BUTTON_COUNT; ++b) {
        for (int s = 0; s < SC_IKA_TITLEBAR_STATE_COUNT; ++s) {
            if (tb->textures[b][s]) {
                SDL_DestroyTexture(tb->textures[b][s]);
                tb->textures[b][s] = NULL;
            }
        }
    }
    tb->renderer = NULL;
}

void
sc_ika_titlebar_destroy(struct sc_ika_titlebar *tb) {
    sc_ika_titlebar_destroy_textures(tb);
    for (int b = 0; b < SC_IKA_TITLEBAR_BUTTON_COUNT; ++b) {
        for (int s = 0; s < SC_IKA_TITLEBAR_STATE_COUNT; ++s) {
            if (tb->images[b][s]) {
                sc_icon_destroy(tb->images[b][s]);
                tb->images[b][s] = NULL;
            }
        }
    }
}

// Minimize, then Back at the right end, as the window manager's Minimize and
// Close
static SDL_FRect
sc_ika_titlebar_button_rect(const struct sc_ika_titlebar *tb, int w,
                            enum sc_ika_titlebar_button button) {
    int from_right = SC_IKA_TITLEBAR_BUTTON_COUNT - button;
    return (SDL_FRect) {
        .x = w - from_right * tb->button_width_px,
        .y = 0,
        .w = tb->button_width_px,
        .h = tb->height_px,
    };
}

enum sc_ika_titlebar_button
sc_ika_titlebar_button_at(const struct sc_ika_titlebar *tb, int w, float x,
                          float y) {
    if (!sc_ika_titlebar_enabled(tb) || y < 0 || y >= tb->height_px) {
        return SC_IKA_TITLEBAR_NONE;
    }
    for (int b = 0; b < SC_IKA_TITLEBAR_BUTTON_COUNT; ++b) {
        if (b == SC_IKA_TITLEBAR_MINIMIZE && tb->no_minimize) {
            continue;
        }
        SDL_FRect r = sc_ika_titlebar_button_rect(tb, w, b);
        if (x >= r.x && x < r.x + r.w) {
            return b;
        }
    }
    return SC_IKA_TITLEBAR_NONE;
}

static SDL_Texture *
sc_ika_titlebar_texture(struct sc_ika_titlebar *tb, SDL_Renderer *renderer,
                        enum sc_ika_titlebar_button button,
                        enum sc_ika_titlebar_state state) {
    if (tb->renderer != renderer) {
        sc_ika_titlebar_destroy_textures(tb);
        tb->renderer = renderer;
    }
    SDL_Texture **texture = &tb->textures[button][state];
    if (!*texture) {
        *texture = SDL_CreateTextureFromSurface(renderer,
                                                tb->images[button][state]);
        if (!*texture) {
            LOGW("Title bar: could not create texture: %s", SDL_GetError());
        }
    }
    return *texture;
}

void
sc_ika_titlebar_render(struct sc_ika_titlebar *tb, SDL_Renderer *renderer,
                       int w) {
    tb->dirty = false;
    if (!sc_ika_titlebar_enabled(tb)) {
        return;
    }

    const uint8_t *color = tb->color[tb->active ? 0 : 1];
    SDL_SetRenderDrawBlendMode(renderer, SDL_BLENDMODE_NONE);
    SDL_SetRenderDrawColor(renderer, color[0], color[1], color[2], 0xFF);
    SDL_FRect bar = {0, 0, w, tb->height_px};
    SDL_RenderFillRect(renderer, &bar);

    for (int b = 0; b < SC_IKA_TITLEBAR_BUTTON_COUNT; ++b) {
        if (b == SC_IKA_TITLEBAR_MINIMIZE && tb->no_minimize) {
            continue;
        }
        enum sc_ika_titlebar_state state =
              tb->pressed == b && tb->hover == b ? SC_IKA_TITLEBAR_PRESSED
            : tb->hover == b && tb->pressed == SC_IKA_TITLEBAR_NONE
                                                 ? SC_IKA_TITLEBAR_PRELIGHT
            : tb->active ? SC_IKA_TITLEBAR_ACTIVE
                         : SC_IKA_TITLEBAR_INACTIVE;
        SDL_Texture *texture = sc_ika_titlebar_texture(tb, renderer, b, state);
        if (texture) {
            SDL_FRect r = sc_ika_titlebar_button_rect(tb, w, b);
            SDL_RenderTexture(renderer, texture, NULL, &r);
        }
    }
}
