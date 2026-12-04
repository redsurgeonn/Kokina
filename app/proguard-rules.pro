# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# BackupModels & Domain Enum Serializers (R8 full mode)
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keep,includedescriptorclasses class com.kisisel.maruzkalma.data.backup.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.model.**$$serializer { *; }
-keepclassmembers class com.kisisel.maruzkalma.data.backup.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.model.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers enum com.kisisel.maruzkalma.domain.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Android AppWidgets & RemoteViewsService & Foreground Service
-keep class com.kisisel.maruzkalma.widget.** { *; }
-keep class com.kisisel.maruzkalma.timer.** { *; }
