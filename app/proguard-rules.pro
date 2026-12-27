# HD Doc Scanner - R8 rules
#
# Room, Firebase, ML Kit, AdMob, CameraX, Glide, Coil, Lottie, Navigation, WorkManager and PdfBox bring
# their own rules, and everything named in the manifest or a layout is kept by the build. So only what those
# do not cover belongs here: a wide -keep stops R8 from removing and shortening code.

# Readable crash reports: real line numbers, with the file names hidden.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Debug messages are left out of the release.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Optional parts of PdfBox that the app does not ship: JPEG 2000 pictures and certificate-locked PDFs.
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
