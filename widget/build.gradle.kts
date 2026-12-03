plugins {
    id("gaia.android.library")
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.gaiaframework.gaia.widget"
    buildFeatures.compose = true
}
dependencies {
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.glance.appwidget)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
}
