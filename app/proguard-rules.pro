# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Google API and Google Play Services rely on reflective access in parts of the auth/tasks stack.
-keep class com.google.api.client.** { *; }
-keep class com.google.apis.** { *; }
-keep class com.google.android.gms.auth.** { *; }
-keep class com.google.android.gms.common.api.** { *; }

-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Optional Apache transport classes are referenced but not bundled in this app path.
-dontwarn org.apache.http.**

# ML Kit scanner APIs.
-keep class com.google.mlkit.vision.documentscanner.** { *; }
-dontwarn com.google.mlkit.**

# Firebase Auth and Realtime Database
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# Gson reads and writes PendingCaptureRecord by reflection (saved voice captures).
-keep class com.example.todowallapp.capture.repository.PendingCaptureRecord { *; }
# Gson TypeToken needs generic signatures kept (Signature attribute is kept above).
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken

# Google API client models are filled in by reflection through @Key fields.
-keepclassmembers class * {
    @com.google.api.client.util.Key <fields>;
}
-keepclassmembers class * {
    @com.google.api.client.util.Value <fields>;
}
-dontwarn com.google.api.client.extensions.android.**
-dontwarn com.google.api.client.googleapis.extensions.android.**
-dontwarn javax.annotation.**
-dontwarn sun.misc.Unsafe

# ML Kit builds its internals through component registrars and reflection.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.tasks.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class * implements com.google.mlkit.common.sdkinternal.** { *; }

# Gson reads and writes the purchase tick queue and the saved Purchases list by reflection. Their
# field names are what is on disk, so they must not be renamed or removed.
-keep class com.example.todowallapp.data.repository.PurchaseTick { *; }
-keep class com.example.todowallapp.data.repository.PurchaseTickQueueFile { *; }
-keep class com.example.todowallapp.data.repository.CachedPurchases { *; }
-keep class com.example.todowallapp.data.repository.CachedPurchaseTask { *; }
