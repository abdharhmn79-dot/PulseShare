# Keep Room entities & DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# Keep ZXing core
-keep class com.google.zxing.** { *; }

# Keep PulseShare protocol models
-keep class com.pulseshare.app.data.model.** { *; }
-keep class com.pulseshare.app.core.protocol.** { *; }

# Preserve coroutine debug metadata safely
-dontwarn kotlinx.coroutines.**
