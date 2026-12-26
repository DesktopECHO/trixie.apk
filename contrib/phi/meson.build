project('whiskermenu-pi', 'c',
  version: '1.0.2',
  license: 'GPL-3.0-only',
  meson_version: '>= 1.0',
  default_options: ['warning_level=2', 'c_std=gnu11', 'buildtype=debugoptimized'])

deps = [
  dependency('gtk+-3.0', version: '>= 3.24'),
  dependency('gio-unix-2.0'),
  dependency('json-glib-1.0'),
  dependency('libsoup-3.0'),
  dependency('gmodule-2.0'),
]
helpers = get_option('prefix') / 'libexec' / meson.project_name()
# where libtrixie-dialogs.so looks for it, on either architecture
place = get_option('prefix') / 'lib' / meson.project_name()

shared_module('phi', 'src/phi.c', 'src/page.c', 'src/pihole.c',
  c_args: [
    '-DVERSION="@0@"'.format(meson.project_version()),
    '-DHELPER="@0@"'.format(helpers / 'phi-pihole'),
    '-DG_LOG_DOMAIN="phi"',
    '-Wno-unused-parameter',
  ],
  gnu_symbol_visibility: 'hidden',
  dependencies: deps,
  install: true,
  install_dir: place)

install_data('icons/phi.svg', 'icons/phi-paused.svg', 'icons/phi-off.svg',
  install_dir: get_option('datadir') / 'icons' / 'hicolor' / 'scalable' / 'apps')
install_data('src/phi-pihole', install_dir: helpers, install_mode: 'rwxr-xr-x')
install_data('src/sudoers', rename: meson.project_name(), install_dir: '/etc/sudoers.d', install_mode: 'r--r-----')
