import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import net.neoforged.moddevgradle.legacyforge.tasks.RemapJar
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.jvm.tasks.Jar

plugins {
	id("fallingtrees.kotlin")
	id("com.google.devtools.ksp")
	id("com.gradleup.shadow")
	id("net.neoforged.moddev.legacyforge")
}

val common = configurations.create("common") {
	isCanBeResolved = true
	isCanBeConsumed = false
}

val shadowCommon = configurations.create("shadowCommon") {
	isCanBeResolved = true
	isCanBeConsumed = false
}

legacyForge {
	version = project.property("forge_version") as String
}

configurations.named("compileClasspath").configure {
	extendsFrom(common)
}
configurations.named("runtimeClasspath").configure {
	extendsFrom(common)
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
	"implementation"(libs.findLibrary("autoService-annotations").get())
	"ksp"(libs.findLibrary("autoService-ksp").get())
}

tasks.named<Jar>("jar") {
	archiveClassifier.set("dev")
}

val shadowJarTask = tasks.named<ShadowJar>("shadowJar") {
	configurations = listOf(shadowCommon)
	archiveClassifier.set("dev-shadow")
	mergeServiceFiles()
	from(tasks.named("jarJar"))
}

val reobfJarTask = tasks.named<RemapJar>("reobfJar") {
	dependsOn(shadowJarTask)
	input.set(shadowJarTask.flatMap { it.archiveFile })
	archiveClassifier.set("")
}

tasks.named("assemble") {
	dependsOn(reobfJarTask)
}

setPrimaryBuildArchive(reobfJarTask)
