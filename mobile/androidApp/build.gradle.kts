plugins {
	alias(libs.plugins.android.application)
	alias(libs.plugins.kotlin.compose)
}

// The build number and name come from Git: the commit count only grows on main, so every build installs as an update.
// Without Git (a source archive) the build is 1 and named "dev".
fun git(vararg args: String) = providers.exec {
	commandLine("git", *args)
	isIgnoreExitValue = true
}.standardOutput.asText.get().trim()
val build = git("rev-list", "--count", "HEAD").toIntOrNull() ?: 1
val named = listOf(git("log", "-1", "--format=%cd", "--date=format:%Y.%m.%d"), git("rev-parse", "--short", "HEAD"))
	.filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "dev" }

providers.gradleProperty("distributionDir").orNull?.let { layout.buildDirectory.set(file(it)) }

android {
	namespace = "app.pairlist"
	compileSdk = 36

	defaultConfig {
		applicationId = "app.pairlist"
		minSdk = 26
		targetSdk = 36
		versionCode = build
		versionName = named
		// Where the release build looks for a new version. -PupdateUrl tries the whole path against a local file, see docs/android.md.
		resValue("string", "update_url", providers.gradleProperty("updateUrl")
			.getOrElse("https://github.com/matthacksteiner/pairlist/releases/latest/download/update.json"))
		// SHA-256 of the certificate of the releases there. Another address has its own, so then any will do.
		resValue("string", "update_certificate",
			if (providers.gradleProperty("updateUrl").isPresent) "" else "2ee687a017b151be041d1e48cd31116de3399c63db8007b233091547425ada55")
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
	testImplementation(libs.sqlite.jdbc)
	testImplementation(libs.ktor.client.mock)
	implementation(platform(libs.compose.bom))
	implementation(libs.compose.ui)
	implementation(libs.compose.foundation)
	implementation(libs.compose.material3)
	implementation(libs.androidx.core.ktx)
	implementation(libs.androidx.activity.compose)
}
