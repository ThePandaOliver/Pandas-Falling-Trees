package dev.pandasystems.fallingtrees.client.rendering.state

import dev.pandasystems.fallingtrees.client.rendering.TreeShape
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.max

class TreeBlockRenderState(
	private val shape: TreeShape,
	private val origin: BlockPos
) : MovingBlockRenderState() {
	var worldSkyLight = 15
	var worldBlockLight = 0

	override fun getBlockState(pos: BlockPos): BlockState =
		shape.blocks[pos.subtract(origin)] ?: Blocks.AIR.defaultBlockState()

	override fun getBrightness(layer: LightLayer, pos: BlockPos): Int {
		if (layer == LightLayer.BLOCK) return worldBlockLight
		return max(0, worldSkyLight - shape.shadowAt(pos.subtract(origin)))
	}
}
