# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.asbai.predictor.**$$serializer { *; }
-keepclassmembers class com.asbai.predictor.** { *** Companion; }
-keepclasseswithmembers class com.asbai.predictor.** { kotlinx.serialization.KSerializer serializer(...); }

# OkHttp / Jsoup
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
