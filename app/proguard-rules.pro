# WorkManager utilise une base Room interne (WorkDatabase_Impl) créée par réflexion :
# R8 supprimait son constructeur -> plantage au démarrage. On garde Room et WorkManager.
-keep class * extends androidx.room.RoomDatabase { <init>(); *; }
-keep class **_Impl { *; }
-keep class androidx.room.** { *; }
-dontwarn androidx.room.**
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**

# Worker de l'app (instancié par réflexion par WorkManager)
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.valastor.valawake.** { *; }
