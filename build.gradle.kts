// SunnySSH — root build configuration.
// Pinned toolchain: AGP 8.7.3 / Kotlin 1.9.25 / Compose compiler 1.5.15.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "1.9.25" apply false
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
