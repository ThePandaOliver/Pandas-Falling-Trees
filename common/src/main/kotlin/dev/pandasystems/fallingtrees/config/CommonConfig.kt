package dev.pandasystems.fallingtrees.config

import dev.pandasystems.fallingtrees.config.v0.ClientConfigV0
import dev.pandasystems.fallingtrees.config.v0.CommonConfigV0
import dev.pandasystems.fallingtrees.config.v0.MiningOptionEnum
import dev.pandasystems.fallingtrees.config.v0.common.TreeConfigFilter
import dev.pandasystems.fallingtrees.logger
import dev.pandasystems.pandalib.config.ConfigEngine
import dev.pandasystems.pandalib.config.codecs.JsonConfigCodec
import dev.pandasystems.pandalib.config.handle.ConfigHandle
import dev.pandasystems.pandalib.config.legacyConfigSpec
import dev.pandasystems.pandalib.config.migration.ConfigVersion
import dev.pandasystems.pandalib.config.store.FileConfigStore
import dev.pandasystems.pandalib.core.platform.MinecraftPaths
import kotlinx.serialization.Serializable

lateinit var fallingTreesConfig: ConfigHandle<CommonConfig>
	private set

fun initConfigs() {
	val configDir = MinecraftPaths.configPath

	// TODO: Adjust legacy v0 file names/paths to match the previous release's exact config files.
	val commonV0 = legacyConfigSpec<CommonConfigV0>(
		store = FileConfigStore(configDir.resolve("fallingtrees-common.json")),
		codec = JsonConfigCodec(),
	)
	val clientV0 = legacyConfigSpec<ClientConfigV0>(
		store = FileConfigStore(configDir.resolve("fallingtrees-client.json")),
		codec = JsonConfigCodec(),
	)

	fallingTreesConfig = ConfigEngine.load(
		store = FileConfigStore(configDir.resolve("falling-trees.json")),
		default = ::CommonConfig,
		codec = JsonConfigCodec(),
	) {
		merge(commonV0, clientV0) { common, client ->
			migrateFromV0(common, client)
		}

		onMigrated { event ->
			logger.info("Migrated Falling Trees config from v${event.fromVersion} to v${event.toVersion}")
		}
	}
}

@Serializable
@ConfigVersion(1)
data class CommonConfig(
	// Activation
	val disableCrouchMining: Boolean = false,
	val reverseCrouchMining: Boolean = false,
	val requireAxe: Boolean = false,
	val customAllowedTools: List<String> = emptyList(),

	// Costs
	val disableExtraToolDamage: Boolean = false,
	val preserveToolBeforeBreak: Boolean = true,
	val disableExtraFoodExhaustion: Boolean = false,
	val exhaustionPerBlock: Float = 0.005f,

	// Rules
	val requireFullGroundSeparation: Boolean = true,
	val treeSeparation: Boolean = true,
	val maxScanRadius: Int = 32,
	val maxForeignBlocks: Int = 6,
	val maxTrunkBlocks: Int = 256,
	val maxLeafBlocks: Int = 512,
	val maxLeafDistance: Int = 6,
	val minLeavesRequired: Int = 3,
	val breakLeavesInstantly: Boolean = true,

	// Dynamic Mining Speed
	val scaleMiningSpeedWithSize: Boolean = true,
	val miningSpeedPenaltyPerBlock: Float = 0.15f,
	val miningSpeedExponent: Float = 0.85f,
	val maxMiningTimeMultiplier: Float = 12.0f,

	// Falling Tree Entity Damage
	val enableFallingTreeDamage: Boolean = true,
	val baseFallingTreeDamage: Float = 2.0f,
	val damagePerTrunkBlock: Float = 0.5f,
	val maxFallingTreeDamage: Float = 20.0f,

	// Falling Physics
	val treeGravity: Float = 0.08f,
	val treeBounciness: Float = 0.25f,
	val treeFriction: Float = 0.8f,
	val treesReactToExplosions: Boolean = true,
	val explosionLaunchScale: Float = 1.2f,

	// Built-in Special Flora Support
	val enableCactus: Boolean = true,
	val enableBamboo: Boolean = true,
	val enableGiantMushrooms: Boolean = true,
	val enableNetherFungi: Boolean = true,
	val enableChorusPlants: Boolean = false,

	// Custom Block & Tag Extensions
	val extraLogBlocks: List<String> = emptyList(),
	val extraLeafBlocks: List<String> = emptyList(),
	val blacklistedBlocks: List<String> = emptyList(),
	val extraGroundBlocks: List<String> = emptyList(),
)

