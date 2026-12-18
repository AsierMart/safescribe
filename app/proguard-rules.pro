# Keep ONNX Runtime JNI classes and callbacks
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# Keep Google Play Billing v8 classes
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**
