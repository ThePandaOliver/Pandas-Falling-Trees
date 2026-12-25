package dev.pandasystems.fallingtrees.client.rendering

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.max

/**
 * The blocks of a tree and the sky light they had while standing. The world forgets both once the tree is cut,
 * so they are recreated here to keep the inside of the canopy dark.
 */
class TreeShape(val version: Int, treeBlocks: Map<BlockPos, BlockState>) {
	private companion object {
		const val FULL_LIGHT = 15
	}

	/** A copy, because the entity's map can change while the renderer is still reading. */
	val blocks: Map<BlockPos, BlockState> = HashMap(treeBlocks)

	/** Only holds positions that are shaded by the tree. Everything else is fully lit. */
	private val skyLight: Map<BlockPos, Int> = computeSkyLight()

	/** How many sky light levels the tree takes away at [pos]. */
	fun shadowAt(pos: BlockPos): Int = FULL_LIGHT - (skyLight[pos] ?: FULL_LIGHT)

	private fun computeSkyLight(): Map<BlockPos, Int> {
		if (blocks.isEmpty()) return emptyMap()

		val minY = blocks.keys.minOf { it.y } - 1
		val highestInColumn = HashMap<Pair<Int, Int>, Int>()
		for (pos in blocks.keys) highestInColumn.merge(pos.x to pos.z, pos.y, ::maxOf)

		// Every block, and all the air underneath one, is in the shade until light reaches it.
		val light = HashMap<BlockPos, Int>()
		for ((column, highest) in highestInColumn) {
			for (y in minY..highest) light[BlockPos(column.first, y, column.second)] = 0
		}

		// Light spreads inwards from the open sky, brightest first, losing at least one level per step.
		val queues = Array(FULL_LIGHT + 1) { ArrayDeque<BlockPos>() }
		fun spread(pos: BlockPos, from: Int) {
			val current = light[pos] ?: return
			val next = from - max(1, blocks[pos]?.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) ?: 0)
			if (next > current) {
				light[pos] = next
				queues[next].add(pos)
			}
		}

		for (pos in light.keys.toList()) {
			if (Direction.entries.any { pos.relative(it) !in light }) spread(pos, FULL_LIGHT)
		}
		for (level in FULL_LIGHT downTo 1) {
			while (queues[level].isNotEmpty()) {
				val pos = queues[level].removeFirst()
				for (direction in Direction.entries) spread(pos.relative(direction), level)
			}
		}
		return light
	}
}
