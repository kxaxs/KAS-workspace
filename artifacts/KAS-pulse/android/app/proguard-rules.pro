# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in the Android SDK's tools/proguard folder.
# For more details, see http://developer.android.com/guide/developing/tools/proguard.html

# Keep BLE callback classes
-keep class com.kas.pulse.ble.** { *; }
-keep class com.kas.pulse.data.model.** { *; }