internal fun migrateFromV0(common: CommonConfigV0?, client: ClientConfigV0?): CommonConfig {
	val defaults = CommonConfig()
	val generic = common?.trees?.genericTree
	val vertical = common?.trees?.verticalTree

	val bothChop = client != null &&
		client.miningShould == MiningOptionEnum.CHOP_TREE &&
		client.miningWhileCrouchingShould == MiningOptionEnum.CHOP_TREE
	val reversed = client != null &&
		client.miningShould == MiningOptionEnum.MINE_SINGLE_BLOCK &&
		client.miningWhileCrouchingShould == MiningOptionEnum.CHOP_TREE

	val customTools = generic?.allowedToolFilter
		?.toConfigEntries(ignoredTags = setOf("minecraft:axes"))
		.orEmpty()

	val extraLogs = generic?.logFilter
		?.toConfigEntries(ignoredTags = setOf("minecraft:logs"))
		.orEmpty()

	val extraLeaves = generic?.leavesFilter
		?.toConfigEntries(ignoredTags = setOf("minecraft:leaves"))
		.orEmpty()

	val blacklist = buildList {
		generic?.logFilter?.blacklist?.let(::addAll)
		generic?.leavesFilter?.blacklist?.let(::addAll)
		vertical?.filter?.blacklist?.let(::addAll)
	}.distinct()

	return defaults.copy(
		disableCrouchMining = (common?.disableCrouchMining ?: false) || bothChop,
		reverseCrouchMining = reversed,
		requireAxe = generic?.requireTool ?: defaults.requireAxe,
		customAllowedTools = customTools,

		disableExtraToolDamage = common?.disableExtraToolDamage ?: defaults.disableExtraToolDamage,
		disableExtraFoodExhaustion = common?.disableExtraFoodExhaustion ?: defaults.disableExtraFoodExhaustion,

		maxTrunkBlocks = generic?.algorithm?.maxLogAmount ?: defaults.maxTrunkBlocks,
		maxLeafDistance = generic?.algorithm?.maxLeavesRadius ?: defaults.maxLeafDistance,

		scaleMiningSpeedWithSize = !(common?.dynamicMiningSpeed?.disable ?: false),
		maxMiningTimeMultiplier = common?.dynamicMiningSpeed?.maxSpeedMultiplication ?: defaults.maxMiningTimeMultiplier,

		enableCactus = if (vertical == null) defaults.enableCactus else vertical.enabled && "minecraft:cactus" in vertical.filter.whitelist,
		enableBamboo = if (vertical == null) defaults.enableBamboo else vertical.enabled && "minecraft:bamboo" in vertical.filter.whitelist,
		enableGiantMushrooms = common?.trees?.mushroomTree?.enabled ?: defaults.enableGiantMushrooms,
		enableNetherFungi = common?.trees?.mushroomTree?.enabled ?: defaults.enableNetherFungi,
		enableChorusPlants = common?.trees?.chorusTree?.enabled ?: defaults.enableChorusPlants,

		extraLogBlocks = extraLogs,
		extraLeafBlocks = extraLeaves,
		blacklistedBlocks = blacklist,
	)
}

private fun TreeConfigFilter.toConfigEntries(ignoredTags: Set<String> = emptySet()): List<String> =
	(whitelistedTags.filterNot { it in ignoredTags }.map { "#$it" } + whitelist).distinct()
