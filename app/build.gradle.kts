plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries.android)
}

android {
    namespace = "dev.sebastiano.geppetto.app"
    compileSdk = 37
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.sebastiano.geppetto"
        minSdk = 31
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin { jvmToolchain(21) }

// The open-source licences screen. Libraries and licences that no dependency declares (the code
// Geppetto was ported from) are in aboutlibraries/. The build makes no network calls for this.
aboutLibraries {
    offlineMode = true
    collect { configPath = file("aboutlibraries") }
    export { excludeFields.addAll("funding") }
}

dependencies {
    implementation(project(":ard-session"))
    implementation(libs.androidx.core)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.aboutlibraries.compose.m3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.jsch)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    // Android's org.json is a stub in local unit tests.
    testImplementation(libs.org.json)
}

/** Puts the NOTICE and LICENSE files in the app, where Settings › About shows them. */
abstract class CopyLegalFiles : DefaultTask() {
    @get:InputFiles abstract val files: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile.resolve("legal")
        dir.deleteRecursively()
        dir.mkdirs()
        files.forEach { it.copyTo(dir.resolve(it.name), overwrite = true) }
    }
}

val copyLegalFiles = tasks.register<CopyLegalFiles>("copyLegalFiles") {
    files.from(rootProject.file("NOTICE"), rootProject.file("LICENSE"))
}

androidComponents {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(copyLegalFiles, CopyLegalFiles::outputDir) }
}
