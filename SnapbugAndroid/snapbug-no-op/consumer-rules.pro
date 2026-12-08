# Snapbug SDK public API (no-op variant — same surface as debug)
-keep class io.snapbug.sdk.Snapbug { *; }
-keep class io.snapbug.sdk.Snapbug$Companion { *; }
-keep class io.snapbug.sdk.SnapbugConfiguration { *; }
-keep class io.snapbug.sdk.SnapbugConnectionState { *; }
-keep class io.snapbug.sdk.SnapbugConnectionState$* { *; }
-keep interface io.snapbug.sdk.SnapbugPlugin { *; }
-keep interface io.snapbug.sdk.SnapbugPluginFactory { *; }
-keep class io.snapbug.sdk.SnapbugPluginConfig { *; }

# Keep all plugin factories (installed by name)
-keep class * implements io.snapbug.sdk.SnapbugPluginFactory { *; }
-keep class * implements io.snapbug.sdk.SnapbugPlugin { *; }

# Bridge API (Flutter, React Native)
-keep class io.snapbug.sdk.bridge.SnapbugBridgeMessageListener { *; }
-keep class io.snapbug.sdk.bridge.SnapbugBridgeConnectionListener { *; }

# kotlinx-serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.snapbug.sdk.**$$serializer { *; }
-keepclassmembers class io.snapbug.sdk.** {
    *** Companion;
}
-keepclasseswithmembers class io.snapbug.sdk.** {
    kotlinx.serialization.KSerializer serializer(...);
}
