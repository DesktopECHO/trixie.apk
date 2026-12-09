# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in /home/anton/Android/Sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Run by app_process as root, by name, from the APK (NoImeBar.script)
-keep class com.desktopecho.trixie.NoImeBar {
    public static void main(java.lang.String[]);
}

# Run by app_process as root, by name, from the APK (TrixieLauncher)
-keep class com.desktopecho.trixie.HomeSetter {
    public static void main(java.lang.String[]);
}
