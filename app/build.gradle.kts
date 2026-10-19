import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.serialization)
}

if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
val authConfig = Properties().apply {
    rootProject.file("auth.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}
fun configString(key: String) = "\"" + authConfig.getProperty(key, "").replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "com.oddward.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.oddward.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.2.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "API_BASE_URL", configString("API_BASE_URL"))
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", configString("GOOGLE_WEB_CLIENT_ID"))
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions.unitTests.all { it.systemProperty("oddward.contractFixtures", rootProject.file("contracts/fixtures").absolutePath) }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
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
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.mockwebserver)
    androidTestImplementation(libs.compose.test)
    androidTestImplementation(libs.androidx.test.runner)
}
