# Bảo vệ class JNI entry point nhưng làm rối toàn bộ các class khác
-keep class com.cryptovault.local.NativeVault {
    native <methods>;
}
-keep class com.cryptovault.local.db.** { *; }
-repackageclasses 'o'
-allowaccessmodification
