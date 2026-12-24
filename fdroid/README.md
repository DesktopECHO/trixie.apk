F-Droid
=======

`com.desktopecho.trixie.yml` is the build recipe F-Droid needs for Trixie.apk,
for its metadata repository (https://gitlab.com/fdroid/fdroiddata, as
`metadata/com.desktopecho.trixie.yml`). FreeRDP's source is a git submodule
of this repository (`submodules: true`). The store
listing (descriptions, screenshots, the changes of each version) is in
`fastlane/metadata/android` at the top of this repository, where F-Droid
reads it from each release's commit.

fdroiddata wants the full hash of the release's commit as `commit:`. A commit
cannot hold its own hash, so here it is the tag: put the hash in the copy that
goes there (`git rev-parse 2.0.2^{commit}`).

F-Droid builds the app from the release's tag. The repository carries none
of the programs and libraries in the app (`.gitignore` keeps them out):
the recipe builds them all from source with `contrib/build-all.sh`, which
runs the scripts that make them (`contrib/*/build.sh`), with NDK r28c, and
then builds the APK with Gradle. `contrib/trixie-init/build.sh` makes the
container's init system as a Debian package without Debian's tools, and the
same package each time.
The scripts run in the recipe's `build:` step, after F-Droid's scanner has
checked the source for binaries: in `prebuild:` the scanner would find the
programs they make. `scandelete:` removes `contrib/image` before the scan:
it holds what goes into the Debian image, not the APK. `rm:` removes the
pictures of FreeRDP's own tests, which are not built: the scanner warns about
each of them. F-Droid's build image
has no C compiler and no xz: the recipe's `sudo:` step installs them, with
the other tools the scripts use, and Debian's cross compilers, which build
the libraries for the container's programs (`contrib/libs/build.sh`). Each
script downloads its sources at fixed versions and checks them against
their SHA-256. Go, for initd, is Debian's (`golang-go`).

A new version needs its tag, `versionCode` and `versionName` in
`app/build.gradle`, the same version as `VERSION` in
`app/src/main/assets/env/cli.sh` (what `trixie help` prints) and in
`contrib/trixie-init/build.sh` (the init package's own),
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`,
a new entry under `Builds` here (F-Droid adds it by itself once the app
is listed: `UpdateCheckMode: Tags`), the SHA-256 of the release's two
images (`trixie.tar.xz`, `trixie32.tar.xz`) in `trusted_digest` in
`app/src/main/assets/env/cli.sh`, as the app installs only those, and its
release APK made as "The release APK" below says.

The recipe has been built with `fdroid build --on-server --test` in F-Droid's
own build image (`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie`,
Debian 13), as fdroiddata's CI job runs it, with the NDK installed by
fdroidserver and the `sudo:` lines run as F-Droid's build server runs them:
the scanner passed and every part built.

The release APK
---------------

F-Droid publishes the release's own `trixie.apk`, signed with the project's
key, when its build of the same commit is the same APK apart from the
signature (the recipe's `Binaries:` and `AllowedAPKSigningKeys:`). So the
`trixie.apk` of every release is the APK that F-Droid's build makes, signed:

1. Build the release's commit with `fdroid build --on-server --test` in
   `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie`, as above.
   The unsigned APK is `tmp/com.desktopecho.trixie_<versionCode>.apk`. Do not
   build it with an NDK for macOS or Windows, or from programs built
   elsewhere: the NDK's clang for Linux makes other code (each library's
   `.comment` says `+bolt, +mlgo` there), and the build's folders end up in
   FreeRDP's libraries, so such an APK never matches.
2. Sign it with `apksigner sign --alignment-preserved`, and nothing else:
   no `zipalign`, as Gradle's APK is aligned already. Without
   `--alignment-preserved`, apksigner aligns the entries again (it moved 852
   of them by 8 to 16 bytes in 1.2.1), and F-Droid's check, which copies the
   signature onto its own unsigned build, fails.
3. Before uploading, check it as F-Droid will: fdroidserver's
   `common.verify_apks(signed_apk, unsigned_apk, tmp_dir)` must return
   `None`, and `apksigner verify --print-certs` must give the certificate
   digest in `AllowedAPKSigningKeys:`.
4. Upload it to the release as `trixie.apk`.
