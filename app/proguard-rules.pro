# Enum-Namen und Modellklassen werden als JSON gespeichert und synchronisiert.
-keepclassmembers enum app.pocketnote.** { *; }
-keep,includedescriptorclasses class app.pocketnote.**$$serializer { *; }
-keepclassmembers class app.pocketnote.** { *** Companion; }
-keepclasseswithmembers class app.pocketnote.** { kotlinx.serialization.KSerializer serializer(...); }
# BouncyCastle: nur die leichtgewichtige API wird genutzt
-dontwarn org.bouncycastle.**
