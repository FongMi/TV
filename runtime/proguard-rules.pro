-dontobfuscate
-keep class com.fongmi.chaquo.** { public *; }
-keep class com.fongmi.quickjs.** { public *; }
-keep class com.fongmi.nodejs.** { public *; }
-keep class com.xunlei.downloadlib.** { public *; }
-keep class com.fongmi.ocr.RuntimeEntry { public *; }
-keep class com.fongmi.silero.RuntimeEntry { public *; }
-keep class ai.onnxruntime.** { *; }
-keepclassmembers class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
