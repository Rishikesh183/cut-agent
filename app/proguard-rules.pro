# Kotlin serialization, Room and Media3 provide their own consumer rules.
# Keep source/line information to make phone crash reports useful.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# jump3r (MP3 for audio downloads): its unused LameEncoder front end references javax.sound, absent on Android.
-dontwarn javax.sound.**
-keep class de.sciss.jump3r.** { *; }
