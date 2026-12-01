# 签到盒 R8 规则。原则：只保留运行期靠反射/序列化查到的符号，其余交给 R8 裁剪。

# ---- kotlinx.serialization ----
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**

# 保留所有 @Serializable 类及其生成的 $$serializer
-keepclassmembers class ** {
    *** Companion;
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.checkinbox.**$$serializer { *; }
-keepclassmembers class com.checkinbox.** {
    *** Companion;
}
-keepclasseswithmembers class com.checkinbox.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- Room ----
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# ---- WebView JS 接口（@JavascriptInterface 走反射）----
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---- 枚举序列化 ----
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ---- 关掉 R8 的噪音告警 ----
-dontwarn org.jetbrains.annotations.**
-dontwarn kotlinx.serialization.**
