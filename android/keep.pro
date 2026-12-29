# Lo que la página llama por su nombre.
-keepclassmembers class com.chomelo.panel.** { @android.webkit.JavascriptInterface <methods>; }
-keepattributes *Annotation*
# JSch carga sus piezas por nombre.
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.**
-repackageclasses a
