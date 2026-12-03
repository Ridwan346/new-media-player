plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// OneDrive actively locks/syncs transient KSP and Kotlin compiler directories on Windows.
// Route build intermediates outside OneDrive when the checkout lives inside an OneDrive folder.
if (rootDir.absolutePath.contains("OneDrive", ignoreCase = true)) {
    val localAppData = System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir")
    val externalBuildRoot = file("$localAppData/VaultReelGradleBuild")
    allprojects {
        layout.buildDirectory.set(file("$externalBuildRoot/${project.name}"))
    }
}
