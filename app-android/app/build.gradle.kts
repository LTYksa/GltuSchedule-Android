import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// 可选的本地界面回归测试。常规构建无需下载 Robolectric 系统镜像。
val campusUiTests = providers.gradleProperty("campusUiTests").orNull == "true"

val notificationTests = providers.gradleProperty("notificationTests").orNull == "true"

android {
    if (notificationTests) {
        testOptions.unitTests.isIncludeAndroidResources = true
        sourceSets["test"].java.srcDir("src/notificationTest/java")
    }
    if (campusUiTests) {
        testOptions.unitTests.isIncludeAndroidResources = true
        sourceSets["test"].java.srcDir("src/campusUiTest/java")
    }
    namespace = "com.ltyksa.gltuschedule"
    compileSdk = 36
    // 显式指定 build-tools 版本（本机已安装 35.0.0）
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.ltyksa.gltuschedule"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.14.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        release {
            // 骨架阶段关闭混淆；后续开启 R8 时按 proguard-rules.pro 补充规则
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

ksp {
    // Room 导出 schema 到 app/schemas（建议提交到版本库，便于审查迁移）
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // AndroidX 基础
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    // 协程（显式声明，供网络导入 / Room / ViewModel 统一使用）
    implementation(libs.kotlinx.coroutines.android)

    // Compose（BOM 统一版本）
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.mochi.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // 导航
    implementation(libs.androidx.navigation.compose)

    // Room 本地数据库
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // 网络与解析（课表导入：OkHttp 联网 + Jsoup 解析 HTML）
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)

    // 测试
    testImplementation(libs.junit)
    if (notificationTests) testImplementation("org.robolectric:robolectric:4.16.1")
    if (campusUiTests) {
        testImplementation("org.robolectric:robolectric:4.14.1")
        testImplementation(platform(libs.androidx.compose.bom))
        testImplementation(libs.androidx.compose.ui.test.junit4)
        testImplementation(libs.androidx.espresso.core)
    }
    // 单元测试使用真实的 org.json 实现（android.jar 里的是会抛异常的桩）
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

if (campusUiTests || notificationTests) {
    tasks.withType<Test>().configureEach {
        maxHeapSize = "1800m"
        systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    }
}
