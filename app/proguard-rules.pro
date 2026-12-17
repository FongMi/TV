# TV
-keep class androidx.leanback.widget.** { *; }

-keep class com.fongmi.android.tv.bean.** { *; }

-keep class com.fongmi.android.tv.ui.activity.WebActivity {
  public static boolean openWeb(java.lang.String);
  public static java.lang.String getUserAgent();
}

-keep class androidx.core.content.FileProvider {
  public static android.net.Uri getUriForFile(android.content.Context, java.lang.String, java.io.File);
}

# Gson
-keep class com.google.gson.** { *; }

# OkHttp
-dontwarn okhttp3.**
-keep class okio.** { *; }
-keep class okhttp3.** { *; }

# SLF4J
-keep class org.slf4j.** { *; }

# Kotlin
-keep class kotlin.** { *; }

# region Upnp
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Datatypes and CSV types read the Java type of their values from their generic superclass.
# R8 only keeps the generic signatures of classes that are matched by a keep rule.
-keep,allowshrinking,allowobfuscation class org.jupnp.model.types.AbstractDatatype
-keep,allowshrinking,allowobfuscation class * extends org.jupnp.model.types.AbstractDatatype
-keep,allowshrinking,allowobfuscation class org.jupnp.model.types.csv.CSV
-keep,allowshrinking,allowobfuscation class * extends org.jupnp.model.types.csv.CSV

# SOAPActionProcessorImpl looks up by name if a subclass overrides this method.
-keepclassmembers class * extends org.jupnp.transport.impl.SOAPActionProcessorImpl {
    ** findActionArgumentNode(java.util.List, org.jupnp.model.meta.ActionArgument);
}

# When optimization is enabled, it is essential to preserve the annotations.
-keep @interface org.jupnp.binding.annotations.**

# Uncertain about the reason for the removal of annotations.
# These lines are used to preserve the names of classes, which in turn keeps the annotations intact.
# Since we create the UpnpService via AnnotationLocalServiceBinder.read(Class<?>), it is safe to allow shrinking.
-keepnames @org.jupnp.binding.annotations.UpnpService class **

-keepclassmembers @org.jupnp.binding.annotations.UpnpService class ** {
    public <init>(...);
    @org.jupnp.binding.annotations.UpnpStateVariable <fields>;
    @org.jupnp.binding.annotations.UpnpAction <methods>;
    public <methods>;
    public <fields>;
}

# The annotation is inherited, but the rules above only match classes that declare it.
-keepclassmembers class * extends @org.jupnp.binding.annotations.UpnpService ** {
    public <init>(...);
    @org.jupnp.binding.annotations.UpnpStateVariable <fields>;
    @org.jupnp.binding.annotations.UpnpAction <methods>;
    public <methods>;
    public <fields>;
}

# The fields of state variables that are declared on the class, or on one of its superclasses, are looked up by name.
-keepclassmembers @org.jupnp.binding.annotations.UpnpStateVariables class ** {
    <fields>;
}
-keepclassmembers class * extends @org.jupnp.binding.annotations.UpnpStateVariables ** {
    <fields>;
}

# The getters of objects that are returned by actions are looked up with the names in @UpnpOutputArgument.
-if class * {
    @org.jupnp.binding.annotations.UpnpAction *** *(...);
}
-keep class <2> {
    public *** get*();
    public *** is*();
}

# String-convertible types of state variables are created with their String constructor.
-if class * {
    @org.jupnp.binding.annotations.UpnpStateVariable *** *;
}
-keepclassmembers class <2> {
    public <init>(java.lang.String);
}

# These are only used in annotations, which does not prevent that their members are removed.
-keep,allowobfuscation class * implements org.jupnp.binding.AllowedValueProvider {
    <init>();
}
-keep,allowobfuscation class * implements org.jupnp.binding.AllowedValueRangeProvider {
    <init>();
}

-dontwarn org.osgi.service.component.annotations.Component
-dontwarn org.osgi.service.metatype.annotations.Designate
# endregion

# region Upnp-Support
# These rules extend the rules of org.jupnp.android.

# The simple names of these classes are used as names of XML elements.
-keepnames class * extends org.jupnp.support.model.DIDLObject$Property
-keepnames class * extends org.jupnp.support.lastchange.EventedValue

# Nested classes only have a simple name when the class that contains them is kept.
-if class **$* extends org.jupnp.support.model.DIDLObject$Property
-keep class <1>
-if class org.jupnp.support.model.DIDLObject$Property$*$*
-keep class org.jupnp.support.model.DIDLObject$Property$<1>
-if class **$* extends org.jupnp.support.lastchange.EventedValue
-keep class <1>

# LastChangeParser creates the values with this constructor.
-keepclassmembers class * extends org.jupnp.support.lastchange.EventedValue {
    public <init>(java.util.Map$Entry[]);
}

# DLNAHeader and DLNAAttribute create their subclasses with the default constructor.
-keepclassmembers class * extends org.jupnp.support.model.dlna.message.header.DLNAHeader {
    <init>();
}
-keepclassmembers class * extends org.jupnp.support.model.dlna.DLNAAttribute {
    <init>();
}

# String-convertible types that are declared by the services are created with their String constructor.
-keepclassmembers class org.jupnp.support.model.ProtocolInfo {
    public <init>(java.lang.String);
}
-keepclassmembers class org.jupnp.support.model.ProtocolInfos {
    public <init>(java.lang.String);
}
-keepclassmembers class org.jupnp.model.ServiceReference {
    public <init>(java.lang.String);
}

# The services use these enums in annotations, which does not prevent that their values are removed.
-if @org.jupnp.binding.annotations.UpnpService class org.jupnp.support.**
-keep,allowobfuscation enum org.jupnp.support.model.* {
    public static **[] values();
}

# StateMachineBuilder creates a proxy for the state machine of an AVTransportService. The proxy creates the states that
# are listed in the @States annotation, and calls their methods by name.
-if @org.jupnp.util.statemachine.States interface *
-keep interface * extends org.jupnp.util.statemachine.StateMachine {
    <methods>;
}
-keepclassmembers class * extends org.jupnp.support.avtransport.impl.state.AbstractState {
    public <init>(...);
    public <methods>;
}
# endregion

# Nano
-keep class fi.iki.elonen.** { *; }

# Sardine
-keep class com.thegrizzlylabs.sardineandroid.** { *; }

# TVBus
-keep class com.tvbus.engine.** { *; }

# Zxing QRCode ABI
-keep class com.google.zxing.* { *; }
-keep class com.google.zxing.common.BitMatrix { *; }
-keep class com.google.zxing.common.HybridBinarizer { *; }
-keep class com.google.zxing.qrcode.QRCodeReader { *; }
-keep class com.google.zxing.qrcode.QRCodeWriter { *; }
-keep class com.google.zxing.qrcode.decoder.ErrorCorrectionLevel { *; }
