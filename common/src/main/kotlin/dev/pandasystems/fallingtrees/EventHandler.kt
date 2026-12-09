package dev.pandasystems.fallingtrees

import dev.pandasystems.fallingtrees.tree.TreeExplosions
import dev.pandasystems.fallingtrees.tree.TreeFeller.modifyDestroyProgress
import dev.pandasystems.pandalib.core.event.ExplosionAfterBlocksEventContext
import dev.pandasystems.pandalib.core.event.ExplosionEvents
import dev.pandasystems.pandalib.core.event.PlayerBreakSpeedEventContext
import dev.pandasystems.pandalib.core.event.PlayerMiningEvents

internal fun initializeEventHandler() {
	ExplosionEvents.afterBlocks.subscribe(::onExplosionDetonate)
	PlayerMiningEvents.breakSpeed.subscribe(::onPlayerMiningBreakSpeed)
}

private fun onExplosionDetonate(ctx: ExplosionAfterBlocksEventContext) = with(ctx) {
	TreeExplosions.onExplosion(level, center, radius, affectedBlocks)
}

private fun onPlayerMiningBreakSpeed(ctx: PlayerBreakSpeedEventContext) = with(ctx) {
	val baseProgress = newSpeed
	val pos = pos

	if (pos != null) {
		val modified = modifyDestroyProgress(baseProgress, state, player, level, pos)
		if (modified != baseProgress) {
			ctx.newSpeed = modified
		}
	}
}