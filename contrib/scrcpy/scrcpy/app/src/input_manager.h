#ifndef SC_INPUTMANAGER_H
#define SC_INPUTMANAGER_H

#include "common.h"

#include <stdbool.h>
#include <stdint.h>
#include <SDL3/SDL_events.h>
#include <SDL3/SDL_keycode.h>

#include "controller.h"
#include "file_pusher.h"
#include "ika/gamepad_focus.h"
#include "options.h"
#include "trait/gamepad_processor.h"
#include "trait/key_processor.h"
#include "trait/mouse_processor.h"

struct sc_input_manager {
    struct sc_controller *controller;
    struct sc_file_pusher *fp;
    struct sc_screen *screen;

    struct sc_key_processor *kp;
    struct sc_mouse_processor *mp;
    struct sc_gamepad_processor *gp;
    // Ika: the keyboard as a gamepad (--gamekb), or NULL
    struct sc_keyboard_gamepad *kg;
    // Ika: passes the gamepads only while the window has the focus, or NULL
    struct sc_gamepad_focus *gf;

    bool camera;

    struct sc_mouse_bindings mouse_bindings;
    bool legacy_paste;
    bool clipboard_autosync;

    uint16_t sdl_shortcut_mods;

    // Ika: left clicks and drags are sent as a finger (IKA_TOUCH), for games
    // that ignore the mouse
    bool touch_mode;

    bool vfinger_down;
    bool vfinger_invert_x;
    bool vfinger_invert_y;

    // Trixie.apk: two fingers pinch the app (Ctrl and the wheel): whether
    // they are down, between which point, and how far apart, in the
    // device's pixels
    bool pinch_down;
    bool touch_click; // Trixie.apk: the left button is a finger's
    // Trixie.apk: the fingers on the window, and where the last one was, in the
    // window (sc_input_manager_is_touch_motion)
    unsigned fingers_down;
    SDL_TouchID finger_device;
    bool finger_at_set;
    SDL_FPoint finger_at;
    struct sc_point pinch_center;
    float pinch_span;
    bool pinch_vertical;
    uint16_t display_dpi;

    uint8_t mouse_buttons_state; // OR of enum sc_mouse_button values

    // Tracks the number of identical consecutive shortcut key down events.
    // Not to be confused with event->repeat, which counts the number of
    // system-generated repeated key presses.
    unsigned key_repeat;
    SDL_Keycode last_keycode;
    uint16_t last_mod;

    uint64_t next_sequence; // used for request acknowledgements

    bool disconnected;

    // Ika: the last key pressed drove the keyboard gamepad, so the text it
    // produces is not typed
    bool kg_took_key;
};

struct sc_input_manager_params {
    struct sc_controller *controller;
    struct sc_file_pusher *fp;
    struct sc_screen *screen;
    struct sc_key_processor *kp;
    struct sc_mouse_processor *mp;
    struct sc_gamepad_processor *gp;
    struct sc_keyboard_gamepad *kg;
    struct sc_gamepad_focus *gf;
    bool camera;

    struct sc_mouse_bindings mouse_bindings;
    bool legacy_paste;
    bool clipboard_autosync;
    uint8_t shortcut_mods; // OR of enum sc_shortcut_mod values
    uint16_t display_dpi; // Trixie.apk: the new display's density, 0 unknown
};

void
sc_input_manager_init(struct sc_input_manager *im,
                      const struct sc_input_manager_params *params);

void
sc_input_manager_handle_event(struct sc_input_manager *im,
                              const SDL_Event *event);

// Press and release Android's Back (Trixie.apk: the window's Close button).
// Nothing without control of the device.
void
sc_input_manager_press_back(struct sc_input_manager *im);

#endif
