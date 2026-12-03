plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.gaiaframework.gaia.feature.shell"
    buildFeatures.compose = true
}
dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:ui"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    implementation(libs.androidx.compose.material.icons.extended)
}
