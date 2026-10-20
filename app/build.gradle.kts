import java.util.Properties

plugins {
    alias(libs.plugins.ksp)
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.serialization)
}

if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
val authConfig = Properties().apply {
    rootProject.file("auth.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
require(authConfig.getProperty("MAPBOX_ACCESS_TOKEN", "").let { it.isBlank() || it.startsWith("pk.") }) { "MAPBOX_ACCESS_TOKEN must be a public pk. token; never put secret tokens in the app." }
fun configString(key: String) = "\"" + authConfig.getProperty(key, "").replace("\\", "\\\\").replace("\"", "\\\"") + "\""
val internalTesting = providers.gradleProperty("oddward.internalTesting").getOrElse("false").toBooleanStrict()
require(!internalTesting || authConfig.getProperty("API_BASE_URL").orEmpty().trimEnd('/') == "https://oddward-api-staging.nulldevstudio.workers.dev") {
    "Internal test releases must use the Oddward staging API."
}
val signingConfig = Properties().apply {
    rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "com.oddward.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.oddward.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 31
        versionName = "0.7.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "MAPBOX_ACCESS_TOKEN", configString("MAPBOX_ACCESS_TOKEN"))
        buildConfigField("String", "API_BASE_URL", configString("API_BASE_URL"))
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", configString("GOOGLE_WEB_CLIENT_ID"))
        buildConfigField("boolean", "INTERNAL_TESTING", internalTesting.toString())
    }
    signingConfigs {
        if (!signingConfig.isEmpty) create("localRelease") {
            storeFile = rootProject.file(requireNotNull(signingConfig.getProperty("storeFile")))
            storePassword = requireNotNull(signingConfig.getProperty("storePassword"))
            keyAlias = requireNotNull(signingConfig.getProperty("keyAlias"))
            keyPassword = requireNotNull(signingConfig.getProperty("keyPassword"))
        }
    }
    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("localRelease")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all { it.systemProperty("oddward.contractFixtures", rootProject.file("contracts/fixtures").absolutePath) }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

dependencies {
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.work.runtime)
    ksp(libs.room.compiler)
    testImplementation(libs.robolectric)
    testImplementation(libs.room.testing)
    implementation(libs.play.location)
    implementation(libs.mapbox.compose)
    implementation(libs.mapbox.maps)
    implementation(libs.mapbox.telemetry)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(project(":core:designsystem"))
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.compose.animation)
    implementation(libs.compose.material)
    implementation(libs.compose.foundation)
    implementation(libs.compose.preview)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play)
    implementation(libs.lifecycle.runtime)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
    testImplementation(libs.compose.test)
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.test.runner)
}
