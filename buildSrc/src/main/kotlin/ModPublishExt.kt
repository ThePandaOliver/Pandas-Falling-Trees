import me.modmuss50.mpp.ModPublishExtension
import me.modmuss50.mpp.ReleaseType
import org.gradle.api.Project
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.kotlin.dsl.apply
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.named
import java.io.File

private fun extractChangelogSection(changelogFile: File, version: String): String {
	if (!changelogFile.exists()) return "Release $version"
	val lines = changelogFile.readLines()
	val headerRegex = Regex("^##\\s+\\[?${Regex.escape(version)}]?(?:\\s.*)?$")
	val startIdx = lines.indexOfFirst { headerRegex.matches(it.trim()) }
	if (startIdx == -1) return "Release $version"

	val section = mutableListOf<String>()
	for (i in (startIdx + 1) until lines.size) {
		val trimmed = lines[i].trimStart()
		if (trimmed.startsWith("## ") && !trimmed.startsWith("###")) break
		section.add(lines[i])
	}
	return section.joinToString("\n").trim().ifEmpty { "Release $version" }
}

private fun resolveReleaseType(version: String): ReleaseType = when {
	version.contains("-alpha", ignoreCase = true) -> ReleaseType.ALPHA
	version.contains("-beta", ignoreCase = true) || version.contains("-rc", ignoreCase = true) -> ReleaseType.BETA
	else -> ReleaseType.STABLE
}

fun Project.configureModPublish(loader: String) {
	apply(plugin = "me.modmuss50.mod-publish-plugin")

	val modName = property("mod_name").toString()
	val modVersion = property("mod_version").toString()
	val mcVersion = property("minecraft_version").toString()
	val curseforgeId = findProperty("curseforge_project_id")?.toString()?.trim().orEmpty()
	val modrinthId = findProperty("modrinth_project_id")?.toString()?.trim().orEmpty()
	val loaderDisplay = when (loader.lowercase()) {
		"fabric" -> "Fabric"
		"neoforge" -> "NeoForge"
		else -> loader.replaceFirstChar { it.uppercase() }
	}

	val fallbackChangelog = extractChangelogSection(rootProject.file("CHANGELOG.md"), modVersion)

	val loaderEnabled = providers.environmentVariable("PUBLISH_${loader.uppercase()}")
		.map { !it.equals("false", ignoreCase = true) }
		.orElse(true)
		.get()
	if (!loaderEnabled) return

	val publishArchiveTaskName = listOf("remapJar", "reobfJar", "shadowJar")
		.first { it in tasks.names }

	extensions.configure<ModPublishExtension> {
		file.set(tasks.named<AbstractArchiveTask>(publishArchiveTaskName).flatMap { it.archiveFile })
		changelog.set(providers.environmentVariable("RELEASE_CHANGELOG").orElse(fallbackChangelog))
		type.set(resolveReleaseType(modVersion))
		modLoaders.add(loader.lowercase())
		displayName.set("$modName $modVersion ($loaderDisplay $mcVersion)")
		version.set("$modVersion+$mcVersion-${loader.lowercase()}")

		// Safe by default locally; CI sets PUBLISH_DRY_RUN=false for real releases.
		dryRun.set(
			providers.environmentVariable("PUBLISH_DRY_RUN")
				.map { it.equals("true", ignoreCase = true) }
				.orElse(true)
		)

		val enableCurseforge = providers.environmentVariable("PUBLISH_CURSEFORGE")
			.map { !it.equals("false", ignoreCase = true) }
			.orElse(true)
			.get()
		val enableModrinth = providers.environmentVariable("PUBLISH_MODRINTH")
			.map { !it.equals("false", ignoreCase = true) }
			.orElse(true)
			.get()

		if (enableCurseforge && curseforgeId.isNotEmpty()) {
			curseforge {
				projectId.set(curseforgeId)
				accessToken.set(providers.environmentVariable("CURSEFORGE_TOKEN"))
				minecraftVersions.add(mcVersion)
				clientRequired.set(true)
				serverRequired.set(true)
				requires("pandalib")
				if (loader.equals("fabric", ignoreCase = true)) {
					requires("fabric-api")
				}
			}
		}

		if (enableModrinth && modrinthId.isNotEmpty()) {
			modrinth {
				projectId.set(modrinthId)
				accessToken.set(providers.environmentVariable("MODRINTH_TOKEN"))
				minecraftVersions.add(mcVersion)
				requires("pandalib")
				if (loader.equals("fabric", ignoreCase = true)) {
					requires("fabric-api")
				}
			}
		}
	}
}
