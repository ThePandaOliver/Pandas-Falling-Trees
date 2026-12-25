@file:Suppress("UnstableApiUsage")

allprojects {
	group = property("mod_group").toString()
	version = providers.gradleProperty("publish_version")
		.orElse("${property("mod_version")}+${property("minecraft_version")}-SNAPSHOT")
		.get()
}
