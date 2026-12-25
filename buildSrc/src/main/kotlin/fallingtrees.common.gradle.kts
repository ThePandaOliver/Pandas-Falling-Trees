plugins {
	id("fallingtrees.kotlin")
	id("net.fabricmc.fabric-loom-remap")
}

dependencies {
	"minecraft"("com.mojang:minecraft:${project.property("minecraft_version")}")
	"mappings"(loom.officialMojangMappings())
	"modCompileOnly"("net.fabricmc:fabric-loader:${project.property("fabric_loader_version")}")
}

val devJarTask = tasks.named<Jar>("jar")

configurations.named("apiElements").configure {
	outgoing.artifacts.clear()
	outgoing.artifact(devJarTask)
}

configurations.named("runtimeElements").configure {
	outgoing.artifacts.clear()
	outgoing.artifact(devJarTask)
}

tasks.named("remapJar") {
	enabled = false
}
