# SAKHI V1 does not enable code shrinking (isMinifyEnabled = false).
# Rules below are kept so a later release build does not strip BLE callbacks.

-keep class com.sakhi.app.ring.** { *; }
-keepclassmembers class * extends android.bluetooth.BluetoothGattCallback { *; }
-keepclassmembers class * extends android.bluetooth.le.ScanCallback { *; }
