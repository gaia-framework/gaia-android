plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktlint)
    `maven-publish`
}

// Keep an included SDK build independent of the Assistant's :sdk:code outputs.
if (project == rootProject) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/standalone"))
}

group = "com.gaiaframework"
version = "0.1.0-local"

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
    withSourcesJar()
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

publishing {
    publications {
        create<MavenPublication>("pilot") {
            artifactId = "gaia-code-sdk"
            from(components["java"])
        }
    }
    repositories {
        maven {
            name = "pilot"
            url =
                layout.buildDirectory
                    .dir("repository")
                    .get()
                    .asFile
                    .toURI()
        }
    }
}
