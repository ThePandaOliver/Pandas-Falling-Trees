package dev.pandasystems.fallingtrees.client.rendering

import com.mojang.blaze3d.vertex.PoseStack
import dev.pandasystems.fallingtrees.client.rendering.state.TreeBlockRenderState
import dev.pandasystems.fallingtrees.entity.TreeEntity
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.ItemBlockRenderTypes
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.BlockRenderDispatcher
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.util.Mth
import net.minecraft.util.RandomSource
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.RenderShape
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.WeakHashMap

class TreeRenderer(context: EntityRendererProvider.Context) : EntityRenderer<TreeEntity>(context) {
	private val blockRenderer: BlockRenderDispatcher = context.blockRenderDispatcher

	init {
		shadowRadius = 0.5f
	}

	/** Rebuilt only when a tree's blocks change, since working out the light is too slow to do every frame. */
	private val shapes = WeakHashMap<TreeEntity, TreeShape>()

	override fun shouldRender(entity: TreeEntity, culler: Frustum, camX: Double, camY: Double, camZ: Double): Boolean {
		return true
	}

	override fun getTextureLocation(entity: TreeEntity): ResourceLocation = TextureAtlas.LOCATION_BLOCKS

	override fun render(
		entity: TreeEntity,
		entityYaw: Float,
		partialTick: Float,
		poseStack: PoseStack,
		buffer: MultiBufferSource,
		packedLight: Int
	) {
		val clientLevel = entity.level() as? ClientLevel
		if (clientLevel == null || entity.treeBlocks.isEmpty()) {
			super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight)
			return
		}

		val rotation = entity.getInterpolatedRotation(partialTick, Quaternionf())
		val centerOfMass = entity.centerOfMass
		val originPos = entity.originBlock
		val shape = shapes[entity]?.takeIf { it.version == entity.blocksVersion }
			?: TreeShape(entity.blocksVersion, entity.treeBlocks).also { shapes[entity] = it }

		val entityX = Mth.lerp(partialTick.toDouble(), entity.xOld, entity.x)
		val entityY = Mth.lerp(partialTick.toDouble(), entity.yOld, entity.y)
		val entityZ = Mth.lerp(partialTick.toDouble(), entity.zOld, entity.z)
		val worldCenter = Vector3f()
		val levelView = TreeBlockRenderState(clientLevel, shape, originPos)
		val random = RandomSource.create()

		poseStack.pushPose()
		poseStack.mulPose(rotation)
		poseStack.translate(-centerOfMass.x, -centerOfMass.y, -centerOfMass.z)

		for ((relPos, blockState) in entity.treeBlocks) {
			if (blockState.renderShape != RenderShape.MODEL) continue

			val worldPos = originPos.offset(relPos)
			// The light comes from where the block is now, not from where it stood before the tree fell.
			worldCenter.set((relPos.x - centerOfMass.x).toFloat(), (relPos.y + 0.5 - centerOfMass.y).toFloat(), (relPos.z - centerOfMass.z).toFloat())
			rotation.transform(worldCenter)
			var lightPos = BlockPos.containing(entityX + worldCenter.x, entityY + worldCenter.y, entityZ + worldCenter.z)
			// Leaves can clip into the ground, where it is pitch black.
			if (clientLevel.getBlockState(lightPos).isSolidRender(clientLevel, lightPos)) lightPos = lightPos.above()
			levelView.worldSkyLight = clientLevel.getBrightness(LightLayer.SKY, lightPos)
			levelView.worldBlockLight = clientLevel.getBrightness(LightLayer.BLOCK, lightPos)

			poseStack.pushPose()
			poseStack.translate(relPos.x.toDouble() - 0.5, relPos.y.toDouble(), relPos.z.toDouble() - 0.5)
			val model = blockRenderer.getBlockModel(blockState)
			val renderType = ItemBlockRenderTypes.getMovingBlockRenderType(blockState)
			blockRenderer.modelRenderer.tesselateBlock(
				levelView,
				model,
				blockState,
				worldPos,
				poseStack,
				buffer.getBuffer(renderType),
				false,
				random,
				blockState.getSeed(worldPos),
				OverlayTexture.NO_OVERLAY
			)
			poseStack.popPose()
		}
		poseStack.popPose()

		if (entityRenderDispatcher.shouldRenderHitBoxes() && entity.colliderOffsets.isNotEmpty()) {
			val lineConsumer = buffer.getBuffer(RenderType.lines())
			val moved = Vector3f()
			for (offset in entity.colliderOffsets) {
				moved.set((offset.x - centerOfMass.x).toFloat(), (offset.y - centerOfMass.y).toFloat(), (offset.z - centerOfMass.z).toFloat())
				rotation.transform(moved)
				poseStack.pushPose()
				poseStack.translate(moved.x.toDouble() - 0.5, moved.y.toDouble() - 0.5, moved.z.toDouble() - 0.5)
				LevelRenderer.renderLineBox(poseStack, lineConsumer, 0.0, 0.0, 0.0, 1.0, 1.0, 1.0, 0.0f, 1.0f, 0.0f, 1.0f)
				poseStack.popPose()
			}
		}

		super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight)
	}
}
