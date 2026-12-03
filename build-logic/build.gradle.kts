plugins { `kotlin-dsl` }

group = "com.gaiaframework.gaia.buildlogic"

repositories {
    google()
    mavenCentral()
    gradlePluginPortal()
}

dependencies {
    implementation("com.android.tools.build:gradle:9.3.3")
    testImplementation("junit:junit:4.13.2")
}

gradlePlugin {
    plugins {
        register("androidLibrary") {
            id = "gaia.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("moduleBoundaries") {
            id = "gaia.module-boundaries"
            implementationClass = "ModuleBoundaryConventionPlugin"
        }
    }
}
