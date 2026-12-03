#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3

get_qemu()
{
    echo OK
}

do_configure()
{
    do_start
    return 0
}

do_start()
{
    return 0
}

do_stop()
{
    return 0
}

do_help()
{
cat <<EOF
   --emulator="${EMULATOR}"
     Specify which to use the emulator, by default QEMU.

EOF
}
