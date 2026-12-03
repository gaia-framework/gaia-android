plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.gaiaframework.gaia.core.designsystem"
    buildFeatures.compose = true
}
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
