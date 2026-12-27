plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("kotlin-kapt")
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")

}

android {
    namespace = "com.bugbd.pdfocr"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.bugbd.pdfocr"
        minSdk = 24
        targetSdk = 36
        versionCode = 7
        versionName = "1.2.7"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        viewBinding  = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            isDebuggable = false
            isJniDebuggable = false
            // ARM only: practically every phone. Intel copies of the translation library add 14 MB to the upload.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }
    // The app's own languages only, not the 80 or so that the libraries bring.
    androidResources {
        localeFilters += listOf("en", "bn", "ar")
    }
    // Tables for certificate-locked PDFs, which the app does not open. About 4 MB.
    packaging {
        resources.excludes += "org/bouncycastle/**"
    }
    // All app languages ship in every install, so switching inside the app works.
    bundle {
        language {
            enableSplit = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// Each database version is written here, so later migrations can be tested against it.
kapt {
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity:1.10.1")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("com.airbnb.android:lottie:5.2.0")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.activity:activity-ktx:1.3.1")
    // 1.8.2 crashed when a back swipe was let go and a tab was tapped next.
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation ("androidx.navigation:navigation-fragment-ktx:2.8.9")
    implementation ("androidx.navigation:navigation-ui-ktx:2.8.9")
    implementation("io.coil-kt:coil:2.5.0")

    // Merging, passwords, stamping and searching inside PDFs. Pure Java, so no native libraries.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Draws QR codes and barcodes. Pure Java.
    implementation("com.google.zxing:core:3.5.3")

    // Fingerprint, face or screen lock for locked documents
    implementation("androidx.biometric:biometric:1.1.0")

    //room
    implementation("androidx.room:room-runtime:2.8.4")
    kapt("androidx.room:room-compiler:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")

    //firebase service
    implementation(platform("com.google.firebase:firebase-bom:34.4.0"))
    implementation("com.google.firebase:firebase-analytics")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-crashlytics")

    // ML Kit OCR (Multi-language)
    implementation ("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    // To recognize Devanagari script
    implementation ("com.google.android.gms:play-services-mlkit-text-recognition-devanagari:16.0.1")
    // To recognize Chinese script
    implementation ("com.google.android.gms:play-services-mlkit-text-recognition-chinese:16.0.1")
    // To recognize Japanese script
    implementation ("com.google.android.gms:play-services-mlkit-text-recognition-japanese:16.0.1")

    // To recognize Korean script
    implementation ("com.google.android.gms:play-services-mlkit-text-recognition-korean:16.0.1")

    implementation("androidx.exifinterface:exifinterface:1.3.7")
    // The app's own camera, for the smart scan modes and phones without the scanner.
    val camerax = "1.4.2"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    implementation("com.google.android.gms:play-services-base:18.5.0")
    androidTestImplementation("androidx.test:runner:1.6.2")

    implementation("com.tbuonomo:dotsindicator:5.1.0")

    implementation ("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    // Offline translation of recognized text
    implementation("com.google.mlkit:translate:17.0.3")
//    implementation("io.getstream:photoview:1.0.3")
    implementation("io.getstream:photoview-dialog:1.0.3")
    implementation ("com.github.bumptech.glide:glide:5.0.5")

    // AdMob
    implementation("com.google.android.gms:play-services-ads:23.6.0")
}