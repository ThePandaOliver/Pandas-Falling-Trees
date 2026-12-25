package dev.pandasystems.fallingtrees.config.v0.common

import kotlinx.serialization.Serializable

@Serializable
data class TreeConfigs(
	val genericTree: GenericTreeConfig = GenericTreeConfig(),
	val verticalTree: VerticalTreeConfig = VerticalTreeConfig(),
	val chorusTree: ChorusTreeConfig = ChorusTreeConfig(),
	val mushroomTree: MushroomTreeConfig = MushroomTreeConfig()
)

@Serializable
sealed class TreeConfig(
	var enabled: Boolean = true,
	var requireTool: Boolean = false,
	val allowedToolFilter: TreeConfigFilter = TreeConfigFilter()
)

@Serializable
class TreeConfigFilter(
	var whitelistedTags: MutableList<String> = mutableListOf(),
	var whitelist: MutableList<String> = mutableListOf(),
	var blacklist: MutableList<String> = mutableListOf()
)

@Serializable
data class GenericTreeConfig(
	val algorithm: Algorithm = Algorithm(),
	val logFilter: TreeConfigFilter = TreeConfigFilter(
		whitelistedTags = mutableListOf("minecraft:logs"),
	),
	val leavesFilter: TreeConfigFilter = TreeConfigFilter(
		whitelistedTags = mutableListOf("minecraft:leaves"),
	)
) : TreeConfig(
	allowedToolFilter = TreeConfigFilter(
		whitelistedTags = mutableListOf("minecraft:axes"),
	)
)

@Serializable
data class Algorithm(
	var maxLeavesRadius: Int = 7,
	var maxLogAmount: Int = 256,
	var shouldIgnorePersistentLeaves: Boolean = true
)

@Serializable
data class VerticalTreeConfig(
	val filter: TreeConfigFilter = TreeConfigFilter(
		whitelist = mutableListOf(
			"minecraft:cactus",
			"minecraft:bamboo"
		),
	)
) : TreeConfig()

@Serializable
class ChorusTreeConfig : TreeConfig()

@Serializable
class MushroomTreeConfig : TreeConfig()
