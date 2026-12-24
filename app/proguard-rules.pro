# WristPulse ProGuard / R8 Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.muzrc.wristpulse.ble.** { *; }
-keep class com.muzrc.wristpulse.model.** { *; }
-keep class com.muzrc.wristpulse.updater.** { *; }
-keep class com.muzrc.wristpulse.service.** { *; }
-dontwarn kotlinx.coroutines.**
