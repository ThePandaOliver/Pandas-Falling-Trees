package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.config.CommonConfig
import dev.pandasystems.fallingtrees.config.fallingTreesConfig
import dev.pandasystems.fallingtrees.FallingTreesRegistries
import dev.pandasystems.fallingtrees.entity.TreeEntity
import dev.pandasystems.pandalib.core.event.ServerPlayerBlockBreakEventContext
import dev.pandasystems.pandalib.core.event.ServerPlayerEvents
import dev.pandasystems.fallingtrees.tree.analysis.TreeAnalysis
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.decoration.HangingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow

object TreeFeller {
	private val isFellingTree: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

	private data class SessionKey(
		val playerUuid: UUID,
		val isClientSide: Boolean
	)

	private data class MiningSession(
		val pos: BlockPos,
		var lastTick: Int,
		val initialItem: Item,
		val startedCrouching: Boolean
	)

	private val miningSessions = ConcurrentHashMap<SessionKey, MiningSession>()
	private const val MAX_TICK_GAP = 10

	fun init() {
		TreeRegistry.registerDefaults()
		ServerPlayerEvents.playerBlockBreakBefore.subscribe(::onBeforeBlockBreak)
	}

	fun isPlayerCrouching(player: Player): Boolean {
		return player.isShiftKeyDown || player.isCrouching
	}

	private fun getOrStartMiningSession(player: Player, pos: BlockPos, isClientSide: Boolean): MiningSession {
		val key = SessionKey(player.uuid, isClientSide)
		val currentTick = player.tickCount
		val currentItem = player.mainHandItem.item
		val existing = miningSessions[key]

		if (existing != null &&
			existing.pos == pos &&
			existing.initialItem == currentItem &&
			(currentTick - existing.lastTick) in 0..MAX_TICK_GAP
		) {
			existing.lastTick = currentTick
			return existing
		}

		val isCrouching = isPlayerCrouching(player)
		val newSession = MiningSession(
			pos = pos.immutable(),
			lastTick = currentTick,
			initialItem = currentItem,
			startedCrouching = isCrouching
		)
		miningSessions[key] = newSession

		if (miningSessions.size > 64) {
			miningSessions.entries.removeIf { (_, s) ->
				val gap = currentTick - s.lastTick
				gap !in 0..MAX_TICK_GAP
			}
		}

		return newSession
	}

	fun canPlayerTriggerFell(
		player: Player,
		config: CommonConfig,
		pos: BlockPos? = null
	): Boolean {
		val isCrouching = if (pos != null) {
			val session = getOrStartMiningSession(player, pos, player.level().isClientSide)
			session.startedCrouching
		} else {
			isPlayerCrouching(player)
		}

		if (!config.disableCrouchMining) {
			if (isCrouching != config.reverseCrouchMining) {
				return false
			}
		}

		val mainHandItem = player.mainHandItem
		if (config.requireAxe) {
			val isAxe = mainHandItem.`is`(ItemTags.AXES)
			val isCustomAllowed = BlockMatcher.matchesItemConfigStrings(mainHandItem, config.customAllowedTools)
			if (!isAxe && !isCustomAllowed) {
				return false
			}
		}

		if (!config.disableExtraToolDamage && config.preserveToolBeforeBreak && mainHandItem.isDamageableItem) {
			val remainingDurability = mainHandItem.maxDamage - mainHandItem.damageValue
			if (remainingDurability <= 1) return false
		}

		return true
	}

	@JvmStatic
	fun modifyDestroyProgress(
		baseProgress: Float,
		state: BlockState,
		player: Player,
		level: BlockGetter,
		pos: BlockPos
	): Float {
		if (baseProgress <= 0f) return baseProgress

		val config = fallingTreesConfig.value
		if (TreeRegistry.findMatchingDefinitions(state, config).isEmpty()) return baseProgress

		val canFell = canPlayerTriggerFell(player, config, pos)
		if (!config.scaleMiningSpeedWithSize) return baseProgress
		if (!canFell) return baseProgress

		val scanned = TreeScanCache.getOrScan(level, pos, config) ?: return baseProgress

		val extraTrunks = (scanned.logs.size - 1).coerceAtLeast(0).toDouble()
		if (extraTrunks <= 0.0) return baseProgress

		val penalty = config.miningSpeedPenaltyPerBlock.toDouble() *
				extraTrunks.pow(config.miningSpeedExponent.toDouble())
		val multiplier = (1.0 + penalty).coerceIn(1.0, config.maxMiningTimeMultiplier.toDouble()).toFloat()

		return baseProgress / multiplier
	}

