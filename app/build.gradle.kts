plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.gatar.recipedealer"
    // The in-app language picker needs every language on the phone: an App Bundle must not split by language
    // (Play would install only the device's languages).
    bundle {
        language {
            enableSplit = false
        }
    }
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.gatar.recipedealer"
        minSdk = 30
        targetSdk = 37
        versionCode = 28
        versionName = "2.10.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The server is part of the release, not a user setting (user, 2026-11-25); changed only with a new version.
        // Up to 1.1.0 it was https://2.31.66.200 (the backend keeps serving the IP for those installs).
        buildConfigField("String", "SERVER_URL", "\"https://api.recipedealer.com\"")
        // Stage, chosen in the app by users of the default household (environment switch, 2026-12-01).
        buildConfigField("String", "SERVER_URL_STAGE", "\"https://stage.recipedealer.com\"")
        // Google sign-in: the web client of the Google Cloud project (the servers' audience, not a secret; one for
        // production and stage). The Android clients are bound to the package and the signing key's SHA-1.
        buildConfigField("String", "GOOGLE_SERVER_CLIENT_ID",
            "\"362260217134-h3p2vpbud1peq0gnq940447v3v0cfusc.apps.googleusercontent.com\"")
    }

    // Keys outside both repos (`../signing/`, see CLAUDE.md "Release APK"); without them the release stays unsigned.
    // The APK handed out as a file is signed with the app signing key; the App Bundle for Play Console with the
    // separate upload key (Google re-signs it with the app signing key, Play App Signing).
    val signingDir = rootProject.file("../signing")
    val releaseKeystore = File(signingDir, "recipedealer-release.jks")
    val releasePassword = File(signingDir, "store-password.txt")
    val uploadKeystore = File(signingDir, "recipedealer-upload.jks")
    val uploadPassword = File(signingDir, "upload-password.txt")
    signingConfigs {
        if (releaseKeystore.exists() && releasePassword.exists()) {
            create("release") {
                storeFile = releaseKeystore
                storeType = "pkcs12"
                storePassword = releasePassword.readText().trim()
                keyAlias = "recipedealer"
                keyPassword = storePassword
            }
        }
        if (uploadKeystore.exists() && uploadPassword.exists()) {
            create("upload") {
                storeFile = uploadKeystore
                storeType = "pkcs12"
                storePassword = uploadPassword.readText().trim()
                keyAlias = "upload"
                keyPassword = storePassword
            }
        }
    }
    // An App Bundle build (`bundleRelease`) in this Gradle invocation: build the APK and the AAB in separate runs.
    val buildingBundle = gradle.startParameter.taskNames.any { it.contains("bundle", ignoreCase = true) }

    buildTypes {
        // test builds keep the last release's number: the suffix tells them apart in the system's app info
        debug {
            versionNameSuffix = "-debug"
            // a development server for test builds only, in place of stage: `-PserverUrl=http://10.0.2.2:8080`
            // (emulator → this Mac); choose "Stage" in the app's settings to use it
            (project.findProperty("serverUrl") as String?)?.let { buildConfigField("String", "SERVER_URL_STAGE", "\"$it\"") }
        }
        release {
            // Never the app signing key for a bundle: Play Console rejects an AAB not signed with the upload key.
            signingConfigs.findByName(if (buildingBundle) "upload" else "release")?.let { signingConfig = it }
            // The APK handed out as a file carries only arm64 (phones, tablet SM-X200, the emulators): the OCR
            // library is ~11 MB per architecture. An App Bundle (`bundleRelease`) keeps every architecture: Play
            // sends each phone only its own, including 32-bit armeabi-v7a phones.
            if (!buildingBundle) {
                ndk { abiFilters += "arm64-v8a" }
            }
            // R8 over the whole app (code and resources). Never limit it with `packageScope`: optimizing only
            // androidx / kotlin(x) made kotlin.text classes inaccessible to the app's code (IllegalAccessError at
            // start, 2026-10-27). The release is not the debug build's code: test the release APK itself.
            // Stack traces: retrace with the mapping file kept next to the APK (`release-apk` skill).
            // App rules: src/main/keepRules/ (AGP's keep rules source folder).
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    // The instrumented extractor test compares the real WebView against the JVM goldens.
    sourceSets.getByName("androidTest").assets.srcDir("src/test/resources")
}

// Golden tests: `./gradlew :app:testDebugUnitTest -PupdateGolden` rewrites the expected files instead of comparing.
tasks.withType<Test>().configureEach {
    systemProperty("updateGolden", project.hasProperty("updateGolden").toString())
    systemProperty("projectDir", rootProject.projectDir.absolutePath)
    // `-PtestTmpDir=…`: temp dir of the test JVM (the Claude Code sandbox cannot write the system one)
    providers.gradleProperty("testTmpDir").orNull?.let { systemProperty("java.io.tmpdir", it) }
}

// androidx.biometric (from androidx.credentials, also through googleid) is used only by the credential-provider
// classes (apps that store passwords for others), never by a caller like this app: excluded everywhere so its
// USE_BIOMETRIC / USE_FINGERPRINT permissions stay out of the manifest (Play Store plan §2).
configurations.configureEach { exclude(group = "androidx.biometric") }

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.play.services.code.scanner)
    implementation(libs.zxing.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.json.schema.validator)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
