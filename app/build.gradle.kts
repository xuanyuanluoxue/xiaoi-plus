import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

/** 发布签名口令；文件不存在时为空 Properties（见 signingConfigs 的注释）。 */
val releaseKeyProps = Properties().apply {
    val f = rootProject.file(".secrets/keystore.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

android {
    namespace = "plus.xiaoi.module"
    compileSdk {
        version = release(37) {
            minorApiLevel = 0
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "plus.xiaoi.module"
        minSdk = 26
        targetSdk = 34
        // 1.0.10-20261226 发布版（适配小爱 8.4.30.1022 + 类名指纹版本检测 + 宽松版本匹配）。
        // versionCode 必须单调递增：13 / 14 已随 1.0.6 / 1.0.7 发布，15 / 16 是开发期装机号，
        // 17 已随 1.0.8 发布，18 已随 1.0.9 发布；退回会让 `install -r` 撞
        // INSTALL_FAILED_VERSION_DOWNGRADE。
        versionCode = 19
        versionName = "1.0.10-20261226"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // ---- 发布签名 ----
    // 密钥库与口令放在 .secrets/（已在 .gitignore 里，绝不入库）。
    // 缺少该文件时（例如别人 clone 本仓库）退化为不打签名，仍可 assembleRelease，
    // 只是产物为 unsigned，装不上而已——不会因为缺密钥就让整个构建失败。
    signingConfigs {
        if (releaseKeyProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(".secrets/" + releaseKeyProps.getProperty("storeFile"))
                storePassword = releaseKeyProps.getProperty("storePassword")
                keyAlias = releaseKeyProps.getProperty("keyAlias")
                keyPassword = releaseKeyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // 不混淆：模块要靠反射拿类名，混淆会连自己一起坑
            if (releaseKeyProps.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            // debug 包与 release 包用同一把钥匙：这样 `install -r` 可以互相覆盖，
            // 不必每次切构建类型都卸载重装（换钥匙就得清数据）。
            if (releaseKeyProps.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // baseline profile 采集专用（:baselineprofile 模块跑在它上面）。
        // 三条硬要求：非 debuggable、与 release 同签名（否则装不上/被拒），
        // 且 `isMinifyEnabled = false`——profile 里的方法签名必须与这里编出来的一致。
        create("benchmark") {
            initWith(getByName("release"))
            isMinifyEnabled = false
            isDebuggable = false
            signingConfig = if (releaseKeyProps.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            matchingFallbacks += listOf("release")
        }
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":sdk-protocol"))
    implementation(project(":sdk-client"))
    // 内核（版本映射 / 适配信息）的 JNI 入口：壳不再直接 import hook 层的类
    implementation(project(":sdk-native"))
    // hook 必须打包进 APK：框架要从 APK 里加载它
    implementation(project(":hook"))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)

    compileOnly(libs.libxposed.api)
    implementation("io.github.libxposed:service:102.0.0")

    // 把 baseline-prof.txt 装进 ART（API 26–32 需要；高版本系统也会用它做增量优化）
    implementation(libs.androidx.profileinstaller)
    // 采集模块：只在跑 generateBaselineProfile 时参与，不进 APK
    baselineProfile(project(":baselineprofile"))
}
