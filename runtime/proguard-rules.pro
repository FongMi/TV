-dontobfuscate
-keep class com.fongmi.chaquo.** { public *; }
-keep class com.fongmi.quickjs.** { public *; }
-keep class com.fongmi.nodejs.** { public *; }
-keep class com.xunlei.downloadlib.** { public *; }
-keep class com.fongmi.ocr.RuntimeEntry { public *; }
-keepclassmembers class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
