plugins { id("gaia.android.library") }
android { namespace = "com.gaiaframework.gaia.core.common" }
dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.commonmark.core)
    implementation(libs.commonmark.gfm.tables)
    testImplementation(libs.junit)
}
