package dev.pandasystems.fallingtrees.client.rendering

import com.mojang.blaze3d.vertex.PoseStack
import dev.pandasystems.fallingtrees.client.rendering.state.TreeBlockRenderState
import dev.pandasystems.fallingtrees.client.rendering.state.TreeRenderState
import dev.pandasystems.fallingtrees.entity.TreeEntity
import dev.pandasystems.pandalib.core.lifecycle.ClientLifecycle
import net.minecraft.client.gui.components.debug.DebugScreenEntries
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.phys.shapes.Shapes
import org.joml.Vector3f
import java.util.WeakHashMap

class TreeRenderer(context: EntityRendererProvider.Context) : EntityRenderer<TreeEntity, TreeRenderState>(context) {
	companion object {
		private val UNIT_BLOCK_SHAPE = Shapes.box(0.0, 0.0, 0.0, 1.0, 1.0, 1.0)

		private const val COLOR_COLLIDER_BOX = 0xFF00FF00.toInt()
	}

	init {
		shadowRadius = 0.5f
	}

	/** Rebuilt only when a tree's blocks change, since working out the light is too slow to do every frame. */
	private val shapes = WeakHashMap<TreeEntity, TreeShape>()

	override fun createRenderState(): TreeRenderState = TreeRenderState()

	override fun shouldRender(entity: TreeEntity, culler: Frustum, camX: Double, camY: Double, camZ: Double): Boolean {
		return true
	}

	override fun extractRenderState(entity: TreeEntity, state: TreeRenderState, partialTick: Float) {
		super.extractRenderState(entity, state, partialTick)
		state.fallDirection = entity.fallDirection
		entity.getInterpolatedRotation(partialTick, state.rotation)
		state.centerOfMass = entity.centerOfMass
		state.colliderOffsets = entity.colliderOffsets

		state.showDebugColliders = ClientLifecycle.instance.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES)

		val clientLevel = entity.level() as? ClientLevel
		val originPos = entity.originBlock
		val shape = shapes[entity]?.takeIf { it.version == entity.blocksVersion }
			?: TreeShape(entity.blocksVersion, entity.treeBlocks).also { shapes[entity] = it }
		val worldCenter = Vector3f()

		val renderList = mutableListOf<TreeRenderState.SingleBlockState>()
		for ((relPos, blockState) in entity.treeBlocks) {
			if (blockState.renderShape != RenderShape.MODEL) continue

			val moving = TreeBlockRenderState(shape, originPos)
			val worldPos = originPos.offset(relPos)
			moving.randomSeedPos = worldPos
			moving.blockPos = worldPos
			moving.blockState = blockState

			if (clientLevel != null) {
				moving.biome = clientLevel.getBiome(worldPos)
				moving.cardinalLighting = clientLevel.cardinalLighting()
				moving.lightEngine = clientLevel.lightEngine

				// The light comes from where the block is now, not from where it stood before the tree fell.
				val com = state.centerOfMass
				worldCenter.set((relPos.x - com.x).toFloat(), (relPos.y + 0.5 - com.y).toFloat(), (relPos.z - com.z).toFloat())
				state.rotation.transform(worldCenter)
				var lightPos = BlockPos.containing(state.x + worldCenter.x, state.y + worldCenter.y, state.z + worldCenter.z)
				// Leaves can clip into the ground, where it is pitch black.
				if (clientLevel.getBlockState(lightPos).isSolidRender) lightPos = lightPos.above()
				moving.worldSkyLight = clientLevel.getBrightness(LightLayer.SKY, lightPos)
				moving.worldBlockLight = clientLevel.getBrightness(LightLayer.BLOCK, lightPos)
			}

			renderList.add(TreeRenderState.SingleBlockState(relPos, moving))
		}
		state.blockRenderStates = renderList
	}

	override fun submit(
		state: TreeRenderState,
		poseStack: PoseStack,
		submitNodeCollector: SubmitNodeCollector,
		camera: CameraRenderState
	) {
		if (state.blockRenderStates.isEmpty()) {
			super.submit(state, poseStack, submitNodeCollector, camera)
			return
		}

		poseStack.pushPose()

		val centerOfMass = state.centerOfMass
		poseStack.mulPose(state.rotation)
		poseStack.translate(-centerOfMass.x, -centerOfMass.y, -centerOfMass.z)

		for (entry in state.blockRenderStates) {
			val relativePos = entry.relativePos
			poseStack.pushPose()
			poseStack.translate(relativePos.x.toDouble() - 0.5, relativePos.y.toDouble(), relativePos.z.toDouble() - 0.5)
			submitNodeCollector.submitMovingBlock(poseStack, entry.movingBlockRenderState)
			poseStack.popPose()
		}
		poseStack.popPose()

		if (state.showDebugColliders && state.colliderOffsets.isNotEmpty()) {
			val linesType = RenderTypes.lines()
			val moved = org.joml.Vector3f()
			for (offset in state.colliderOffsets) {
				moved.set((offset.x - centerOfMass.x).toFloat(), (offset.y - centerOfMass.y).toFloat(), (offset.z - centerOfMass.z).toFloat())
				state.rotation.transform(moved)
				poseStack.pushPose()
				poseStack.translate(moved.x.toDouble() - 0.5, moved.y.toDouble() - 0.5, moved.z.toDouble() - 0.5)
				submitNodeCollector.submitCustomGeometry(poseStack, linesType) { pose, consumer ->
					UNIT_BLOCK_SHAPE.forAllEdges { x1, y1, z1, x2, y2, z2 ->
						val dx = (x2 - x1).toFloat()
						val dy = (y2 - y1).toFloat()
						val dz = (z2 - z1).toFloat()
						val len = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
						val nx = dx / len
						val ny = dy / len
						val nz = dz / len
						consumer.addVertex(pose, x1.toFloat(), y1.toFloat(), z1.toFloat())
							.setColor(COLOR_COLLIDER_BOX)
							.setNormal(pose, nx, ny, nz)
							.setLineWidth(2.5f)
						consumer.addVertex(pose, x2.toFloat(), y2.toFloat(), z2.toFloat())
							.setColor(COLOR_COLLIDER_BOX)
							.setNormal(pose, nx, ny, nz)
							.setLineWidth(2.5f)
					}
				}
				poseStack.popPose()
			}
		}

		super.submit(state, poseStack, submitNodeCollector, camera)
	}
}
