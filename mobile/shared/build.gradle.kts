plugins {
	alias(libs.plugins.kotlin.multiplatform)
	alias(libs.plugins.android.kotlin.multiplatform.library)
	alias(libs.plugins.kotlin.serialization)
}

kotlin {
	android {
		namespace = "app.pairlist.shared"
		compileSdk = 36
		minSdk = 26
		withHostTest {
			isIncludeAndroidResources = true
		}
	}

	sourceSets {
		commonMain.dependencies {
			implementation(libs.kotlinx.serialization.json)
			implementation(libs.kotlinx.coroutines.core)
			implementation(libs.kotlinx.datetime)
			implementation(libs.ktor.client.core)
		}
		androidMain.dependencies {
			implementation(libs.ktor.client.okhttp)
		}
		commonTest.dependencies {
			implementation(libs.kotlin.test)
			implementation(libs.kotlinx.coroutines.test)
			implementation(libs.ktor.client.mock)
		}
		getByName("androidHostTest").dependencies {
			implementation(libs.sqlite.jdbc)
		}
	}
}
