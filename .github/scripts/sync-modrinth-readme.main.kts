#!/usr/bin/env kotlin

import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.system.exitProcess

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

val readmeFile = File("README.md")
if (!readmeFile.exists()) {
	System.err.println("::error::README.md not found.")
	exitProcess(1)
}

fun rewriteRelativeImages(markdown: String, repo: String, branch: String): String {
	if (repo.isEmpty()) return markdown
	val baseUrl = "https://raw.githubusercontent.com/$repo/$branch/"

	fun toRawUrl(path: String): String {
		val trimmed = path.trim()
		if (trimmed.startsWith("http://", ignoreCase = true) ||
			trimmed.startsWith("https://", ignoreCase = true) ||
			trimmed.startsWith("data:", ignoreCase = true) ||
			trimmed.startsWith("#")
		) return path
		val cleaned = trimmed.removePrefix("./").removePrefix("/")
		return baseUrl + cleaned
	}

	val mdImageRegex = Regex("""!\[([^]]*)]\(\s*([^\s)]+)([^)]*)\)""")
	var result = mdImageRegex.replace(markdown) { match ->
		val alt = match.groupValues[1]
		val path = match.groupValues[2]
		val rest = match.groupValues[3]
		"![$alt](${toRawUrl(path)}$rest)"
	}

	val htmlImgRegex = Regex("""(<img\b[^>]*?\bsrc\s*=\s*)(["'])([^"']+)\2""", RegexOption.IGNORE_CASE)
	result = htmlImgRegex.replace(result) { match ->
		val prefix = match.groupValues[1]
		val quote = match.groupValues[2]
		val path = match.groupValues[3]
		"$prefix$quote${toRawUrl(path)}$quote"
	}

	return result
}

fun filterForPlatform(markdown: String, platform: String): String {
	val excludeRegex = Regex(
		"""<!--\s*exclude:([a-zA-Z0-9_,\s-]+)\s*-->[\s\S]*?<!--\s*end:exclude\s*-->\r?\n?""",
		RegexOption.IGNORE_CASE
	)
	var result = excludeRegex.replace(markdown) { match ->
		val targets = match.groupValues[1].split(",").map { it.trim().lowercase() }
		if (platform.lowercase() in targets) "" else match.value
	}

	val onlyCommentRegex = Regex(
		"""<!--\s*only:([a-zA-Z0-9_,\s-]+)\r?\n([\s\S]*?)-->\r?\n?""",
		RegexOption.IGNORE_CASE
	)
	result = onlyCommentRegex.replace(result) { match ->
		val targets = match.groupValues[1].split(",").map { it.trim().lowercase() }
		if (platform.lowercase() in targets) match.groupValues[2].trimEnd() + "\n" else ""
	}

	result = Regex("""<!--\s*(?:exclude:[a-zA-Z0-9_,\s-]+|end:exclude)\s*-->\r?\n?""", RegexOption.IGNORE_CASE)
		.replace(result, "")

	return result.trim() + "\n"
}

val repo = System.getenv("GITHUB_REPOSITORY")?.trim().orEmpty()
val branch = System.getenv("README_BRANCH")?.trim()?.ifEmpty { "master" } ?: "master"
val rawReadme = readmeFile.readText()

val curseforgeBody = rewriteRelativeImages(filterForPlatform(rawReadme, "curseforge"), repo, branch)
val modrinthBody = rewriteRelativeImages(filterForPlatform(rawReadme, "modrinth"), repo, branch)

val outFile = File(System.getenv("CURSEFORGE_README_OUT")?.takeIf { it.isNotBlank() } ?: "curseforge_readme.md")
outFile.writeText(curseforgeBody)
println("Wrote CurseForge-ready README to ${outFile.path}")

val token = System.getenv("MODRINTH_TOKEN")?.trim().orEmpty()
if (token.isEmpty()) {
	println("MODRINTH_TOKEN not set, skipping Modrinth README sync.")
	exitProcess(0)
}

val props = File("gradle.properties").readLines()
	.map { it.trim() }
	.filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
	.associate { line ->
		val idx = line.indexOf('=')
		line.substring(0, idx).trim() to line.substring(idx + 1).trim()
	}

val projectId = props["modrinth_project_id"].orEmpty()
if (projectId.isEmpty()) {
	println("modrinth_project_id not set in gradle.properties, skipping Modrinth README sync.")
	exitProcess(0)
}

val payload = """{"body":${jsonEscape(modrinthBody)}}"""

val client = HttpClient.newHttpClient()
val request = HttpRequest.newBuilder()
	.uri(URI.create("https://api.modrinth.com/v2/project/$projectId"))
	.header("Authorization", token)
	.header("Content-Type", "application/json")
	.header("User-Agent", "FallingTrees-Release-Bot")
	.method("PATCH", HttpRequest.BodyPublishers.ofString(payload))
	.build()

val response = client.send(request, HttpResponse.BodyHandlers.ofString())
println("Modrinth README sync responded with ${response.statusCode()}")
if (response.statusCode() !in 200..299) {
	System.err.println(response.body())
	exitProcess(1)
}
