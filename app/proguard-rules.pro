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
-keep,includedescriptorclasses class com.kisisel.maruzkalma.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.data.backup.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.model.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.sync.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.focus.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.evaluation.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.reminder.**$$serializer { *; }
-keep,includedescriptorclasses class com.kisisel.maruzkalma.domain.update.**$$serializer { *; }
-keepclassmembers class com.kisisel.maruzkalma.data.backup.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.model.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.sync.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.focus.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.evaluation.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.reminder.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.kisisel.maruzkalma.domain.update.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers enum com.kisisel.maruzkalma.domain.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Room Database, Entity & DAO classes
-keep class com.kisisel.maruzkalma.data.local.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Android AppWidgets & RemoteViewsService & Foreground Service
-keep class com.kisisel.maruzkalma.widget.** { *; }
-keep class com.kisisel.maruzkalma.timer.** { *; }
