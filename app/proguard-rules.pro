# Keep @JavascriptInterface methods for Android <-> WebView bridge
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.skiresort3d.data.model.**$$serializer { *; }
-keepclassmembers class app.skiresort3d.data.model.** {
    *** Companion;
}
-keep,includedescriptorclasses class app.skiresort3d.data.team.**$$serializer { *; }
-keepclassmembers class app.skiresort3d.data.team.** {
    *** Companion;
}
-keep,includedescriptorclasses class app.skiresort3d.data.repository.**$$serializer { *; }
-keepclassmembers class app.skiresort3d.data.repository.** {
    *** Companion;
}
-keep,includedescriptorclasses class app.skiresort3d.data.safety.**$$serializer { *; }
-keepclassmembers class app.skiresort3d.data.safety.** {
    *** Companion;
}