	private fun onBeforeBlockBreak(context: ServerPlayerBlockBreakEventContext) {
		if (isFellingTree.get()) return

		val serverLevel = context.level as? ServerLevel ?: return
		val player = context.player
		val origin = context.pos
		val config = fallingTreesConfig.value

		TreeScanCache.invalidate(serverLevel, origin)

		val canFell = canPlayerTriggerFell(player, config, origin)
		miningSessions.remove(SessionKey(player.uuid, false))

		if (!canFell) return

		val scanned = TreeRegistry.analyze(serverLevel, origin, config) as? TreeAnalysis.Fall ?: return
		if (hasHangingEntities(serverLevel, scanned)) return

		val tool = player.mainHandItem
		val maxTrunksByDurability = computeMaxFellableTrunks(tool, scanned.logs.size, player, config)
		if (maxTrunksByDurability <= 1 && scanned.leaves.isEmpty()) {
			return
		}

		val trunksToFell = scanned.logs.take(maxTrunksByDurability).map(BlockPos::of)
		val leavesToFell = if (config.breakLeavesInstantly) scanned.leaves.map(BlockPos::of) else emptyList()
		val decorationsToFell = scanned.decorations.map(BlockPos::of)

		isFellingTree.set(true)
		try {
			fellScannedTree(
				serverLevel = serverLevel,
				player = player,
				origin = origin,
				trunks = trunksToFell,
				leaves = leavesToFell,
				decorations = decorationsToFell,
				tool = tool,
				config = config,
				definition = definitionAt(serverLevel, origin, config)
			)
		} finally {
			isFellingTree.set(false)
		}
	}

	/** The origin block is gone by the time the entity is built, so resolve the definition before felling. */
	private fun definitionAt(level: ServerLevel, origin: BlockPos, config: CommonConfig): TreeDefinition =
		TreeRegistry.findMatchingDefinitions(level.getBlockState(origin), config).firstOrNull()
			?: TreeRegistry.STANDARD_TREE

	/** Item frames, armor stands and paintings on a tree mean somebody decorated it. Leave it standing. */
	private fun hasHangingEntities(level: ServerLevel, tree: TreeAnalysis.Fall): Boolean {
		var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var minZ = Int.MAX_VALUE
		var maxX = Int.MIN_VALUE; var maxY = Int.MIN_VALUE; var maxZ = Int.MIN_VALUE
		for (log in tree.logs) {
			val p = BlockPos.of(log)
			minX = minOf(minX, p.x); maxX = maxOf(maxX, p.x)
			minY = minOf(minY, p.y); maxY = maxOf(maxY, p.y)
			minZ = minOf(minZ, p.z); maxZ = maxOf(maxZ, p.z)
		}
		val box = AABB(
			minX - 1.0, minY - 1.0, minZ - 1.0,
			maxX + 2.0, maxY + 2.0, maxZ + 2.0
		)
		val hanging = level.getEntitiesOfClass(HangingEntity::class.java, box)
		if (hanging.isNotEmpty()) return true
		return level.getEntitiesOfClass(ArmorStand::class.java, box).isNotEmpty()
	}

	private fun computeMaxFellableTrunks(
		tool: ItemStack,
		requestedTrunks: Int,
		player: Player,
		config: CommonConfig
	): Int {
		if (player.isCreative || config.disableExtraToolDamage || !tool.isDamageableItem) {
			return requestedTrunks
		}
		val remaining = tool.maxDamage - tool.damageValue
		val usable = if (config.preserveToolBeforeBreak) (remaining - 1).coerceAtLeast(0) else remaining
		return requestedTrunks.coerceAtMost(usable.coerceAtLeast(1))
	}

