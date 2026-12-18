# kotlinx.serialization: keep generated serializers of our models.
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers @kotlinx.serialization.Serializable class com.printpro.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.printpro.**$$serializer { *; }
-keepclassmembers class com.printpro.** { *** Companion; }

# jipp (IPP client) builds attribute types reflectively in a few places.
-keep class com.hp.jipp.** { *; }
-dontwarn com.hp.jipp.**
-dontwarn org.slf4j.**
