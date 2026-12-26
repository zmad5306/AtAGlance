# Keep kotlinx.serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.ataglance.widget.**$$serializer { *; }
-keepclassmembers class com.ataglance.widget.** {
    *** Companion;
}
-keepclasseswithmembers class com.ataglance.widget.** {
    kotlinx.serialization.KSerializer serializer(...);
}
