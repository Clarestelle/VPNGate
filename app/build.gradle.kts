plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.vpngate.kotlin"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.vpngate.kotlin"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        vectorDrawables {
            useSupportLibrary = true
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

    buildTypes {
        release {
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
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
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

    // 整合真正 OpenVPN 核心（ics-openvpn / openvpn3 AAR）時取消註解：
    // implementation(files("libs/ics-openvpn-core.aar"))
}
