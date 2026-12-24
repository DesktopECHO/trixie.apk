H.264 from the device's own encoder
===================================

A computer that connects through RDP gets H.264, which xrdp encodes with
x264 on the device's processor. Most devices have an H.264 encoder of their
own. Where it works, xrdp uses that one:

- `trixie-h264` (this folder, built with the NDK by `build.sh`) runs on the
  Android side, started by the app (`core/h264`). `trixie-h264 test` reads
  Android's codec lists (`media_codecs*.xml`), leaves out the software
  encoders, encodes 60 frames of a scrolling 1920x1088 picture with each
  hardware one and names the fastest that gives every frame back, however
  slow. The app runs the test once for each Android and keeps
  what it found; `trixie-h264 serve` then encodes with that encoder for
  whoever connects to `/run/trixie-h264/h264.sock` in the container, and
  `/run/trixie-h264/ok` is there.
- `libtrixie-h264.so` (`trixie-h264.c` in the init component's
  `usr/local/src/trixie`) is in xrdp, as `trixie-xrdp` starts it for other
  computers. It gives the three x264 functions xrdp encodes with: where the
  mark is there, each frame goes to `trixie-h264` through shared memory and
  its H.264 comes back as x264's would (memfd, or on a kernel older
  than 3.17 a file in /dev/shm that is gone once made), Constrained Baseline as x264 makes
  for xrdp. Without the mark, where the encoder does not open at the
  session's size, and from a frame on which `trixie-h264` fails, x264
  encodes, as before.

`touch /etc/noh264` in the container, or `TRIXIE_H264=x264` in xrdp's
environment, keeps x264.

The encoder takes each frame in while it still encodes the one before, so it
no longer waits while xrdp gets the next frame ready: on a slow encoder that
was a third of the time. xrdp then gets a frame's H.264 as it brings the next
frame, and the X server's driver makes up for that (`contrib/xorgxrdp`): each
frame names the frame before's areas too, and one more frame follows the last
change. `libtrixie-h264.so` sees that this frame's picture is the one before's
and only asks `trixie-h264` for the H.264 still in the encoder. `trixie-xrdp`
turns this on (`TRIXIE_H264_AHEAD=1`) where the installed driver has that
change; `TRIXIE_H264_AHEAD=0` in xrdp's environment keeps one frame at a time.
A lone change reaches the computer 7 to 20 ms later this way (RK3288, N200).

Processor time while 1920x1088 scrolls, beyond what the idle device uses,
and the time a frame takes:

| Device | Encoder | x264 | The device's |
| --- | --- | --- | --- |
| OnePlus Nord N200 | c2.qti.avc.encoder | 2.7 cores, 19 ms | 0.55 cores, 30 ms |
| moto e20 | OMX.sprd.h264.encoder | 3.3 cores, 16 ms | 0.6 cores, 24 ms |
| G-Box Q3 | OMX.amlogic.video.encoder.avc | 2.2 cores, 30 ms | 0.3 cores, 31 ms |

On both Fires no encoder opens, and x264 stays.
