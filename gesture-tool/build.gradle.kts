// A test-only tool for checking Geppetto on a phone: it injects multi-finger gestures that adb's
// `input` command cannot make. It is not part of the app. See docs/TESTING-ON-DEVICE.md.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "dev.sebastiano.geppetto.gesture"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.sebastiano.geppetto.gesture"
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.junit)
}
