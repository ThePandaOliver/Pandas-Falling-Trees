import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import net.fabricmc.loom.task.RemapJarTask
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.jvm.tasks.Jar

plugins {
	id("fallingtrees.kotlin")
	id("com.google.devtools.ksp")
	id("net.fabricmc.fabric-loom-remap")
	id("com.gradleup.shadow")
}

val common = configurations.create("common") {
	isCanBeResolved = true
	isCanBeConsumed = false
}

val shadowCommon = configurations.create("shadowCommon") {
	isCanBeResolved = true
	isCanBeConsumed = false
}

configurations.named("compileClasspath").configure {
	extendsFrom(common)
}
configurations.named("runtimeClasspath").configure {
	extendsFrom(common)
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
	"minecraft"("com.mojang:minecraft:${project.property("minecraft_version")}")
	"mappings"(loom.officialMojangMappings())
	"modImplementation"("net.fabricmc:fabric-loader:${project.property("fabric_loader_version")}")
	"modImplementation"("net.fabricmc.fabric-api:fabric-api:${project.property("fabric_api_version")}")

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
}

val remapJarTask = tasks.named<RemapJarTask>("remapJar") {
	dependsOn(shadowJarTask)
	inputFile.set(shadowJarTask.flatMap { it.archiveFile })
	archiveClassifier.set("")
}

tasks.named("assemble") {
	dependsOn(remapJarTask)
}

setPrimaryBuildArchive(remapJarTask)
