# The native library calls these classes and their methods by name.
-keep class com.freerdp.freerdpcore.services.LibFreeRDP { *; }
-keep class com.freerdp.freerdpcore.services.LibFreeRDP$* { *; }
-keep class com.freerdp.freerdpcore.application.** { *; }
-keep class com.freerdp.freerdpcore.domain.** { *; }
# libtrixie-fb.so calls DirectDisplay.onState by name.
-keepclassmembers class com.freerdp.freerdpcore.presentation.DirectDisplay {
    private void onState(int, int, int);
    native <methods>;
}
# The app starts BarGuard's main() by name, as root (app_process).
-keep class com.freerdp.freerdpcore.presentation.BarGuard {
    public static void main(java.lang.String[]);
}
