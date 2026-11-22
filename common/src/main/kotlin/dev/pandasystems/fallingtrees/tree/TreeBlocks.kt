package dev.pandasystems.fallingtrees.tree

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SaplingBlock

/** Shared block sets used to classify the world for the tree analysis. */
object TreeBlocks {
	/** Soil a tree can be rooted in. Extended at runtime by the `extraGroundBlocks` config option. */
	val GROUND: BlockMatcher = BlockMatcher.ofTags(
		BlockTags.DIRT,
		BlockTags.SAND,
		BlockTags.MUD,
		BlockTags.MOSS_BLOCKS,
		BlockTags.NYLIUM,
		BlockTags.TERRACOTTA,
		BlockTags.BASE_STONE_OVERWORLD,
		BlockTags.BASE_STONE_NETHER,
		BlockTags.SUPPORTS_VEGETATION,
		BlockTags.SUPPORTS_MANGROVE_PROPAGULE,
		BlockTags.SUPPORTS_CACTUS,
		BlockTags.SUPPORTS_BAMBOO,
		BlockTags.SUPPORTS_CHORUS_PLANT
	) or BlockMatcher.ofBlocks(
		Blocks.NETHERRACK,
		Blocks.SOUL_SAND,
		Blocks.SOUL_SOIL,
		Blocks.END_STONE,
		Blocks.GRAVEL,
		Blocks.CLAY,
		Blocks.FARMLAND,
		Blocks.MYCELIUM,
		Blocks.PODZOL,
		Blocks.ROOTED_DIRT,
		Blocks.MUDDY_MANGROVE_ROOTS,
		Blocks.SNOW_BLOCK
	)

	/** Things that legitimately touch a tree and say nothing about player builds. */
	val FILLER: BlockMatcher = BlockMatcher.ofTags(
		BlockTags.REPLACEABLE,
		BlockTags.FLOWERS,
		BlockTags.SNOW
	) or BlockMatcher.ofBlocks(
		Blocks.BROWN_MUSHROOM,
		Blocks.RED_MUSHROOM,
		Blocks.SWEET_BERRY_BUSH,
		Blocks.FERN,
		Blocks.LARGE_FERN
	) or BlockMatcher { it.block is SaplingBlock }

	/** Blocks that say "a player lives here", even without a block entity. */
	val INTENT: BlockMatcher = BlockMatcher.ofTags(
		BlockTags.DOORS,
		BlockTags.TRAPDOORS,
		BlockTags.BEDS
	) or BlockMatcher.ofBlocks(
		Blocks.CRAFTING_TABLE,
		Blocks.SMITHING_TABLE,
		Blocks.CARTOGRAPHY_TABLE,
		Blocks.FLETCHING_TABLE,
		Blocks.LOOM,
		Blocks.GRINDSTONE,
		Blocks.STONECUTTER,
		Blocks.ENCHANTING_TABLE
	)

	/** Block entities that do not mean a build: bee nests and signs fall with the tree. */
	val BLOCK_ENTITY_EXEMPT: BlockMatcher = BlockMatcher.ofBlocks(
		Blocks.BEE_NEST,
		Blocks.BEEHIVE
	) or BlockMatcher.ofTags(BlockTags.ALL_SIGNS)

	/**
	 * Logs nature never places: stripped logs, bark-on-all-sides wood and hyphae.
	 * Matched by name so that other mods' variants are covered without a tag.
	 */
	val PLACED_LOG_NAMES: BlockMatcher = BlockMatcher { state ->
		val path = BuiltInRegistries.BLOCK.getKey(state.block).path
		path.startsWith("stripped_") || path.endsWith("_wood") || path.endsWith("_hyphae")
	}
}
