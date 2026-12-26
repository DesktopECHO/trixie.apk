#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3

[ -n "${DNS}" ] || DNS="auto"

# With no server given (DNS empty or "auto") the container asks its own name
# server, 127.0.0.1, and so does Android, while that one answers; while it
# does not, both ask the network's, or 9.9.9.9 and 149.112.112.112 where the
# network gave none. /usr/local/sbin/trixie-dns in the container sees to it,
# from the first moments of each start on, and says why and how; here it is
# only told which of the two the setting is (/etc/trixie/dns). A container
# without it gets the network's servers, as far as Android tells them.
do_configure()
{
    msg ":: Configuring ${COMPONENT} ... "
    local dns dns_list mode
    if [ -z "${DNS}" -o "${DNS}" = "auto" ]; then
        mode="auto"
        if [ -e "${CHROOT_DIR}/usr/local/sbin/trixie-dns" ]; then
            dns_list="127.0.0.1"
        else
            if [ -n "$(which getprop)" ]; then
                dns=$(getprop net.dns1)
                [ -n "${dns}" ] && dns_list="${dns}"
                dns=$(getprop net.dns2)
                [ -n "${dns}" ] && dns_list="${dns_list} ${dns}"
            fi
            [ -z "${dns_list}" ] && dns_list="9.9.9.9 149.112.112.112"
        fi
    else
        mode="manual"
        dns_list="${DNS}"
    fi
    printf '' > "${CHROOT_DIR}/etc/resolv.conf"
    for dns in ${dns_list}
    do
        echo "nameserver ${dns}" >> "${CHROOT_DIR}/etc/resolv.conf"
    done
    if [ -d "${CHROOT_DIR}/etc/trixie" ]; then
        echo "${mode}" > "${CHROOT_DIR}/etc/trixie/dns"
    fi
    if [ -e "${CHROOT_DIR}/etc/nsswitch.conf" ]; then
        sed -i 's/systemd//g' "${CHROOT_DIR}/etc/nsswitch.conf"
    fi
    return 0
}

# Android's name servers the network's again: trixie-dns had Android ask the
# container's name server, which stops with the container.
dns_release()
{
    [ -e "${CHROOT_DIR}/usr/local/sbin/trixie-dns" ] || return 0
    chroot_exec -u root "/usr/local/sbin/trixie-dns off" >/dev/null 2>&1
    return 0
}

do_start()
{
    do_configure
    if [ -n "${NET_TRIGGER}" ]; then
        msg ":: Starting ${COMPONENT} ... "
        chroot_exec -u root "${NET_TRIGGER} start"
    fi
    return 0
}

do_stop()
{
    dns_release
    if [ -n "${NET_TRIGGER}" ]; then
        msg ":: Stopping ${COMPONENT} ... "
        chroot_exec -u root "${NET_TRIGGER} stop"
    fi
    return 0
}

do_help()
{
cat <<EOF
   --dns="${DNS}"
     IP-address of DNS server, can specify multiple addresses separated by a space.
     Empty: the container's own name server (127.0.0.1), for Android too, and
     the network's servers while that one does not answer.

   --net-trigger="${NET_TRIGGER}"
     Path to a script inside the container to process changes the network.

EOF
}
