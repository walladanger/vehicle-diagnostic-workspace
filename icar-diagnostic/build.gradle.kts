plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.20" apply false
}

val localBuildRoot = File(System.getProperty("java.io.tmpdir"), "open-vehicle-diagnostic-build")
layout.buildDirectory.set(File(localBuildRoot, "root"))
subprojects {
    layout.buildDirectory.set(File(localBuildRoot, name))
}
