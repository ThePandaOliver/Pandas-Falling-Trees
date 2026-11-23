package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.config.CommonConfig
import dev.pandasystems.fallingtrees.modId
import dev.pandasystems.fallingtrees.tree.analysis.AnalysisParams
import dev.pandasystems.fallingtrees.tree.analysis.TreeAnalysis
import dev.pandasystems.fallingtrees.tree.analysis.TreeAnalyzer
import dev.pandasystems.fallingtrees.tree.analysis.TrunkShape
import dev.pandasystems.pandalib.core.handles.id
import net.minecraft.core.BlockPos
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import java.util.concurrent.CopyOnWriteArrayList

object TreeRegistry {
	private val definitions = CopyOnWriteArrayList<TreeDefinition>()

	val STANDARD_DECORATIONS: BlockMatcher = BlockMatcher.ofBlocks(
		Blocks.VINE,
		Blocks.COCOA,
		Blocks.BEE_NEST,
		Blocks.SHROOMLIGHT,
		Blocks.MOSS_CARPET,
		Blocks.PALE_MOSS_CARPET,
		Blocks.PALE_HANGING_MOSS,
		Blocks.CREAKING_HEART
	)

	val BAMBOO: TreeDefinition = TreeDefinition(
		id = id(modId, "bamboo"),
		shape = TrunkShape.COLUMN,
		logs = BlockMatcher.ofBlocks(Blocks.BAMBOO)
	)

	val CACTUS: TreeDefinition = TreeDefinition(
		id = id(modId, "cactus"),
		shape = TrunkShape.COLUMN,
		logs = BlockMatcher.ofBlocks(Blocks.CACTUS),
		decorations = BlockMatcher.ofBlocks(Blocks.CACTUS_FLOWER)
	)

	/** The stem is the trunk and the cap blocks are the canopy. */
	val GIANT_MUSHROOM: TreeDefinition = TreeDefinition(
		id = id(modId, "giant_mushroom"),
		logs = BlockMatcher.ofBlocks(Blocks.MUSHROOM_STEM),
		leaves = BlockMatcher.ofBlocks(Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK)
	)

	val NETHER_FUNGUS: TreeDefinition = TreeDefinition(
		id = id(modId, "nether_fungus"),
		logs = BlockMatcher.ofBlocks(
			Blocks.CRIMSON_STEM,
			Blocks.STRIPPED_CRIMSON_STEM,
			Blocks.CRIMSON_HYPHAE,
			Blocks.STRIPPED_CRIMSON_HYPHAE,
			Blocks.WARPED_STEM,
			Blocks.STRIPPED_WARPED_STEM,
			Blocks.WARPED_HYPHAE,
			Blocks.STRIPPED_WARPED_HYPHAE
		),
		leaves = BlockMatcher.ofTags(BlockTags.WART_BLOCKS),
		decorations = BlockMatcher.ofBlocks(
			Blocks.SHROOMLIGHT,
			Blocks.WEEPING_VINES,
			Blocks.WEEPING_VINES_PLANT
		),
		placedLogs = TreeBlocks.PLACED_LOG_NAMES
	)

	val CHORUS_PLANT: TreeDefinition = TreeDefinition(
		id = id(modId, "chorus_plant"),
		shape = TrunkShape.CARDINAL_6,
		logs = BlockMatcher.ofBlocks(Blocks.CHORUS_PLANT),
		leaves = BlockMatcher.ofBlocks(Blocks.CHORUS_FLOWER),
		minLeaves = 1
	)

	val MANGROVE_TREE: TreeDefinition = TreeDefinition(
		id = id(modId, "mangrove_tree"),
		logs = BlockMatcher.ofBlocks(
			Blocks.MANGROVE_LOG,
			Blocks.STRIPPED_MANGROVE_LOG,
			Blocks.MANGROVE_WOOD,
			Blocks.STRIPPED_MANGROVE_WOOD,
			Blocks.MANGROVE_ROOTS
		),
		leaves = BlockMatcher.ofBlocks(Blocks.MANGROVE_LEAVES) or BlockMatcher.ofTags(BlockTags.LEAVES),
		decorations = STANDARD_DECORATIONS or BlockMatcher.ofBlocks(Blocks.MANGROVE_PROPAGULE),
		placedLogs = TreeBlocks.PLACED_LOG_NAMES
	)

