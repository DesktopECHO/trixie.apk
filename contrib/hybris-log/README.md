Programs on the phone's GPU driver without libhybris's log
==========================================================

libhybris loads the phone's OpenGL ES driver with Android's own linker, which
it has rebuilt as a library for glibc. On Android the linker keeps an error
for `dlerror()`. libhybris's also prints it, in every program that draws:

    library "libui_compat_layer.so" not found
    dlsym failed: library handle is null
    library "libgui.so" wasn't loaded and RTLD_NOLOAD prevented it
    library "libmaliinstr.so" not found

None of these is a fault. `libui_compat_layer.so` is for Android 8 and newer
(`contrib/hybris-ui`): on an older Android libhybris loads the device's
gralloc module instead. The others are libraries the driver asks for and does
without, such as Mali's own measuring tool.

`libtrixie-hybris.so` has functions named `fprintf()`, `fputs()`, `fputc()`
and `fwrite()`, with which the linker prints. They leave out what a library
in `/usr/lib/hybris/libhybris/linker/` writes to the standard error, and pass
everything else on to glibc. `trixie-gles` lists the library in `LD_PRELOAD`
after `libtrixie-tlspad.so`, for a program it starts and for the whole desktop
session. The app brings it built (`contrib/libs/build.sh`), from
`/usr/local/src/trixie/trixie-hybris.c`, so a container has it without a new
image.

An Android program started in the desktop, as `/system/bin/sh`, loads the
library too, with Android's linker and C library. In a 32-bit one the number
glibc has for `RTLD_NEXT` (-1) asks for the first function of a name instead of
the next, and that is the library's own. The library sees that and asks again
with Android's number (-2); without this it would call itself without end.

To see the lines, start a program without it:

    LD_PRELOAD=/usr/lib/hybris/libtrixie-tlspad.so glxgears

`core/gpu`'s test of the driver does not load it, and what that test prints is
in `/run/gpu/test.log`.
