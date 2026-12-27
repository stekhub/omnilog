# The Anthropic SDK, Ktor, Room, Hilt and kotlinx.serialization ship their own consumer rules.

# Compile-time annotations referenced by Guava, not needed at runtime.
-dontwarn com.google.j2objc.annotations.**

# ML Kit creates its component registrars by reflection. Its own rule keeps the classes but not their constructors,
# and without them the barcode scanner crashes in release builds.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
