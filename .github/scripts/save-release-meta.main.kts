#!/usr/bin/env kotlin

import java.io.File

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

val branch = System.getenv("RELEASE_BRANCH").orEmpty()
val modVersion = System.getenv("MOD_VERSION").orEmpty()
val mcVersion = System.getenv("MC_VERSION").orEmpty()
val tag = System.getenv("RELEASE_TAG").orEmpty()
val githubUrl = System.getenv("GITHUB_RELEASE_URL").orEmpty()
val changelog = File("release_changelog.md").readText().trim()

val outDir = File("release-meta").apply { mkdirs() }
val json = """
{
  "branch": ${jsonEscape(branch)},
  "mod_version": ${jsonEscape(modVersion)},
  "mc_version": ${jsonEscape(mcVersion)},
  "tag": ${jsonEscape(tag)},
  "changelog": ${jsonEscape(changelog)},
  "github_url": ${jsonEscape(githubUrl)}
}
""".trimIndent() + "\n"

File(outDir, "$mcVersion.json").writeText(json)
