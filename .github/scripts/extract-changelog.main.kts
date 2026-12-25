#!/usr/bin/env kotlin

import java.io.File
import kotlin.system.exitProcess

val version = args.getOrNull(0) ?: System.getenv("MOD_VERSION") ?: run {
	System.err.println("::error::MOD_VERSION argument or env var is required.")
	exitProcess(1)
}
val branch = args.getOrNull(1) ?: System.getenv("RELEASE_BRANCH") ?: "unknown"

val changelogFile = File("CHANGELOG.md")
if (!changelogFile.exists()) {
	System.err.println("::error::CHANGELOG.md not found on branch $branch.")
	exitProcess(1)
}

val lines = changelogFile.readLines()
val headerRegex = Regex("^##\\s+\\[?${Regex.escape(version)}]?(?:\\s.*)?$")
val startIdx = lines.indexOfFirst { headerRegex.matches(it.trim()) }
if (startIdx == -1) {
	System.err.println("::error::No section '## [$version]' found in CHANGELOG.md on branch $branch.")
	exitProcess(1)
}

val body = mutableListOf<String>()
for (i in (startIdx + 1) until lines.size) {
	val trimmed = lines[i].trimStart()
	if (trimmed.startsWith("## ") && !trimmed.startsWith("###")) break
	body.add(lines[i])
}

val changelog = body.joinToString("\n").trim()
if (changelog.isEmpty()) {
	System.err.println("::error::Changelog section '## [$version]' is empty.")
	exitProcess(1)
}

File("release_changelog.md").writeText("$changelog\n")

val githubEnv = System.getenv("GITHUB_ENV")
if (!githubEnv.isNullOrBlank()) {
	File(githubEnv).appendText("RELEASE_CHANGELOG<<EOF_CHANGELOG\n$changelog\nEOF_CHANGELOG\n")
} else {
	println(changelog)
}
