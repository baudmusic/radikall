plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(24)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_23)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(23)
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.components.resources)
    implementation(libs.coil.compose)
    implementation("net.java.dev.jna:jna-jpms:5.14.0")
    implementation("net.java.dev.jna:jna-platform-jpms:5.14.0")
}

// 特供版：-Pradikall.special=true（见 shared/build.gradle.kts）。名字和输出目录都分开，不覆盖正式版的安装包。
val specialEdition = providers.gradleProperty("radikall.special").map { it.toBoolean() }.orElse(false).get()

compose.desktop {
    application {
        mainClass = "com.radiko.desktop.MainKt"
        buildTypes.release.proguard {
            isEnabled.set(false)
        }

        nativeDistributions {
            targetFormats(
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Exe,
                org.jetbrains.compose.desktop.application.dsl.TargetFormat.Msi,
            )
            packageName = if (specialEdition) "Radikall Special" else "Radikall"
            if (specialEdition) outputBaseDir.set(layout.buildDirectory.dir("compose/binaries-special"))
            packageVersion = "1.0.3"
            windows {
                iconFile.set(project.file("src/main/resources/logo2.ico"))
                shortcut = true
                menuGroup = if (specialEdition) "Radikall Special" else "Radikall"
}
        }
    }
}
