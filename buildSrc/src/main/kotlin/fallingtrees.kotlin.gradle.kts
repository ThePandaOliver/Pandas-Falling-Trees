import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
	id("org.jetbrains.kotlin.jvm")
	id("org.jetbrains.kotlin.plugin.serialization")
	`maven-publish`
}

repositories {
	val localPandaLibRepo = rootProject.file("../PandaLib/build/repo")
	if (localPandaLibRepo.isDirectory) {
		maven {
			name = "PandaLibLocalRepo"
			url = localPandaLibRepo.toURI()
			content {
				includeGroup("dev.pandasystems")
			}
		}
	}

	maven {
		name = "PandaLibCloudsmith"
		url = uri("https://dl.cloudsmith.io/public/thepandaoliver/pandalib/maven/")
		content {
			includeGroup("dev.pandasystems")
		}
	}

	listOfNotNull(
		providers.environmentVariable("CLOUDSMITH_RELEASES_URL").orNull?.trim()?.takeIf { it.isNotEmpty() },
		providers.environmentVariable("CLOUDSMITH_SNAPSHOTS_URL").orNull?.trim()?.takeIf { it.isNotEmpty() },
		providers.environmentVariable("CLOUDSMITH_URL").orNull?.trim()?.takeIf { it.isNotEmpty() },
	).distinct().forEachIndexed { idx, repoUrl ->
		maven {
			name = "Cloudsmith$idx"
			url = uri(repoUrl)
			val apiKey = providers.environmentVariable("CLOUDSMITH_API_KEY").orNull?.trim().orEmpty()
			if (apiKey.isNotEmpty()) {
				credentials {
					username = providers.environmentVariable("CLOUDSMITH_USER").orElse("token").get()
					password = apiKey
				}
			}
			content {
				includeGroup("dev.pandasystems")
			}
		}
	}

	mavenLocal()
	mavenCentral()
}

configurations.configureEach {
	resolutionStrategy.cacheChangingModulesFor(0, "seconds")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
	"api"(libs.findLibrary("kotlin-reflect").get())
	"api"(libs.findLibrary("kotlinx-coroutines").get())
	"api"(libs.findLibrary("kotlinx-serialization").get())
	"api"(libs.findLibrary("kotlinx-serialization-json").get())
	"api"(libs.findLibrary("kotlinx-serialization-cbor").get())
	"api"(libs.findLibrary("kotlinx-io").get())
	"api"(libs.findLibrary("kotlinx-io-bytestring").get())
	"api"(libs.findLibrary("kotlinx-datetime").get())

	"testImplementation"(libs.findLibrary("kotlin-test").get())
}

extensions.configure<JavaPluginExtension> {
	toolchain {
		languageVersion.set(JavaLanguageVersion.of(21))
	}
}

extensions.configure<KotlinJvmProjectExtension> {
	jvmToolchain(21)
}

configureRootBuildCopy(tasks.named<Jar>("jar"))