	val STANDARD_TREE: TreeDefinition = TreeDefinition(
		id = id(modId, "standard_tree"),
		logs = BlockMatcher.ofTags(BlockTags.LOGS, BlockTags.OVERWORLD_NATURAL_LOGS),
		leaves = BlockMatcher.ofTags(BlockTags.LEAVES, BlockTags.WART_BLOCKS),
		decorations = STANDARD_DECORATIONS,
		placedLogs = TreeBlocks.PLACED_LOG_NAMES
	)

	fun register(definition: TreeDefinition): TreeDefinition {
		definitions.removeIf { it.id == definition.id }
		definitions.add(definition)
		return definition
	}

	fun allDefinitions(): List<TreeDefinition> = definitions

	fun registerDefaults() {
		register(BAMBOO)
		register(CACTUS)
		register(GIANT_MUSHROOM)
		register(NETHER_FUNGUS)
		register(CHORUS_PLANT)
		register(MANGROVE_TREE)
		register(STANDARD_TREE)
	}

	fun isDefinitionEnabled(definition: TreeDefinition, config: CommonConfig): Boolean =
		when (definition.id) {
			BAMBOO.id -> config.enableBamboo
			CACTUS.id -> config.enableCactus
			GIANT_MUSHROOM.id -> config.enableGiantMushrooms
			NETHER_FUNGUS.id -> config.enableNetherFungi
			CHORUS_PLANT.id -> config.enableChorusPlants
			else -> true
		}

	fun findMatchingDefinitions(state: BlockState, config: CommonConfig): List<TreeDefinition> {
		val compiled = CompiledConfig.of(config)
		if (compiled.blacklist.matches(state)) return emptyList()

		return definitions.filter { def ->
			isDefinitionEnabled(def, config) &&
				(def.logs.matches(state) || (def.id == STANDARD_TREE.id && compiled.extraLogs.matches(state)))
		}
	}

	/**
	 * Analyses the tree around [origin], trying each definition that matches the origin block.
	 * Returns the first definition that makes the tree fall, otherwise the first rejection so callers can explain it.
	 */
	fun analyze(
		level: BlockGetter,
		origin: BlockPos,
		config: CommonConfig,
		lite: Boolean = false,
		detached: Boolean = false
	): TreeAnalysis? {
		val compiled = CompiledConfig.of(config)
		val originState = level.getBlockState(origin)
		if (compiled.blacklist.matches(originState)) return null

		var firstReject: TreeAnalysis? = null
		for (definition in findMatchingDefinitions(originState, config)) {
			val isStandard = definition.id == STANDARD_TREE.id
			val world = MinecraftTreeWorld(
				level = level,
				config = compiled,
				logs = if (isStandard) definition.logs or compiled.extraLogs else definition.logs,
				leaves = if (definition.hasLeaves) definition.leaves or compiled.extraLeaves else BlockMatcher.NONE,
				decorations = definition.decorations,
				placedLogs = definition.placedLogs
			)
			val params = AnalysisParams(
				shape = definition.shape,
				hasLeaves = definition.hasLeaves,
				requireFullGroundSeparation = config.requireFullGroundSeparation,
				maxTrunkBlocks = config.maxTrunkBlocks,
				maxLeafBlocks = config.maxLeafBlocks,
				maxLeafDistance = config.maxLeafDistance,
				minLeaves = definition.minLeaves ?: config.minLeavesRequired,
				maxForeignBlocks = config.maxForeignBlocks,
				treeSeparation = config.treeSeparation,
				scanRadius = config.maxScanRadius,
				lite = lite
			)
			val result = if (detached) {
				TreeAnalyzer.analyzeDetached(world, origin.asLong(), params)
			} else {
				TreeAnalyzer.analyze(world, origin.asLong(), params)
			}
			if (result is TreeAnalysis.Fall) return result
			if (firstReject == null) firstReject = result
		}
		return firstReject
	}
}
