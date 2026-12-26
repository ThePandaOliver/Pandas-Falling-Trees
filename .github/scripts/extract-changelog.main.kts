#!/usr/bin/env kotlin

import java.io.File
import kotlin.system.exitProcess

val branch = args.getOrNull(1) ?: System.getenv("RELEASE_BRANCH") ?: "unknown"
val changelogFile = File("CHANGELOG.md")
if (!changelogFile.exists()) {
	System.err.println("::error::CHANGELOG.md not found on branch $branch.")
	exitProcess(1)
}

val changelog = changelogFile.readText().trim()
if (changelog.isEmpty()) {
	System.err.println("::error::CHANGELOG.md is empty on branch $branch.")
	exitProcess(1)
}

File("release_changelog.md").writeText("$changelog\n")

val githubEnv = System.getenv("GITHUB_ENV")
if (!githubEnv.isNullOrBlank()) {
	File(githubEnv).appendText("RELEASE_CHANGELOG<<EOF_CHANGELOG\n$changelog\nEOF_CHANGELOG\n")
} else {
	println(changelog)
}
