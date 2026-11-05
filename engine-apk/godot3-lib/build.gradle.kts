plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.nativemorph.god3x"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        manifestPlaceholders["godotLibraryVersion"] = "3.6.2"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    sourceSets {
        getByName("main") {
            java.srcDirs("src")
            res.srcDirs("res")
            aidl.srcDirs("aidl")
        }
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.core:core:1.13.1")
    implementation("androidx.activity:activity:1.9.3")
    implementation("androidx.annotation:annotation:1.8.1")
}
