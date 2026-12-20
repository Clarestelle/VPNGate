# =====================================================================
# R8 縮減 / 混淆 / 最佳化規則 (Release Build)
# 還原混淆堆疊請使用 app/build/outputs/mapping/release/mapping.txt
# =====================================================================

# 保留行號與匿名來源檔名，方便事後搭配 mapping.txt 追查崩潰
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# 保留系統元件入口（AndroidManifest 綁定）
-keep public class com.vpngate.kotlin.VpnGateApp { *; }
-keep public class com.vpngate.kotlin.MainActivity { *; }
-keep public class com.vpngate.kotlin.service.VpnGateService { *; }

# 保留資料模型與協定列舉名稱，避免狀態/設定讀取異常
-keep class com.vpngate.kotlin.data.model.** { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 保留 @Keep 標註類別與方法
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# Kotlin Coroutines / DataStore 相容規則
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembernames class kotlinx.** {
    volatile <fields>;
}
-keepclassmembers class * extends androidx.datastore.preferences.protobuf.GeneratedMessageLite {
    <fields>;
}

# OkHttp / Okio（避免可選 TLS 相依模組警告）
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Release 版自動移除除錯用 Log.v / Log.d / Log.i
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# OpenVPN3 引擎：SWIG JNI 綁定以反射/原生註冊存取，必須完整保留
-keep class net.openvpn.** { *; }
-keep class com.tim.openvpn.** { *; }
-keep class com.tim.basevpn.** { *; }
-dontwarn net.openvpn.**
-dontwarn com.tim.**
