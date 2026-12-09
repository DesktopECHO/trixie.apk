#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3
#
# The host name: the app's "Host name" setting (Container setup), or without
# one the device's name. Every start gives it to the device (the container
# shares the device's kernel, so it is the container's too) and writes it
# into the container's /etc/hostname and /etc/hosts. Nothing in the
# container sets it.

# The name as a host name may be written: letters, digits and hyphens, at
# most 63, neither first nor last a hyphen.
hostname_value()
{
    local name="${HOST_NAME}"
    [ -n "${name}" ] || name=$(getprop ro.product.device 2>/dev/null)
    name=$(printf '%s' "${name}" | tr ' _' '--' | tr -cd 'A-Za-z0-9-' | sed -e 's/--*/-/g' -e 's/^-//' | cut -c1-63 | sed -e 's/-$//')
    [ -n "${name}" ] || name="Trixie"
    printf '%s' "${name}"
}

# The device's address on the network it reaches the Internet through, or
# 127.0.1.1 while it has none.
hostname_address()
{
    local address
    address=$(ip route get 8.8.8.8 2>/dev/null | sed -n 's/.* src \([0-9.][0-9.]*\).*/\1/p' | head -n 1)
    [ -n "${address}" ] || address="127.0.1.1"
    printf '%s' "${address}"
}

# Writes the name into the container. The address can change from one start
# to the next, and the name with the setting, so the line of /etc/hosts that
# gives the name its address is written anew, in place of the one for the
# name the container had.
hostname_write()
{
    local name="$1" before hosts
    before=$(head -n 1 "${CHROOT_DIR}/etc/hostname" 2>/dev/null | tr -cd 'A-Za-z0-9-')
    [ -n "${before}" ] || before="${name}"
    echo "${name}" > "${CHROOT_DIR}/etc/hostname"
    hosts=$(grep -v -e "^[0-9.]*[[:space:]][[:space:]]*${name}\$" -e "^[0-9.]*[[:space:]][[:space:]]*${before}\$" "${CHROOT_DIR}/etc/hosts" 2>/dev/null)
    printf '%s\n%s\n' "${hosts}" "$(hostname_address) ${name}" > "${CHROOT_DIR}/etc/hosts"
}

do_configure()
{
    msg ":: Configuring ${COMPONENT} ... "
    hostname_write "$(hostname_value)"
    return 0
}

do_start()
{
    local name
    name=$(hostname_value)
    hostname_write "${name}"
    echo "${name}" > /proc/sys/kernel/hostname 2>/dev/null
    return 0
}

do_help()
{
cat <<EOF
   --host-name="${HOST_NAME}"
     The host name of the device and the container. Without one, the device's name.

EOF
}
