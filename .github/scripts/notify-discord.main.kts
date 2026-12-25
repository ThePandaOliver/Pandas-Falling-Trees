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

fun extractJsonString(json: String, key: String): String {
	val keyToken = "\"$key\""
	val keyIdx = json.indexOf(keyToken)
	if (keyIdx == -1) return ""
	val colonIdx = json.indexOf(':', keyIdx + keyToken.length)
	if (colonIdx == -1) return ""
	val startQuote = json.indexOf('"', colonIdx + 1)
	if (startQuote == -1) return ""

	val sb = StringBuilder()
	var i = startQuote + 1
	while (i < json.length) {
		val ch = json[i]
		if (ch == '\\' && i + 1 < json.length) {
			when (json[i + 1]) {
				'n' -> sb.append('\n')
				'r' -> sb.append('\r')
				't' -> sb.append('\t')
				'"' -> sb.append('"')
				'\\' -> sb.append('\\')
				else -> sb.append(json[i + 1])
			}
			i += 2
		} else if (ch == '"') {
			break
		} else {
			sb.append(ch)
			i++
		}
	}
	return sb.toString()
}

val webhook = System.getenv("DISCORD_WEBHOOK")?.trim().orEmpty()
if (webhook.isEmpty()) {
	println("DISCORD_WEBHOOK secret not set, skipping Discord announcement.")
	exitProcess(0)
}

val mrSlug = System.getenv("MODRINTH_SLUG")?.trim().orEmpty()
val cfSlug = System.getenv("CURSEFORGE_SLUG")?.trim().orEmpty()

val metaFiles = File("release-meta")
	.listFiles { file -> file.extension == "json" }
	?.sortedByDescending { it.name }
	.orEmpty()

if (metaFiles.isEmpty()) {
	println("No release metadata found, skipping Discord announcement.")
	exitProcess(0)
}

val embeds = metaFiles.take(10).map { file ->
	val raw = file.readText()
	val modVersion = extractJsonString(raw, "mod_version")
	val mcVersion = extractJsonString(raw, "mc_version")
	val changelog = extractJsonString(raw, "changelog")
	val githubUrl = extractJsonString(raw, "github_url")

	val links = buildList {
		if (githubUrl.isNotEmpty()) add("[GitHub]($githubUrl)")
		if (mrSlug.isNotEmpty()) add("[Modrinth](https://modrinth.com/mod/$mrSlug)")
		if (cfSlug.isNotEmpty()) add("[CurseForge](https://www.curseforge.com/minecraft/mc-mods/$cfSlug)")
	}

	var desc = if (changelog.length > 3500) changelog.take(3500) + "\n..." else changelog
	if (links.isNotEmpty()) {
		desc += "\n\n" + links.joinToString(" • ")
	}

	val urlField = if (githubUrl.isNotEmpty()) """"url":${jsonEscape(githubUrl)},""" else ""
	"""{"title":${jsonEscape("Panda's Falling Trees $modVersion — Minecraft $mcVersion")},$urlField"description":${jsonEscape(desc)},"color":5763719,"footer":{"text":"Fabric & NeoForge"}}"""
}

val payload = """{"embeds":[${embeds.joinToString(",")}]}"""

val client = HttpClient.newHttpClient()
val request = HttpRequest.newBuilder()
	.uri(URI.create(webhook))
	.header("Content-Type", "application/json")
	.header("User-Agent", "FallingTrees-Release-Bot")
	.POST(HttpRequest.BodyPublishers.ofString(payload))
	.build()

val response = client.send(request, HttpResponse.BodyHandlers.ofString())
println("Discord webhook responded with ${response.statusCode()}")
if (response.statusCode() !in 200..299) {
	System.err.println(response.body())
	exitProcess(1)
}
