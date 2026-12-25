plugins {
	id("fallingtrees.forge")
}

evaluationDependsOn(":common")

base {
	archivesName.set("fallingtrees-forge")
}

val commonMainSourceSet = project(":common").extensions.getByType<SourceSetContainer>()["main"]

dependencies {
	"common"(project(":common")) { isTransitive = false }
	"shadowCommon"(project(":common")) { isTransitive = false }

	modApi(libs.pandalib.forge) { isChanging = true }
}

legacyForge {
	runs {
		create("client") {
			client()
			ideName = "Forge Client"
			ideFolderName = "Forge"
			gameDirectory.set(rootProject.file(".runs/client"))
		}
		create("server") {
			server()
			ideName = "Forge Server"
			ideFolderName = "Forge"
			gameDirectory.set(rootProject.file(".runs/server"))
		}
	}

	mods {
		create(project.property("mod_id") as String) {
			sourceSet(sourceSets.main.get())
			sourceSet(commonMainSourceSet)
		}
	}
}

tasks.processResources {
	val replaceProperties = mapOf(
		"mod_id" to project.property("mod_id"),
		"mod_name" to project.property("mod_name"),
		"mod_version" to project.property("mod_version"),
		"mod_description" to project.property("mod_description"),
		"mod_authors" to project.property("mod_authors"),
		"mod_license" to project.property("mod_license"),
		"minecraft_version" to project.property("minecraft_version"),
		"forge_version" to project.property("forge_version")
	)
	inputs.properties(replaceProperties)
	filesMatching(listOf("META-INF/mods.toml", "pack.mcmeta")) {
		expand(replaceProperties)
	}
}

configureFallingTreesPublishing("fallingtrees-forge")
configureModPublish("forge")
