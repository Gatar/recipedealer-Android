// Block Store trial (accounts plan §6, stage 3): does an entry survive uninstalling the app, and does an entry
// without cloud backup move to a new phone with a cable / Wi-Fi data transfer? A separate package, so it installs
// next to RecipeDealer (any signature) and leaves its data alone. Debug-signed; not released.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.gatar.recipedealer.blockstoreprobe"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        applicationId = "com.gatar.recipedealer.blockstoreprobe"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
}

dependencies {
    implementation(libs.play.services.blockstore)
}
