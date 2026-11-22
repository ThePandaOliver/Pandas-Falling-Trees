package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.tree.analysis.BlockClass
import dev.pandasystems.fallingtrees.tree.analysis.Geo
import dev.pandasystems.fallingtrees.tree.analysis.TreeWorld
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty

/** Adapts a real level to the pure analysis. Reads every position at most once. */
class MinecraftTreeWorld(
	private val level: BlockGetter,
	private val config: CompiledConfig,
	private val logs: BlockMatcher,
	private val leaves: BlockMatcher,
	private val decorations: BlockMatcher,
	private val placedLogs: BlockMatcher
) : TreeWorld {
	private val cursor = BlockPos.MutableBlockPos()
	private val states = HashMap<Long, BlockState>()
	private val classes = HashMap<Long, BlockClass>()

	private fun stateAt(pos: Long): BlockState =
		states.getOrPut(pos) { level.getBlockState(cursor.set(pos)) }

	override fun classify(pos: Long): BlockClass =
		classes.getOrPut(pos) { classifyState(stateAt(pos)) }

	private fun classifyState(state: BlockState): BlockClass {
		if (state.isAir) return BlockClass.AIR
		if (config.blacklist.matches(state)) return BlockClass.FOREIGN
		if (logs.matches(state)) {
			return if (placedLogs.matches(state)) BlockClass.PLACED_LOG else BlockClass.LOG
		}
		if (leaves.matches(state)) {
			// Leaves placed by a player are persistent, world generation never sets that.
			val persistent = state.hasProperty(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.PERSISTENT)
			return if (persistent) BlockClass.FOREIGN else BlockClass.LEAF
		}
		if (decorations.matches(state)) return BlockClass.DECORATION
		if (config.ground.matches(state)) return BlockClass.GROUND
		if (!state.fluidState.isEmpty || TreeBlocks.FILLER.matches(state)) return BlockClass.FILLER
		if (TreeBlocks.INTENT.matches(state)) return BlockClass.INTENT
		if (state.hasBlockEntity() && !TreeBlocks.BLOCK_ENTITY_EXEMPT.matches(state)) return BlockClass.INTENT
		return BlockClass.FOREIGN
	}

	override fun leafDistance(pos: Long): Int {
		val state = stateAt(pos)
		return if (state.hasProperty(LeavesBlock.DISTANCE)) state.getValue(LeavesBlock.DISTANCE) else 0
	}

	override fun attachMask(pos: Long): Int {
		val state = stateAt(pos)
		var mask = 0
		// Vines and other multi-face blocks name their faces after the directions.
		for ((i, direction) in Direction.entries.withIndex()) {
			val property = state.properties.firstOrNull { it.name == direction.serializedName } as? BooleanProperty
			if (property != null && state.getValue(property)) mask = mask or (1 shl i)
		}
		if (mask != 0) return mask
		if (state.`is`(Blocks.COCOA) && state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
			return 1 shl state.getValue(BlockStateProperties.HORIZONTAL_FACING).ordinal
		}
		return Geo.ALL_FACES
	}
}
