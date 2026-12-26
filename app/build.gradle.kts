import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.aboutlibraries.android)
}

android {
    namespace = "dev.sebastiano.geppetto.app"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.sebastiano.geppetto"
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The release workflow sets these from the tag. See docs/RELEASING.md.
        versionCode = providers.gradleProperty("geppettoVersionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("geppettoVersionName").orNull ?: "development build"
    }
    signingConfigs {
        // Release signing needs all four variables. Without them the release APK is unsigned.
        val signingEnv = listOf(
            "ANDROID_KEYSTORE_FILE", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD",
        ).associateWith { providers.environmentVariable(it).orNull.orEmpty() }
        if (signingEnv.values.all { it.isNotBlank() }) {
            create("release") {
                storeFile = file(signingEnv.getValue("ANDROID_KEYSTORE_FILE"))
                storePassword = signingEnv.getValue("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = signingEnv.getValue("ANDROID_KEY_ALIAS")
                keyPassword = signingEnv.getValue("ANDROID_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // English (XA) puts accents on every text from the resources, so one that is still in the code stands out.
            isPseudoLocalesEnabled = true
        }
        release {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    // The fake helper, for the unit tests and for the tests on a device.
    sourceSets {
        named("test") { kotlin.directories.add("src/sharedTest/kotlin") }
        named("androidTest") { kotlin.directories.add("src/sharedTest/kotlin") }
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

// LiveHelperTest runs the Mac helper if it was built. Without this, Gradle would reuse the result of an older one.
tasks.withType<Test>().configureEach {
    inputs.files(listOf("release", "debug").map { rootProject.file("mac-helper/.build/$it/GeppettoHelper") })
        .withPropertyName("macHelper").withPathSensitivity(PathSensitivity.RELATIVE)
}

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
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.compose)
    implementation(libs.zxing.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // Android's org.json is a stub in local unit tests.
    testImplementation(libs.org.json)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.accessibility.test.framework)
    // The checks return its collections, but do not bring it along for the compiler. The version is the one in the app.
    androidTestImplementation(libs.guava)
    androidTestImplementation(testFixtures(project(":ard-session")))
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

/**
 * Puts Geppetto Helper for Mac in the app, which copies it to Macs that lack it or have an older one.
 * Without a zip the app is built as usual and offers no helper. The same goes for a zip that is older
 * than the helper's source: the app must never bring an outdated helper to a Mac.
 */
abstract class BundleHelper : DefaultTask() {
    @get:InputFiles abstract val zip: ConfigurableFileCollection

    /** What a zip built on this computer is compared with. Empty for a zip that was named on purpose. */
    @get:InputFiles abstract val source: ConfigurableFileCollection

    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val dir = outputDir.get().asFile.resolve("helper")
        dir.deleteRecursively()
        val file = zip.files.singleOrNull { it.isFile } ?: return
        if (source.files.any { it.lastModified() > file.lastModified() }) {
            logger.warn("Geppetto Helper is not in this build: $file is older than the helper's source. Run mac-helper/install.sh --zip-only.")
            return
        }
        val plist = ZipFile(file).use { archive ->
            val entry = checkNotNull(archive.getEntry("Geppetto Helper.app/Contents/Info.plist")) { "$file has no Geppetto Helper.app" }
            archive.getInputStream(entry).use { it.readBytes().decodeToString() }
        }
        val version = checkNotNull(Regex("<key>CFBundleShortVersionString</key>\\s*<string>([0-9.]+)</string>").find(plist)) {
            "$file does not say its version"
        }.groupValues[1]
        dir.mkdirs()
        file.copyTo(dir.resolve("Geppetto-Helper.zip"))
        dir.resolve("version").writeText(version)
        logger.lifecycle("Bundled Geppetto Helper $version from $file")
    }
}

// The release workflow names the notarized zip. Locally, mac-helper/install.sh leaves one here.
val bundleHelper = tasks.register<BundleHelper>("bundleHelper") {
    val named = providers.environmentVariable("GEPPETTO_HELPER_ZIP").orNull?.takeIf { it.isNotBlank() }
    if (named != null) check(file(named).isFile) { "GEPPETTO_HELPER_ZIP names $named, which is not a file" }
    zip.from(named ?: rootProject.file("mac-helper/build/Geppetto-Helper.zip"))
    if (named == null) source.from(rootProject.fileTree("mac-helper") { include("Sources/**", "Resources/**", "Package.swift") })
}

androidComponents {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(bundleHelper, BundleHelper::outputDir) }
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(copyLegalFiles, CopyLegalFiles::outputDir) }
}
