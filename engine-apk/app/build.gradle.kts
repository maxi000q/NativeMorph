plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nativemorph.engine"
    compileSdk = 35
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "com.nativemorph.engine"
        minSdk = 24
        targetSdk = 28
        versionCode = 29
        versionName = "0.0.21"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../keystore/nativemorph.jks")
            storePassword = "nativemorph"
            keyAlias = "nativemorph"
            keyPassword = "nativemorph"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            pickFirsts += listOf("**/libc++_shared.so")
        }
        resources {
            excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDir(layout.buildDirectory.dir("generated/webtars"))
        }
    }
}

val gunzipWebtars = tasks.register<DefaultTask>("gunzipWebtars") {
    outputs.dir(layout.buildDirectory.dir("generated/webtars"))
    doLast {
        val outDir = layout.buildDirectory.dir("generated/webtars").get().asFile
        outDir.mkdirs()
        for (name in listOf("a64", "v7")) {
            val src = file("src/main/webtars-src/nm-extra-web-$name.tar.gz")
            val dst = File(outDir, "nm-extra-web-$name.tar")
            val tmp = File(outDir, "nm-extra-web-$name.tar.part")
            exec {
                commandLine("gzip", "-dc", src.absolutePath)
                standardOutput = tmp.outputStream().buffered()
            }
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) throw GradleException("could not place $dst")
        }
    }
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(gunzipWebtars)
}

tasks.matching { it.name == "extractReleaseNativeSymbolTables" }.configureEach {
    enabled = false
}

dependencies {
    implementation(files("../libs/godot-lib-4.7.2-release.aar"))

    implementation(project(":godot3-lib"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.annotation:annotation:1.8.1")
}
