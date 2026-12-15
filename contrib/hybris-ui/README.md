Window buffers for libhybris
============================

libhybris in the container loads the phone's own OpenGL ES driver
(`core/gpu`, `trixie-hybris-build`). To draw into a window the driver needs
buffers of Android's, which libhybris allocates in one of two ways: through
the device's gralloc module, which an Android up to 7 has, or through
`libui_compat_layer.so`, a library of Halium's Android. A stock Android has
no such library, and from Android 8 on often no gralloc module either: its
allocator is a service, reached through binder.

`trixie-ui-compat.c` is that library for a stock Android: the six functions
libhybris asks it for, made of `AHardwareBuffer` (Android 8, API 26):

    graphic_buffer_allocator_allocate   AHardwareBuffer_allocate, and the
                                        buffer's handle for the driver
    graphic_buffer_allocator_free       AHardwareBuffer_release
    graphic_buffer_mapper_lock, _unlock AHardwareBuffer_lock, _unlock: where
                                        libhybris reads a frame to copy it
                                        into the window
    graphic_buffer_mapper_import_buffer AHardwareBuffer_createFromHandle
                                        (Android 10), for a buffer another
                                        process made; nothing uses it yet

It is an Android library (bionic), loaded by libhybris's linker like the
driver. `AHardwareBuffer_getNativeHandle` and `_createFromHandle` are in
Android's `libnativewindow.so` for vendor code and not in the NDK's list, so
the library looks them up as it is loaded.

    contrib/hybris-ui/build.sh NDK

builds it into `app/src/main/assets/bin/<arch>/`, from where the app brings
it to the device with its other programs. A 64-bit Android also runs 32-bit
containers, whose libhybris loads Android's 32-bit libraries, so the 64-bit
app carries the 32-bit build too, as `libui_compat_layer32.so`. `core/gpu`
copies the one of the container's word size to the
container's `/usr/local/lib/hybris-android/` at each start on Android 8 and
newer, the first folder `trixie-hybris-build`'s libhybris looks in, and
mounts `/dev/binderfs` there (Android 11 and newer keep the binder devices
in it), through which Android's allocator is reached.
