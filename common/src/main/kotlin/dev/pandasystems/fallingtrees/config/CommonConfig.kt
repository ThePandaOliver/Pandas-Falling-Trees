package dev.pandasystems.fallingtrees.config

import dev.pandasystems.fallingtrees.config.v0.ClientConfigV0
import dev.pandasystems.fallingtrees.config.v0.CommonConfigV0
import dev.pandasystems.fallingtrees.config.v0.MiningOptionEnum
import dev.pandasystems.fallingtrees.config.v0.common.TreeConfigFilter
import dev.pandasystems.fallingtrees.logger
import dev.pandasystems.pandalib.config.ConfigEngine
import dev.pandasystems.pandalib.config.codecs.ConfigComment
import dev.pandasystems.pandalib.config.codecs.JsonConfigCodec
import dev.pandasystems.pandalib.config.handle.ConfigHandle
import dev.pandasystems.pandalib.config.legacyConfigSpec
import dev.pandasystems.pandalib.config.migration.ConfigVersion
import dev.pandasystems.pandalib.config.schema.ConfigSchema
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
		schema = ConfigSchema.Disabled,
	)
	val clientV0 = legacyConfigSpec<ClientConfigV0>(
		store = FileConfigStore(configDir.resolve("fallingtrees-client.json")),
		codec = JsonConfigCodec(),
		schema = ConfigSchema.Disabled,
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
@ConfigComment("Configuration for Panda's Falling Trees")
data class CommonConfig(
	// Activation
	@ConfigComment("Disable crouch-to-toggle tree felling.")
	val disableCrouchMining: Boolean = false,
	@ConfigComment("Invert crouch behavior so you only fell trees while crouching.")
	val reverseCrouchMining: Boolean = false,
	@ConfigComment("Require an axe (or an item in customAllowedTools) to fell trees.")
	val requireAxe: Boolean = false,
	@ConfigComment("Extra allowed tool IDs or #tags (e.g. \"#minecraft:axes\").")
	val customAllowedTools: List<String> = emptyList(),

	// Costs
	@ConfigComment("Disable extra tool durability damage for felled trunk blocks.")
	val disableExtraToolDamage: Boolean = false,
	@ConfigComment("Stop tree felling before breaking the held tool (leaves at least 1 durability).")
	val preserveToolBeforeBreak: Boolean = true,
	@ConfigComment("Disable extra player food exhaustion per felled trunk block.")
	val disableExtraFoodExhaustion: Boolean = false,
	@ConfigComment("Food exhaustion added per extra felled trunk block.")
	val exhaustionPerBlock: Float = 0.005f,

	// Rules
	@ConfigComment("Require the mined trunk block to be fully separated from the ground before felling.")
	val requireFullGroundSeparation: Boolean = true,
	@ConfigComment("Prevent connected neighboring trees from being included in the same scan.")
	val treeSeparation: Boolean = true,
	@ConfigComment("Maximum horizontal scan radius in blocks from the mined origin.")
	val maxScanRadius: Int = 32,
	@ConfigComment("Maximum tolerated foreign blocks attached to a scanned tree.")
	val maxForeignBlocks: Int = 6,
	@ConfigComment("Maximum trunk blocks allowed in a single felled tree.")
	val maxTrunkBlocks: Int = 256,
	@ConfigComment("Maximum leaf blocks allowed in a single felled tree.")
	val maxLeafBlocks: Int = 512,
	@ConfigComment("Maximum distance in blocks leaves can be searched from trunk logs.")
	val maxLeafDistance: Int = 6,
	@ConfigComment("Minimum number of leaf blocks required for a standard tree to fall.")
	val minLeavesRequired: Int = 3,
	@ConfigComment("Break attached leaves immediately when a tree is felled.")
	val breakLeavesInstantly: Boolean = true,

	// Dynamic Mining Speed
	@ConfigComment("Scale mining time with tree trunk size.")
	val scaleMiningSpeedWithSize: Boolean = true,
	@ConfigComment("Mining time penalty coefficient per extra trunk block.")
	val miningSpeedPenaltyPerBlock: Float = 0.15f,
	@ConfigComment("Exponent applied to extra trunk block count in mining speed calculation.")
	val miningSpeedExponent: Float = 0.85f,
	@ConfigComment("Maximum multiplier applied to tree mining time.")
	val maxMiningTimeMultiplier: Float = 12.0f,

	// Falling Tree Entity Damage
	@ConfigComment("Allow falling trees to damage entities in their path.")
	val enableFallingTreeDamage: Boolean = true,
	@ConfigComment("Base impact damage dealt by a falling tree.")
	val baseFallingTreeDamage: Float = 2.0f,
	@ConfigComment("Additional impact damage per trunk block.")
	val damagePerTrunkBlock: Float = 0.5f,
	@ConfigComment("Maximum impact damage dealt by a single hit.")
	val maxFallingTreeDamage: Float = 20.0f,

	// Falling Physics
	@ConfigComment("Downward gravity acceleration applied to falling trees.")
	val treeGravity: Float = 0.08f,
	@ConfigComment("Bounciness coefficient when falling trees hit terrain.")
	val treeBounciness: Float = 0.25f,
	@ConfigComment("Surface friction applied to falling trees.")
	val treeFriction: Float = 0.8f,
	@ConfigComment("Allow explosions to detach and launch standing or falling trees.")
	val treesReactToExplosions: Boolean = true,
	@ConfigComment("Scale factor for explosion launch velocity.")
	val explosionLaunchScale: Float = 1.2f,

	// Built-in Special Flora Support
	@ConfigComment("Enable felling for cactus columns.")
	val enableCactus: Boolean = true,
	@ConfigComment("Enable felling for bamboo stalks.")
	val enableBamboo: Boolean = true,
	@ConfigComment("Enable felling for giant mushrooms.")
	val enableGiantMushrooms: Boolean = true,
	@ConfigComment("Enable felling for nether fungi.")
	val enableNetherFungi: Boolean = true,
	@ConfigComment("Enable felling for chorus plants.")
	val enableChorusPlants: Boolean = false,

	// Custom Block & Tag Extensions
	@ConfigComment("Extra log block IDs or #tags treated as standard tree logs.")
	val extraLogBlocks: List<String> = emptyList(),
	@ConfigComment("Extra leaf block IDs or #tags treated as tree leaves.")
	val extraLeafBlocks: List<String> = emptyList(),
	@ConfigComment("Block IDs or #tags excluded from tree felling.")
	val blacklistedBlocks: List<String> = emptyList(),
	@ConfigComment("Extra block IDs or #tags treated as solid ground.")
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
