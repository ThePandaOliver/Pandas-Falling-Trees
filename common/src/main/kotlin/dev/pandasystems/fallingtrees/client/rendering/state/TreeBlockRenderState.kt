package dev.pandasystems.fallingtrees.client.rendering.state

import dev.pandasystems.fallingtrees.client.rendering.TreeShape
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockAndTintGetter
import net.minecraft.world.level.ColorResolver
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.lighting.LevelLightEngine
import net.minecraft.world.level.material.FluidState
import kotlin.math.max

class TreeBlockRenderState(
	private val level: ClientLevel,
	private val shape: TreeShape,
	private val origin: BlockPos
) : BlockAndTintGetter {
	var worldSkyLight = 15
	var worldBlockLight = 0

	override fun getShade(direction: Direction, shade: Boolean): Float = level.getShade(direction, shade)

	override fun getLightEngine(): LevelLightEngine = level.lightEngine

	override fun getBlockTint(pos: BlockPos, resolver: ColorResolver): Int = level.getBlockTint(pos, resolver)

	override fun getBlockEntity(pos: BlockPos): BlockEntity? = null

	override fun getBlockState(pos: BlockPos): BlockState =
		shape.blocks[pos.subtract(origin)] ?: Blocks.AIR.defaultBlockState()

	override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState

	override fun getHeight(): Int = level.height

	override fun getMinBuildHeight(): Int = level.minBuildHeight

	override fun getBrightness(layer: LightLayer, pos: BlockPos): Int {
		if (layer == LightLayer.BLOCK) return worldBlockLight
		return max(0, worldSkyLight - shape.shadowAt(pos.subtract(origin)))
	}
}
