package dev.pandasystems.fallingtrees

import dev.pandasystems.fallingtrees.config.fallingTreesConfig
import dev.pandasystems.fallingtrees.entity.TreeEntity
import dev.pandasystems.fallingtrees.tree.TreeExplosions
import dev.pandasystems.fallingtrees.tree.TreeFeller.modifyDestroyProgress
import dev.pandasystems.pandalib.core.event.ExplosionAfterBlocksEventContext
import dev.pandasystems.pandalib.core.event.ExplosionEvents
import dev.pandasystems.pandalib.core.event.PlayerBreakSpeedEventContext
import dev.pandasystems.pandalib.core.event.PlayerMiningEvents
import net.minecraft.world.level.Explosion
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.lang.reflect.Modifier

private object ExplosionAccess {
	private val doubleFields = Explosion::class.java.declaredFields
		.filter { !Modifier.isStatic(it.modifiers) && it.type == Double::class.javaPrimitiveType }
		.onEach { it.isAccessible = true }

	private val radiusField = Explosion::class.java.declaredFields
		.first { !Modifier.isStatic(it.modifiers) && it.type == Float::class.javaPrimitiveType }
		.apply { isAccessible = true }

	fun center(explosion: Explosion): Vec3 = Vec3(
		doubleFields[0].getDouble(explosion),
		doubleFields[1].getDouble(explosion),
		doubleFields[2].getDouble(explosion)
	)

	fun radius(explosion: Explosion): Float = radiusField.getFloat(explosion)
}

internal fun initializeEventHandler() {
	ExplosionEvents.afterBlocks.subscribe(::onExplosionDetonate)
	PlayerMiningEvents.breakSpeed.subscribe(::onPlayerMiningBreakSpeed)
}

private fun onExplosionDetonate(ctx: ExplosionAfterBlocksEventContext) = with(ctx) {
	val center = ExplosionAccess.center(explosion)
	val radius = ExplosionAccess.radius(explosion)
	TreeExplosions.onExplosion(level, center, radius, affectedBlocks)

	if (fallingTreesConfig.value.treesReactToExplosions) {
		val searchBox = AABB(center, center).inflate(radius * 2.0 + 32.0)
		for (tree in level.getEntitiesOfClass(TreeEntity::class.java, searchBox)) {
			tree.onExplosion(level, explosion, center, radius.toDouble())
		}
	}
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
