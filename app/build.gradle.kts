plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.jaime.addtracksspotifynowplaying"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.jaime.addtracksspotifynowplaying"
        minSdk = 30
        targetSdk = 37
        versionCode = 37
        versionName = "5.0.0"
        manifestPlaceholders["redirectSchemeName"] = "spotify-sdk"
        manifestPlaceholders["redirectHostName"] = "auth"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.lifecycle.livedata)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.room.runtime)
    annotationProcessor(libs.androidx.room.compiler)
    implementation(libs.commons.text)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kaaes.spotify.web.api)
    implementation(libs.spotify.auth.legacy)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
}
