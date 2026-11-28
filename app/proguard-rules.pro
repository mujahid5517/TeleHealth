# Jitsi Meet SDK uses reflection in its React Native bridge.
-keep class org.jitsi.meet.sdk.** { *; }
-keep class com.facebook.react.** { *; }
-dontwarn org.jitsi.meet.sdk.**
-dontwarn com.facebook.react.**
