# Disable obfuscation (we use Proguard exclusively for optimization)
-dontobfuscate

# Keep `Companion` object fields of serializable classes.
# This avoids serializer lookup through `getDeclaredClasses` as done for named companion objects.
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Keep `serializer()` on companion objects (both default and named) of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects.
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# @Serializable and @Polymorphic are used at runtime for polymorphic serialization.
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault

# -------------------------------------------------------------------------
# KEEPRULES for JSON Layout Serialization
# -------------------------------------------------------------------------
# R8 deletes these classes because they are only instantiated via JSON reflection.
# We must explicitly keep them to ensure the layouts render in Release builds.

-keep class dev.patrickgold.florisboard.ime.text.keyboard.** { *; }
-keep class dev.patrickgold.florisboard.ime.keyboard.KeyData { *; }
-keep class dev.patrickgold.florisboard.ime.keyboard.Case* { *; }

# Started by name through app_process, over loopback adb (ime/phone/HotspotController.kt).
-keep class dev.patrickgold.florisboard.ime.phone.HotspotShell { *; }
