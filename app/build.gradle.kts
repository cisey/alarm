plugins {
    id("com.android.application")
}
android {
    namespace = "com.cisey.alarm"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.cisey.alarm.qa"
        minSdk = 23
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-qa"
    }
    buildFeatures { viewBinding = true }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // QA only: never use the debug certificate for public distribution.
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