	/**
	 * Removes the tree's blocks and spawns the falling entity. [player] is null when no one cut the tree,
	 * for example when an explosion separated it. Then nobody pays tool damage or exhaustion.
	 */
	private fun fellScannedTree(
		serverLevel: ServerLevel,
		player: Player?,
		origin: BlockPos,
		trunks: List<BlockPos>,
		leaves: List<BlockPos>,
		decorations: List<BlockPos>,
		tool: ItemStack,
		config: CommonConfig,
		definition: TreeDefinition,
		fallDirection: Vec3? = null
	): TreeEntity {
		val capturedBlocks = LinkedHashMap<BlockPos, BlockState>()
		val collectedDrops = mutableListOf<Pair<BlockPos, ItemStack>>()

		val allPositions = LinkedHashSet<BlockPos>().apply {
			addAll(trunks)
			addAll(leaves)
			addAll(decorations)
		}

		val canDropItems = player?.isCreative != true
		val toolSnapshot = tool.copy()

		for (pos in allPositions) {
			val state = serverLevel.getBlockState(pos)
			if (state.isAir) continue
			capturedBlocks[pos] = state

			if (canDropItems) {
				val blockEntity = serverLevel.getBlockEntity(pos)
				val drops = Block.getDrops(state, serverLevel, pos, blockEntity, player, toolSnapshot)
				for (drop in drops) {
					if (!drop.isEmpty) {
						collectedDrops.add(pos to drop)
					}
				}
			}
		}

		// With full ground separation the block the player mined is simply broken, and the rest falls away
		// from it. Otherwise it is part of the falling tree. Trees felled by something else keep every block.
		val brokenOrigin = player != null && config.requireFullGroundSeparation && origin in capturedBlocks
		val originDrops = mutableListOf<ItemStack>()
		if (brokenOrigin) {
			capturedBlocks.remove(origin)
			collectedDrops.removeIf { (pos, stack) -> (pos == origin).also { if (it) originDrops.add(stack) } }
		}

		val removalFlags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS
		for (pos in allPositions) {
			val state = serverLevel.getBlockState(pos)
			if (!state.isAir) {
				val replacement = state.fluidState.createLegacyBlock()
				// Update limit is 0, so no neighbor updates are triggered during block removal.
				serverLevel.setBlock(pos, replacement, removalFlags, 0)
			}
		}

		// Notify neighbors around the cleared blocks once removal is complete
		val updateNeighborFlags = removalFlags or -34
		for (pos in allPositions) {
			val oldState = capturedBlocks[pos]
			val newState = serverLevel.getBlockState(pos)
			oldState?.updateIndirectNeighbourShapes(serverLevel, pos, updateNeighborFlags, 511)
			newState.updateNeighbourShapes(serverLevel, pos, updateNeighborFlags, 511)
			newState.updateIndirectNeighbourShapes(serverLevel, pos, updateNeighborFlags, 511)
		}

		val extraTrunksBroken = (trunks.size - 1).coerceAtLeast(0)
		if (player != null && !player.isCreative && extraTrunksBroken > 0) {
			if (!config.disableExtraToolDamage && tool.isDamageableItem) {
				tool.hurtAndBreak(extraTrunksBroken, player) { it.broadcastBreakEvent(InteractionHand.MAIN_HAND) }
			}
			if (!config.disableExtraFoodExhaustion && config.exhaustionPerBlock > 0f) {
				player.causeFoodExhaustion(extraTrunksBroken * config.exhaustionPerBlock)
			}
		}

		for (stack in originDrops) Block.popResource(serverLevel, origin, stack)

		val treeEntity = TreeEntity(FallingTreesRegistries.treeEntity.get(), serverLevel)
		val look = fallDirection ?: player?.lookAngle ?: Vec3(1.0, 0.0, 0.0)
		treeEntity.initializeTree(
			origin = origin,
			blocks = capturedBlocks,
			drops = collectedDrops,
			fallDirection = Vec3(look.x, 0.0, look.z),
			definition = definition
		)
		serverLevel.addFreshEntity(treeEntity)

		serverLevel.playSound(
			null,
			origin,
			FallingTreesRegistries.treeFallSound.get(),
			SoundSource.BLOCKS,
			1.0f,
			0.9f + serverLevel.random.nextFloat() * 0.2f
		)
		return treeEntity
	}

	/**
	 * Spawns a tree that an explosion left without a connection to the ground. The caller launches it.
	 */
	fun fellDetached(
		serverLevel: ServerLevel,
		analysis: TreeAnalysis.Fall,
		definition: TreeDefinition,
		awayFrom: Vec3,
		config: CommonConfig
	): TreeEntity {
		val origin = BlockPos.of(analysis.origin)
		val trunks = analysis.logs.map(BlockPos::of)
		val away = Vec3(origin.x + 0.5 - awayFrom.x, 0.0, origin.z + 0.5 - awayFrom.z)
		return fellScannedTree(
			serverLevel = serverLevel,
			player = null,
			origin = origin,
			trunks = trunks,
			leaves = analysis.leaves.map(BlockPos::of),
			decorations = analysis.decorations.map(BlockPos::of),
			tool = ItemStack.EMPTY,
			config = config,
			definition = definition,
			fallDirection = away
		)
	}
}
