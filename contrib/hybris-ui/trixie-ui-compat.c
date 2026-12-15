/*
 * libui_compat_layer.so for a stock Android: the buffer functions libhybris
 * asks Halium's library of this name for, made of the NDK's AHardwareBuffer
 * (Android 8 and newer), so libhybris can give the vendor's EGL driver
 * window buffers where the device has no gralloc HAL module to load.
 */
#include <android/hardware_buffer.h>
#include <android/log.h>
#include <android/rect.h>
#include <dlfcn.h>
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>

typedef const struct native_handle *buffer_handle_t;

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "trixie-ui-compat", __VA_ARGS__)

struct entry {
    struct entry *next;
    buffer_handle_t handle;
    AHardwareBuffer *buffer;
};

/*
 * The two functions that turn a buffer into its handle and back are in
 * libnativewindow.so for vendor code, not in the NDK's list, so they are
 * looked up as the library is loaded.
 */
static const struct native_handle *(*get_native_handle)(const AHardwareBuffer *);
static int (*create_from_handle)(const AHardwareBuffer_Desc *, const struct native_handle *, int32_t,
                                 AHardwareBuffer **);

__attribute__((constructor)) static void lookup(void)
{
    void *lib = dlopen("libnativewindow.so", RTLD_NOW);

    if (lib) {
        get_native_handle = dlsym(lib, "AHardwareBuffer_getNativeHandle");
        create_from_handle = dlsym(lib, "AHardwareBuffer_createFromHandle");
    }
    if (!get_native_handle)
        LOGE("libnativewindow.so has no AHardwareBuffer_getNativeHandle");
}

static struct entry *entries;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

static void remember(buffer_handle_t handle, AHardwareBuffer *buffer)
{
    struct entry *e = malloc(sizeof(*e));

    e->handle = handle;
    e->buffer = buffer;
    pthread_mutex_lock(&lock);
    e->next = entries;
    entries = e;
    pthread_mutex_unlock(&lock);
}

static AHardwareBuffer *find(buffer_handle_t handle, int forget)
{
    AHardwareBuffer *buffer = NULL;
    struct entry **p;

    pthread_mutex_lock(&lock);
    for (p = &entries; *p; p = &(*p)->next) {
        if ((*p)->handle == handle) {
            struct entry *e = *p;

            buffer = e->buffer;
            if (forget) {
                *p = e->next;
                free(e);
            }
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return buffer;
}

int32_t graphic_buffer_allocator_allocate(uint32_t width, uint32_t height, int32_t format,
                                          uint32_t layerCount, uint64_t usage,
                                          buffer_handle_t *handle, uint32_t *stride,
                                          uint64_t graphicBufferId, const char *requestorName)
{
    AHardwareBuffer_Desc desc = {
        .width = width, .height = height, .layers = layerCount ? layerCount : 1,
        .format = (uint32_t)format, .usage = usage,
    };
    AHardwareBuffer_Desc got;
    AHardwareBuffer *buffer = NULL;
    int ret;

    (void)graphicBufferId;
    (void)requestorName;
    if (!get_native_handle)
        return -ENOSYS;
    ret = AHardwareBuffer_allocate(&desc, &buffer);
    if (ret != 0 || !buffer) {
        LOGE("AHardwareBuffer_allocate %ux%u format %d usage 0x%llx: %d", width, height, format,
             (unsigned long long)usage, ret);
        return ret ? ret : -ENOMEM;
    }
    AHardwareBuffer_describe(buffer, &got);
    *handle = get_native_handle(buffer);
    if (stride)
        *stride = got.stride;
    remember(*handle, buffer);
    return 0;
}

static int32_t release(buffer_handle_t handle)
{
    AHardwareBuffer *buffer = find(handle, 1);

    if (!buffer)
        return -EINVAL;
    AHardwareBuffer_release(buffer);
    return 0;
}

int32_t graphic_buffer_allocator_free(buffer_handle_t handle)
{
    return release(handle);
}

int32_t graphic_buffer_mapper_free_buffer(buffer_handle_t handle)
{
    return release(handle);
}

/* A handle another process made: Android 10's AHardwareBuffer_createFromHandle. */
int32_t graphic_buffer_mapper_import_buffer(buffer_handle_t rawHandle, uint32_t width, uint32_t height,
                                            uint32_t layerCount, int32_t format, uint64_t usage,
                                            uint32_t stride, buffer_handle_t *outHandle)
{
    AHardwareBuffer_Desc desc = {
        .width = width, .height = height, .layers = layerCount ? layerCount : 1,
        .format = (uint32_t)format, .usage = usage, .stride = stride,
    };
    AHardwareBuffer *buffer = NULL;
    int ret;

    if (!create_from_handle || !get_native_handle)
        return -ENOSYS;
    ret = create_from_handle(&desc, rawHandle, 1 /* AHARDWAREBUFFER_CREATE_FROM_HANDLE_METHOD_CLONE */, &buffer);
    if (ret != 0 || !buffer)
        return ret ? ret : -ENOMEM;
    *outHandle = get_native_handle(buffer);
    remember(*outHandle, buffer);
    return 0;
}

/* Without the buffer's size there is nothing to describe it to Android with. */
int32_t graphic_buffer_mapper_import_buffer_no_size(buffer_handle_t rawHandle, buffer_handle_t *outHandle)
{
    (void)rawHandle;
    (void)outHandle;
    return -ENOSYS;
}

int32_t graphic_buffer_mapper_lock(buffer_handle_t handle, uint32_t usage, const ARect *bounds,
                                   void **vaddr, int32_t *outBytesPerPixel, int32_t *outBytesPerStride)
{
    AHardwareBuffer *buffer = find(handle, 0);

    if (!buffer)
        return -EINVAL;
    if (outBytesPerPixel)
        *outBytesPerPixel = -1;
    if (outBytesPerStride)
        *outBytesPerStride = -1;
    return AHardwareBuffer_lock(buffer, usage & 0xff, -1, bounds, vaddr);
}

int32_t graphic_buffer_mapper_unlock(buffer_handle_t handle)
{
    AHardwareBuffer *buffer = find(handle, 0);

    if (!buffer)
        return -EINVAL;
    return AHardwareBuffer_unlock(buffer, NULL);
}
