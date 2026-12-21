#!/bin/sh
# Trixie.apk (Linux Deploy) Component
# (c) Anton Skshidlevsky <meefik@gmail.com>, GPLv3

[ -n "${USER_NAME}" ] || USER_NAME="root"
[ -n "${USER_PASSWORD}" ] || USER_PASSWORD="changeme"

do_configure()
{
    msg ":: Configuring ${COMPONENT} ... "
    if [ -z "${USER_NAME%aid_*}" ]; then
        echo "Username \"${USER_NAME}\" is reserved."; return 1
    fi

    # The user's full name, which the desktop's menu shows under its search
    # box: the host name, which core/hostname has just written, and which
    # writes it here again when it changes. Its first letter is a capital.
    GECOS_HOST=$(head -n 1 "${CHROOT_DIR}/etc/hostname" | tr -cd 'A-Za-z0-9-' |
        awk '{print toupper(substr($0, 1, 1)) substr($0, 2)}')
    if [ "${USER_NAME}" = "android" ]; then
        GECOS_STRING="${GECOS_HOST}"
    else
        GECOS_NAME=$(echo "${USER_NAME}" | awk '{print toupper(substr($0, 1, 1)) substr($0, 2)}')
        GECOS_STRING="${GECOS_NAME} · ${GECOS_HOST}"
    fi

    # A new user's QTerminal has no menu bar, which older images' settings
    # show: a right-click has "Toggle Menu" to bring it back.
    QTERMINAL_INI="${CHROOT_DIR}/etc/skel/.config/qterminal.org/qterminal.ini"
    if [ -f "${QTERMINAL_INI}" ]; then
        sed -i 's/^MenuVisible=true/MenuVisible=false/' "${QTERMINAL_INI}"
    fi

    if [ "${USER_NAME}" != "root" ]; then
        chroot_exec -u root groupadd "${USER_NAME}" -g 1100
        chroot_exec -u root useradd -c "'${GECOS_STRING}'" -g "${USER_NAME}" -m -s /bin/bash -u 1100 "${USER_NAME}"
        chroot_exec -u root usermod -a -G "${USER_NAME}" "${USER_NAME}"
        # useradd names only a new user: a user the container already had
        # (it came from another device) gets this device's host name here.
        chroot_exec -u root usermod -c "'${GECOS_STRING}'" "${USER_NAME}"
    fi
    # The password, as Install's dialog asked for it: in the settings as
    # b64:BASE64, as it may hold any character; older settings have it as it
    # is. A new container's first start (/etc/trixie/boot) also makes it
    # Pi-hole's, and removes the file it finds it in.
    { printf '%s\n' "${USER_NAME}"; printf '%s\n' "${USER_PASSWORD}"; } |
        chroot_exec /bin/sh -c 'IFS= read -r name; IFS= read -r pw
            case "${pw}" in b64:*) pw=$(printf "%s" "${pw#b64:}" | base64 -d) ;; esac
            printf "%s:%s\n" "${name}" "${pw}" | chpasswd
            if [ ! -f /etc/trixie/first-run-done ]; then
                mkdir -p /var/lib/trixie
                (umask 077; printf "%s" "${pw}" > /var/lib/trixie/first-password)
            fi'
    chroot_exec -u root chown -R "${USER_NAME}:${USER_NAME}" "$(user_home "${USER_NAME}")"
    return 0
}

do_help()
{
cat <<EOF
   --user-name="${USER_NAME}"
     Username that will be created in the container.

   --user-password="${USER_PASSWORD}"
     Password will be assigned to the specified user.

EOF
}
