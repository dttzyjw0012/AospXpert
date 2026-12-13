plugins {
	alias(libs.plugins.android.application) apply false
	alias(libs.plugins.kotlin.android) apply false
}

tasks {
	register("clean", Delete::class) {
		delete(project.layout.buildDirectory)
	}
}

//RangeSliderPreference is an upstream-owned submodule pinned to compileSdk 35; build it with the app's SDK instead of editing it
subprojects {
	if (path == ":Submodules:RangeSliderPreference") {
		plugins.withId("com.android.library") {
			extensions.getByType<com.android.build.api.variant.LibraryAndroidComponentsExtension>().finalizeDsl { it.compileSdk = 36 }
		}
	}
}
