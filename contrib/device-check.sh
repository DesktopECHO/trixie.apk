#!/system/bin/sh
# device-check.sh: looks for what a running Trixie should not have. Run it as
# root on the device, after an install and after stopping and starting Trixie:
#
#     adb push contrib/device-check.sh /data/local/tmp/
#     adb shell su -c 'sh /data/local/tmp/device-check.sh'
#
# It only reads. A line "BAD: ..." for each thing found, and the exit status
# is 1 if there is any.

F=/data/data/com.desktopecho.trixie/files
B=$F/bin/busybox
bad=0
bad() { echo "BAD: $*"; bad=1; }

# One container: its init, as the app looks for it.
inits=" $($B grep -lx initd /proc/[0-9]*/comm 2>/dev/null | $B cut -d/ -f3 | $B tr '\n' ' ')"
set -- $inits
[ $# -gt 0 ] || { echo "Trixie is not running"; exit 1; }
[ $# -eq 1 ] || bad "$# containers run: initd is$inits"
P=$1
R=/proc/$P/root
echo "Android $(getprop ro.build.version.release), kernel $($B uname -r), container init $P"

# Nothing is mounted twice at one place in the container's mount namespace.
# "/" is, on an Android that starts from a ramdisk.
twice=$($B awk '{ print $5 }' "/proc/$P/mountinfo" | $B sort | $B uniq -c |
    $B awk '$1 > 1 && $2 != "/" { printf "%s%s (%d times)", s, $2, $1; s = ", " }')
[ -z "$twice" ] || bad "mounted more than once: $twice"

# What is mounted in the container is not shared with Android's namespaces,
# and no copy of it is left in the container's own folder by an earlier start.
for m in / /dev; do
    $B awk -v m="$m" '$5 == m && / shared:/ { f = 1 } END { exit !f }' "/proc/$P/mountinfo" &&
        bad "$m of the container is shared with Android's mount namespaces"
done
left=$($B grep -c '/com.desktopecho.trixie/files/debian/[^ ]* ' /proc/1/mountinfo)
[ "$left" -eq 0 ] || bad "$left mounts are left in $F/debian"

# Android's own /apex is whole there (libhybris needs the C library in it).
# Read outside the container, as its processes see only their own root.
lost=
for m in $($B awk '$5 ~ "^/apex/" { print $5 }' /proc/1/mountinfo); do
    $B awk -v m="$m" '$5 ~ m "$" { f = 1 } END { exit !f }' "/proc/$P/mountinfo" || lost="$lost $m"
done
mode=$(cat "$R/run/gpu/mode" 2>/dev/null)
if $B grep -q ' /apex ' "/proc/$P/mountinfo" && [ -n "$lost" ]; then
    bad "Android's parts missing where Trixie runs:$lost"
fi

# It is not in one of the groups Android gives apps that are not on the screen,
# which get some of the processor's cores and less of their time.
slow=$($B sed -nE 's/^[0-9]+:(cpuset|schedtune|cpu|blkio|freezer):(\/.+)$/\1 \2/p' "/proc/$P/cgroup" | $B tr '\n' ',')
[ -z "$slow" ] || bad "the container is held in Android's group: ${slow%,}"

# The GPU: a driver's test that crashed, and the setting against what is used.
# A crash matters where no driver was left to use: on a Qualcomm phone with
# Turnip, the test of Android's own driver may crash and take nothing away.
[ -z "$mode" ] && $B grep -qiE 'segmentation fault|aborted|bus error' "$R/run/gpu/test.log" 2>/dev/null &&
    bad "a GPU driver's test crashed (/run/gpu/test.log)"
choice=$($B sed -n 's/^GPU_DRIVER="\(.*\)"$/\1/p' "$F/cli.conf")
case "${choice:-auto}" in
auto) ;;
"$mode") ;;
*) bad "the GPU setting is $choice, in use is ${mode:-none}" ;;
esac
found=$(cd "$F/gpu" 2>/dev/null && ls | $B grep -v '^for$' | $B tr '\n' ' ')
echo "GPU: setting ${choice:-auto}, in use ${mode:-none}, works here: ${found:-not known}"

# Programs that ended and were never collected, which pile up behind a bug.
z=$($B awk '$3 == "Z"' /proc/[0-9]*/stat 2>/dev/null | $B wc -l)
[ "$z" -lt 20 ] || bad "$z dead processes were never collected"

[ $bad -eq 0 ] && echo "OK"
exit $bad
