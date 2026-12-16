plugins {
	alias(libs.plugins.android.application)
	alias(libs.plugins.kotlin.compose)
}

providers.gradleProperty("distributionDir").orNull?.let { layout.buildDirectory.set(file(it)) }

android {
	namespace = "app.pairlist"
	compileSdk = 36

	defaultConfig {
		applicationId = "app.pairlist"
		minSdk = 26
		targetSdk = 36
		versionCode = 5
		versionName = "2.0.0"
	}

	buildTypes {
		debug {
			resValue("string", "app_name", "Pairlist")
		}
		create("dev") {
			initWith(getByName("debug"))
			applicationIdSuffix = ".dev"
			resValue("string", "app_name", "Pairlist Dev")
		}
		release {
			applicationIdSuffix = ".release"
			resValue("string", "app_name", "Pairlist")
		}
	}

	compileOptions {
		sourceCompatibility = JavaVersion.VERSION_17
		targetCompatibility = JavaVersion.VERSION_17
	}

	buildFeatures {
		compose = true
		resValues = true
	}
}

dependencies {
	implementation(project(":shared"))
	implementation(libs.androidx.datastore.preferences)
	implementation(libs.androidx.appcompat)
	implementation(libs.androidx.lifecycle.runtime.compose)
	implementation(libs.androidx.lifecycle.viewmodel.compose)
	implementation(libs.androidx.navigation.compose)
	implementation(libs.androidx.work.runtime.ktx)
	implementation(libs.glance.appwidget)
	implementation(libs.play.services.location)
	implementation(libs.ktor.client.okhttp)
	implementation(libs.ktor.client.core)
	implementation(libs.kotlinx.serialization.json)
	implementation(libs.kotlinx.datetime)
	implementation(libs.kotlinx.coroutines.core)
	testImplementation(libs.junit)
	testImplementation(libs.kotlin.test)
	testImplementation(libs.kotlinx.coroutines.test)
	implementation(platform(libs.compose.bom))
	implementation(libs.compose.ui)
	implementation(libs.compose.foundation)
	implementation(libs.compose.material3)
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.activity.compose)
}
