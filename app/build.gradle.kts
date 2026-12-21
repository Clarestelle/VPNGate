plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.vpngate.kotlin"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vpngate.kotlin"
        minSdk = 26
        targetSdk = 36
        // 每次 CI 建置自動疊加內部版本號（GitHub run number）
        val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0
        versionCode = 1000 + buildNumber
        versionName = "1.2.0.$buildNumber"

        vectorDrawables {
            useSupportLibrary = true
        }

        // OpenVPN3 引擎 AAR 含四種 ABI 的 native libs；只保留實機與模擬器需要的兩種壓體積
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }

        // 預設連線設定由 BuildConfig 注入，方便後續切換環境
        buildConfigField("String", "VPNGATE_FEED_URL", "\"https://www.vpngate.net/api/iphone/\"")
        buildConfigField("String", "DEFAULT_MIRROR_FEED_URL", "\"\"")
        buildConfigField("String", "DEFAULT_PRIMARY_DNS", "\"1.1.1.1\"")
        buildConfigField("String", "DEFAULT_SECONDARY_DNS", "\"8.8.8.8\"")
        buildConfigField("String", "PREFERRED_PROTOCOL", "\"auto\"")
        buildConfigField("String", "ENABLED_PROTOCOLS", "\"openvpn,l2tp_ipsec,sstp,softether\"")
        buildConfigField("String", "DEFAULT_SPLIT_TUNNEL_MODE", "\"bypass_cn\"")
        buildConfigField("boolean", "DEFAULT_PREFER_TLS_443", "true")
        buildConfigField("int", "DEFAULT_MTU", "1400")
        buildConfigField("String", "DEFAULT_APP_SPLIT_MODE", "\"bypass\"")
        buildConfigField("String", "DEFAULT_APP_SPLIT_PACKAGES", "\"\"")
        buildConfigField("boolean", "DEFAULT_AUTO_RECONNECT", "true")
        buildConfigField("boolean", "DEFAULT_BLOCK_IPV6_LEAK", "true")
    }

    // 簽名：debug 與 release 共用同一組正式簽名，keystore 與密碼一律由環境變數注入
    // （CI 使用 GitHub Secrets：KEYSTORE_BASE64 解碼為檔案後以 KEYSTORE_PATH 指向，
    // 另加 KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD）。
    // 本機或 CI 未設定環境變數時不綁定：debug 退回預設 debug 簽名、release 不簽名，
    // 建置不會因此失敗；有 secrets 時兩者都用正式簽名，可互相覆蓋安裝。
    val keystorePath = System.getenv("KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
    // Require every signing input; a partial set (e.g. missing KEY_ALIAS)
    // would otherwise fail packaging with a cryptic keystore error.
    val signingReady = keystorePath != null &&
        !System.getenv("KEYSTORE_PASSWORD").isNullOrBlank() &&
        !System.getenv("KEY_ALIAS").isNullOrBlank() &&
        !System.getenv("KEY_PASSWORD").isNullOrBlank()
    signingConfigs {
        if (signingReady) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (signingReady) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8 程式碼縮減、混淆與資源縮減；對應表輸出於 app/build/outputs/mapping/release/mapping.txt
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
            // 有正式簽名環境變數時 debug 也用同一組簽名（不用預設 debug key）；
            // 沒有時退回預設 debug 簽名，確保本機編譯不失敗
            if (signingReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // 引擎的 pie_openvpn 執行檔需要以未壓縮方式打包才能被執行
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation("junit:junit:4.13.2")

    // OpenVPN3 引擎（ics-openvpn fork）：VpnGateService 實作 IOpenVPNService 回呼宿主
    implementation(libs.openvpn.engine)
    // 釘住傳遞依賴版本（ConnectionState 等 API 以此版查證）
    implementation(libs.basevpnprotocols)
}
