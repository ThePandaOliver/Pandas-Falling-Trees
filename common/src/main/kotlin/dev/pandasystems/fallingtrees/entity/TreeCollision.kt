package dev.pandasystems.fallingtrees.entity

import dev.pandasystems.fallingtrees.tree.TreeRegistry
import kotlin.math.floor
import net.minecraft.core.BlockPos
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB

class MinecraftTerrain(private val level: Level) : TreeTerrain {
  private val shapeCache = HashMap<Long, List<AABB>>()
  private val ignoredCache = HashMap<BlockState, Boolean>()
  private val cursor = BlockPos.MutableBlockPos()

  fun beginTick() {
    shapeCache.clear()
  }

  private fun isIgnored(state: BlockState): Boolean =
      ignoredCache.getOrPut(state) {
        state.isAir ||
            state.`is`(BlockTags.LEAVES) ||
            state.`is`(BlockTags.WART_BLOCKS) ||
            TreeRegistry.allDefinitions().any { it.leaves.matches(state) }
      }

  private fun boxesAt(x: Int, y: Int, z: Int): List<AABB> =
      shapeCache.getOrPut(BlockPos.asLong(x, y, z)) {
        cursor.set(x, y, z)

        // Chunks that are not loaded count as solid, so the tree never falls into the void.
        if (!level.isLoaded(cursor))
            return@getOrPut listOf(
                AABB(
                    x.toDouble(),
                    y.toDouble(),
                    z.toDouble(),
                    x + 1.0,
                    y + 1.0,
                    z + 1.0,
                ),
            )

        val state = level.getBlockState(cursor)
        if (isIgnored(state)) return@getOrPut emptyList()
        val shape = state.getCollisionShape(level, cursor)
        if (shape.isEmpty) return@getOrPut emptyList()
        shape.toAabbs().map { it.move(x.toDouble(), y.toDouble(), z.toDouble()) }
      }

  override fun forEachBox(
      minX: Double,
      minY: Double,
      minZ: Double,
      maxX: Double,
      maxY: Double,
      maxZ: Double,
      visitor: BoxVisitor,
  ) {
    for (bx in floor(minX).toInt()..floor(maxX).toInt()) {
      for (by in floor(minY).toInt()..floor(maxY).toInt()) {
        for (bz in floor(minZ).toInt()..floor(maxZ).toInt()) {
          for (box in boxesAt(bx, by, bz)) {
            if (box.maxX < minX || box.minX > maxX) continue
            if (box.maxY < minY || box.minY > maxY) continue
            if (box.maxZ < minZ || box.minZ > maxZ) continue
            visitor.visit(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)
          }
        }
      }
    }
  }
}
