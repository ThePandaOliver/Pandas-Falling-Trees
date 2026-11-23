package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.config.fallingTreesCommonConfig
import dev.pandasystems.fallingtrees.tree.analysis.TreeAnalysis
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/**
 * Trees that an explosion cut off from the ground. Vanilla has already broken the blown blocks when this runs,
 * so any tree that now floats is thrown away from the blast.
 */
object TreeExplosions {
	private const val MAX_SEEDS = 48
	private const val MAX_TREES = 8

	fun onExplosion(level: ServerLevel, center: Vec3, radius: Float, blown: List<BlockPos>) {
		val config = fallingTreesCommonConfig.value
		if (!config.treesReactToExplosions || blown.isEmpty()) return

		val handled = HashSet<Long>()
		var seedsTried = 0
		var treesLaunched = 0

		for (blownPos in blown) {
			for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
				if (seedsTried >= MAX_SEEDS || treesLaunched >= MAX_TREES) return

				val seed = blownPos.offset(dx, dy, dz)
				val key = seed.asLong()
				if (key in handled) continue

				val state = level.getBlockState(seed)
				if (TreeRegistry.findMatchingDefinitions(state, config).isEmpty()) continue
				handled.add(key)
				seedsTried++

				val analysis = TreeRegistry.analyze(level, seed, config, detached = true) as? TreeAnalysis.Fall ?: continue
				handled.addAll(analysis.logs)

				val definition = TreeRegistry.findMatchingDefinitions(state, config).first()
				val entity = TreeFeller.fellDetached(level, analysis, definition, center, config)
				entity.launchFromBlast(center, radius.toDouble())
				treesLaunched++
			}
		}
	}
}
