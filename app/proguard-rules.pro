# MailAlert R8 / ProGuard keep rules

# Keep Room database & generated implementations
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Keep SQLCipher JNI callbacks and native classes
-keep class net.zetetic.** { *; }
-keep class org.sqlite.** { *; }

# Keep WorkManager Workers instantiated via reflection
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Android components declared in AndroidManifest.xml
-keep class app.mailalert.MailApplication { *; }
-keep class app.mailalert.MainActivity { *; }
-keep class app.mailalert.CodeActivity { *; }
-keep class app.mailalert.GmailSignal { *; }
-keep class app.mailalert.PushSignal { *; }

# Keep Credential Manager / Google ID credential classes
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
