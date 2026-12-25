plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.kotlinAndroid)
    alias(libs.plugins.composeCompiler)
}

// 正式版的签名：密钥库路径和密码放在仓库根目录的 keystore.properties（不进仓库，格式见 keystore.properties.example）。
// 没有这个文件时正式版照样能打，只是不签名（打出来的是 *-unsigned.apk）。-PkeystoreProperties=<路径> 可以换一个文件。
// 自己按「键=值」一行一行读，不用 java.util.Properties：它把 \ 当转义符，Windows 路径 D:\keys\a.jks 会变成 D:keysa.jks。
// 值两边的引号去掉，路径里有空格也不用加引号。
val releaseSigning: Map<String, String>? =
    ((findProperty("keystoreProperties") as String?)?.let { rootProject.file(it) } ?: rootProject.file("keystore.properties"))
        .takeIf { it.isFile }
        ?.readLines(Charsets.UTF_8)
        ?.map { it.trim().removePrefix("\uFEFF") }
        ?.filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("!") }
        ?.mapNotNull { line ->
            val split = line.indexOfFirst { it == '=' || it == ':' }
            if (split <= 0) return@mapNotNull null
            val value = line.substring(split + 1).trim().let {
                if (it.length >= 2 && (it.first() == '"' && it.last() == '"' || it.first() == '\'' && it.last() == '\'')) it.substring(1, it.length - 1) else it
            }
            line.substring(0, split).trim() to value
        }
        ?.toMap()

// 特供版：-Pradikall.special=true（见 shared/build.gradle.kts），用 :androidApp:assembleSpecial 打。
// 包名不同，装在正式版旁边；带着这个开关时所有构建都换包名，不会误打出一个带湘南ビーチFM 的「正式版」。
val specialEdition = providers.gradleProperty("radikall.special").map { it.toBoolean() }.orElse(false).get()

android {
    namespace = "com.radiko.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.radiko.android"
        minSdk = 24
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.3"
        if (specialEdition) applicationIdSuffix = ".special"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                fun value(key: String): String = requireNotNull(releaseSigning[key]?.takeIf { it.isNotBlank() }) {
                    "keystore.properties 里缺少 $key"
                }
                storeFile = rootProject.file(value("storeFile"))
                storePassword = value("storePassword")
                keyAlias = value("keyAlias")
                keyPassword = value("keyPassword")
                // minSdk 是 24，默认只签 v2（Android 7.0 起系统只看 v2）。可有些手机的安装器（厂商的「安全安装」检查、
                // 第三方文件管理器）只认 v1（JAR 签名），只签 v2 的包会报解析错误、装不上。三种都签：老安装器看 v1，系统看 v2 / v3。
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        if (specialEdition) {
            create("special") {
                initWith(getByName("release"))
                // 只给朋友和自己用，不需要正式密钥；固定用一种签名，以后才能覆盖更新。
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += listOf("release")
            }
        }
    }

    // 手机上测试用：装在正式版旁边（不同的包名），不用卸载正式版。
    // preview 和正式版一样不可调试、会被系统编译优化，只是用调试密钥签名——看动效流不流畅要用它，调试版会卡。
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
        }
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
}
