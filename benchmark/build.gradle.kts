plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}
android {
    namespace = "com.gaiaframework.gaia.benchmark"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["gaia.benchmark.packageName"] = "com.gaiaframework.gaia.debug"
        missingDimensionStrategy("environment", "development")
    }
    targetProjectPath = ":app"
}
baselineProfile { useConnectedDevices = true }
dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.uiautomator)
}
