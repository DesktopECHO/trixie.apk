F-Droid
=======

`com.desktopecho.trixie.yml` is the build recipe F-Droid needs for Trixie.apk,
for its metadata repository (https://gitlab.com/fdroid/fdroiddata, as
`metadata/com.desktopecho.trixie.yml`). `srclibs/FreeRDP.yml` goes to
`srclibs/` there, unless fdroiddata already has a FreeRDP srclib. The store
listing (descriptions, screenshots, the changes of each version) is in
`fastlane/metadata/android` at the top of this repository, where F-Droid
reads it from each release's commit.

F-Droid builds the app from the release's tag. The repository carries no
programs or libraries for the Android side (`.gitignore` keeps them out):
the recipe builds them all from source with `contrib/build-all.sh`, which
runs the scripts that make them (`contrib/*/build.sh`,
`tools/initd/build.sh`), with NDK r28c, and then builds the APK with Gradle.
The scripts run in the recipe's `build:` step, after F-Droid's scanner has
checked the source for binaries: in `prebuild:` the scanner would find the
programs they make. `scandelete:` removes `contrib/image` before the scan:
it holds what goes into the Debian image, not the APK. F-Droid's build image
has no C compiler and no xz: the recipe's `sudo:` step installs them, with
the other tools the scripts use. Each script downloads its sources at fixed
versions and checks them against their SHA-256; Go, for initd, is
go.dev's 1.27.3, checked the same way.

A new version needs its tag, `versionCode` and `versionName` in
`app/build.gradle`, `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`,
and a new entry under `Builds` here (F-Droid adds it by itself once the app
is listed: `UpdateCheckMode: Tags`).

The recipe has been built with `fdroid build` in F-Droid's own build image
(`registry.gitlab.com/fdroid/fdroidserver:buildserver`, Debian 13), with
the NDK installed by fdroidserver's `install_ndk` and the `sudo:` lines run
as F-Droid's build server runs them: the scanner passed and every part built.
