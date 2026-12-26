#!/usr/bin/env kotlin

import java.io.File

data class ReleaseTarget(
	val branch: String,
	val modVersion: String,
	val mcVersion: String,
	val tag: String,
)

fun git(vararg args: String): Pair<Int, String> {
	val process = ProcessBuilder(listOf("git") + args)
		.redirectErrorStream(false)
		.start()
	val output = process.inputStream.bufferedReader().readText()
	val exitCode = process.waitFor()
	return exitCode to output
}

fun jsonEscape(value: String): String = buildString {
	append('"')
	for (ch in value) {
		when (ch) {
			'\\' -> append("\\\\")
			'"' -> append("\\\"")
			'\n' -> append("\\n")
			'\r' -> append("\\r")
			'\t' -> append("\\t")
			else -> append(ch)
		}
	}
	append('"')
}

val forceInput = System.getenv("FORCE_BRANCHES")?.trim().orEmpty()
val forceAll = forceInput.equals("all", ignoreCase = true)
val forcedBranches = if (forceAll || forceInput.isEmpty()) emptySet()
else forceInput.split(Regex("\\s+")).filter { it.isNotBlank() }.toSet()

val branches = if (forcedBranches.isNotEmpty()) {
	forcedBranches.toList()
} else {
	System.getenv("RELEASE_BRANCHES")
		?.split(Regex("\\s+"))
		?.filter { it.isNotBlank() }
		.orEmpty()
}

val toRelease = mutableListOf<ReleaseTarget>()

for (branch in branches) {
	val ref = "origin/$branch"
	if (git("rev-parse", "--verify", ref).first != 0) continue

	val (propsCode, propsText) = git("show", "$ref:gradle.properties")
	if (propsCode != 0) {
		println("::warning::No gradle.properties on $branch, skipping.")
		continue
	}

	val props = propsText.lineSequence()
		.map { it.trim() }
		.filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
		.associate { line ->
			val idx = line.indexOf('=')
			line.substring(0, idx).trim() to line.substring(idx + 1).trim()
		}

	val rawModVersion = props["mod_version"].orEmpty()
	val mcVersion = props["minecraft_version"].orEmpty()
	if (rawModVersion.isEmpty() || mcVersion.isEmpty()) {
		println("::warning::Missing mod_version or minecraft_version on $branch, skipping.")
		continue
	}

	val isForced = forceAll || branch in forcedBranches
	if (!isForced && rawModVersion.endsWith("-SNAPSHOT")) {
		println("Skipping $branch: $rawModVersion is a SNAPSHOT.")
		continue
	}

	// Extract major.minor from mod_version (supports "1.0" or "1.0.x")
	val baseMatch = Regex("""^(\d+\.\d+)""").find(rawModVersion.removeSuffix("-SNAPSHOT"))
	if (baseMatch == null) {
		println("::warning::Invalid mod_version '$rawModVersion' on $branch (expected major.minor), skipping.")
		continue
	}
	val majorMinor = baseMatch.groupValues[1]

	// Find all existing tags for this major.minor + mc_version: v<major>.<minor>.<patch>+<mc_version>
	val tagRegex = Regex("""^v${Regex.escape(majorMinor)}\.(\d+)\+${Regex.escape(mcVersion)}$""")
	val existingTags = git("tag", "-l", "v$majorMinor.*+$mcVersion").second
		.lineSequence()
		.map { it.trim() }
		.mapNotNull { t -> tagRegex.matchEntire(t)?.let { it.groupValues[1].toInt() to t } }
		.toList()

	val latest = existingTags.maxByOrNull { it.first }
	val nextPatch = if (latest == null) {
		0
	} else {
		val (latestPatch, latestTag) = latest
		val commitsSince = git("rev-list", "--count", "$latestTag..$ref").second.trim().toIntOrNull() ?: 0
		if (!isForced && commitsSince == 0) {
			println("Skipping $branch: no new commits since $latestTag.")
			continue
		}
		latestPatch + 1
	}

	val fullVersion = "$majorMinor.$nextPatch"
	val tag = "v$fullVersion+$mcVersion"
	println("Queued $branch for release: $tag")
	toRelease.add(ReleaseTarget(branch, fullVersion, mcVersion, tag))
}

val includeJson = toRelease.joinToString(",") { t ->
	"""{"branch":${jsonEscape(t.branch)},"mod_version":${jsonEscape(t.modVersion)},"mc_version":${jsonEscape(t.mcVersion)},"tag":${jsonEscape(t.tag)}}"""
}
val matrixJson = """{"include":[$includeJson]}"""
val hasReleases = if (toRelease.isNotEmpty()) "true" else "false"

val githubOutput = System.getenv("GITHUB_OUTPUT")
if (!githubOutput.isNullOrBlank()) {
	File(githubOutput).appendText("matrix=$matrixJson\nhas_releases=$hasReleases\n")
} else {
	println("matrix=$matrixJson")
	println("has_releases=$hasReleases")
}
