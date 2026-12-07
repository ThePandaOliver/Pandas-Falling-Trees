package dev.pandasystems.fallingtrees.entity

import dev.pandasystems.fallingtrees.FallingTreesRegistries
import dev.pandasystems.fallingtrees.config.fallingTreesCommonConfig
import dev.pandasystems.fallingtrees.tree.TreeDefinition
import dev.pandasystems.fallingtrees.tree.TreeRegistry
import dev.pandasystems.pandalib.core.handles.Identifier
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.InterpolationHandler
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Explosion
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Quaternionfc
import org.joml.Vector3d
import org.joml.Vector3f
import org.joml.Vector3fc
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A falling tree. The server runs [TreePhysics] and syncs the pose to the clients, which only render it.
 * The entity's position is the tree's center of mass. Collisions never involve leaves.
 */
class TreeEntity(type: EntityType<*>, level: Level) : Entity(type, level) {
	companion object {
		val DATA_FALL_DIRECTION: EntityDataAccessor<Vector3fc> =
			SynchedEntityData.defineId(TreeEntity::class.java, EntityDataSerializers.VECTOR3)

		val DATA_BLOCKS_STRING: EntityDataAccessor<String> =
			SynchedEntityData.defineId(TreeEntity::class.java, EntityDataSerializers.STRING)

		val DATA_TREE_DEFINITION_ID: EntityDataAccessor<String> =
			SynchedEntityData.defineId(TreeEntity::class.java, EntityDataSerializers.STRING)

		val DATA_ROTATION: EntityDataAccessor<Quaternionfc> =
			SynchedEntityData.defineId(TreeEntity::class.java, EntityDataSerializers.QUATERNION)

		val DATA_ORIGIN: EntityDataAccessor<BlockPos> =
			SynchedEntityData.defineId(TreeEntity::class.java, EntityDataSerializers.BLOCK_POS)

		private const val MAX_FALL_SPEED = 4.2
		private const val MAX_LIFETIME_TICKS = 400
		private const val MAX_COLLIDERS = 64
		private const val DAMAGE_COOLDOWN_TICKS = 10
		private const val MIN_HIT_SPEED = 0.25
		private const val MAX_LAUNCH_SPEED = 2.0

		/** The weight of a medium tree. Heavier trees get thrown less far by the same blast. */
		private const val REFERENCE_MASS = 12.0
		private const val LEAF_MASS = 0.15
		private const val DECORATION_MASS = 0.05
	}

	var treeDefinition: TreeDefinition? = null
		private set

	val treeBlocks: MutableMap<BlockPos, BlockState> = LinkedHashMap()

	/** Centers of the collider blocks. For the debug renderer. */
	var colliderOffsets: List<Vec3> = emptyList()
		private set

	/** The hinge point in the frame of the cut block. */
	var pivotOffset: Vec3 = Vec3.ZERO
		private set

	/** The tree's balance point. The entity position is this point. */
	var centerOfMass: Vec3 = Vec3.ZERO
		private set

	/** False until the blocks and the definition are both known. Nothing should be drawn before that. */
	var geometryReady = false
		private set

	private var trunkBlockCount: Int = 1
	private var massScale: Float = 1.0f
	private var maxSpeedForSize: Float = MAX_FALL_SPEED.toFloat()
	private var boundsExpand = 0.0

	/** The block the tree was cut from. Drop positions and [treeBlocks] are stored relative to it. */
	var originBlock: BlockPos
		get() = entityData.get(DATA_ORIGIN)
		private set(value) = entityData.set(DATA_ORIGIN, value)

	/** Goes up every time the client receives a new set of blocks, so the renderer knows to redo its caches. */
	var blocksVersion = 0
		private set

	val pendingDrops: MutableList<Pair<BlockPos, ItemStack>> = mutableListOf()

	var fallDirection: Vec3
		get() {
			val vec = entityData.get(DATA_FALL_DIRECTION)
			return Vec3(vec.x().toDouble(), vec.y().toDouble(), vec.z().toDouble())
		}
		set(value) {
			val norm = if (value.horizontalDistanceSqr() > 1.0e-4) {
				Vec3(value.x, 0.0, value.z).normalize()
			} else {
				Vec3(1.0, 0.0, 0.0)
			}
			entityData.set(DATA_FALL_DIRECTION, Vector3f(norm.x.toFloat(), norm.y.toFloat(), norm.z.toFloat()))
		}

	// Server only
	private var physics: TreePhysics? = null
	private var terrain: MinecraftTerrain? = null
	private var totalTicks = 0
	private var hadImpact = false
	private var lastExplosion: Explosion? = null
	private val damageCooldown = HashMap<UUID, Int>()
	private var prevPoints = DoubleArray(0)
	private var curPoints = DoubleArray(0)
	private val point = DoubleArray(3)
	private var lastSentRotation = Quaternionf()

	// Client only
	private val interpolationHandler = InterpolationHandler(this, 2)
	private val targetRotation = Quaternionf()
	private val prevRotation = Quaternionf()
	private val currentRotation = Quaternionf()
	private var rotationSteps = 0

	init {
		blocksBuilding = true
		noPhysics = true
		isNoGravity = true
	}

	override fun getInterpolation(): InterpolationHandler = interpolationHandler

	fun getInterpolatedRotation(partialTick: Float, out: Quaternionf): Quaternionf =
		prevRotation.slerp(currentRotation, partialTick, out)

	override fun makeBoundingBox(position: Vec3): AABB {
		val e = if (boundsExpand > 0.0) boundsExpand else 0.25
		return AABB(
			position.x - e, position.y - e, position.z - e,
			position.x + e, position.y + e, position.z + e
		)
	}

	fun initializeTree(
		origin: BlockPos,
		blocks: Map<BlockPos, BlockState>,
		drops: List<Pair<BlockPos, ItemStack>>,
		fallDirection: Vec3,
		definition: TreeDefinition
	) {
		setPos(origin.x + 0.5, origin.y.toDouble(), origin.z + 0.5)
		originBlock = origin.immutable()
		treeBlocks.clear()

		for ((worldPos, state) in blocks) {
			treeBlocks[worldPos.subtract(origin)] = state
		}

		// The direction and definition must be known before the geometry gets locked in by the first rebuild.
		treeDefinition = definition
		this.fallDirection = fallDirection
		rebuildGeometryBounds()
		entityData.set(DATA_TREE_DEFINITION_ID, definition.id.toShortString())

		pendingDrops.clear()
		pendingDrops.addAll(drops)

		entityData.set(DATA_BLOCKS_STRING, encodeBlocksToString(treeBlocks))
	}

	override fun defineSynchedData(entityData: SynchedEntityData.Builder) {
		entityData.define(DATA_FALL_DIRECTION, Vector3f(1f, 0f, 0f))
		entityData.define(DATA_BLOCKS_STRING, "")
		entityData.define(DATA_TREE_DEFINITION_ID, "")
		entityData.define(DATA_ROTATION, Quaternionf())
		entityData.define(DATA_ORIGIN, BlockPos.ZERO)
	}

	override fun onSyncedDataUpdated(accessor: EntityDataAccessor<*>) {
		super.onSyncedDataUpdated(accessor)
		when (accessor) {
			DATA_BLOCKS_STRING -> {
				val encoded = entityData.get(DATA_BLOCKS_STRING)
				treeBlocks.clear()
				treeBlocks.putAll(decodeBlocksFromString(encoded))
				blocksVersion++
				rebuildGeometryBounds()
			}

			DATA_FALL_DIRECTION -> rebuildGeometryBounds()

			DATA_TREE_DEFINITION_ID -> {
				val id = Identifier.tryParse(entityData.get(DATA_TREE_DEFINITION_ID))
				treeDefinition = TreeRegistry.allDefinitions().find { it.id == id } ?: treeDefinition ?: TreeRegistry.STANDARD_TREE
				// On the client the definition arrives after the blocks, so the geometry has to be redone.
				rebuildGeometryBounds()
			}

			DATA_ROTATION -> {
				targetRotation.set(entityData.get(DATA_ROTATION))
				rotationSteps = 2
				if (totalTicks == 0) {
					prevRotation.set(targetRotation)
					currentRotation.set(targetRotation)
				}
			}
		}
	}

	private fun isSolidStructuralBlock(state: BlockState): Boolean {
		if (state.isAir) return false
		if (treeDefinition?.leaves?.matches(state) ?: false) return false
		if (treeDefinition?.decorations?.matches(state) ?: false) return false
		return true
	}

	private fun massOf(state: BlockState): Double = when {
		treeDefinition?.leaves?.matches(state) ?: false -> LEAF_MASS
		treeDefinition?.decorations?.matches(state) ?: false -> DECORATION_MASS
		else -> 1.0
	}

	private fun rebuildGeometryBounds() {
		val definition = treeDefinition
		if (treeBlocks.isEmpty() || definition == null) return

		var minY = 0
		var maxY = 1
		val structural = LinkedHashSet<BlockPos>()
		for ((relative, state) in treeBlocks) {
			if (relative.y < minY) minY = relative.y
			if (relative.y > maxY) maxY = relative.y
			if (isSolidStructuralBlock(state)) structural.add(relative)
		}

		trunkBlockCount = max(1, structural.size)
		val height = max(2, maxY - minY + 1).toFloat()
		val trunkCount = trunkBlockCount.toFloat()
		val totalBlocks = max(1, treeBlocks.size).toFloat()

		val effectiveMass = height * 1.5f + sqrt(trunkCount) * 3.0f + sqrt(totalBlocks) * 0.8f
		massScale = 0.85f * (22.0f / effectiveMass.coerceAtLeast(10.0f)).pow(0.32f).coerceIn(0.65f, 1.25f)
		maxSpeedForSize = (MAX_FALL_SPEED.toFloat() * massScale.pow(0.25f)).coerceIn(3.2f, 4.8f)

		// Colliders. Leaves and decorations never collide.
		val surface = structural.filter { pos -> Direction.entries.any { dir -> pos.relative(dir) !in structural } }
		var colliders: List<BlockPos> = surface.ifEmpty { structural.toList() }.ifEmpty { treeBlocks.keys.toList() }
		if (colliders.size > MAX_COLLIDERS) {
			val stride = (colliders.size + MAX_COLLIDERS - 1) / MAX_COLLIDERS
			colliders = colliders.filterIndexed { i, _ -> i % stride == 0 }
		}
		colliderOffsets = colliders.map { Vec3(it.x.toDouble(), it.y + 0.5, it.z.toDouble()) }

		boundsExpand = (maxY - minY + 3).toDouble()
		boundingBox = makeBoundingBox(position())

		// The hinge sits at the lowest log.
		val baseY = structural.minOfOrNull { it.y } ?: minY
		if (!geometryReady) lockGeometry(structural, baseY)
		if (!level().isClientSide) physics?.setColliders(colliderArray())
	}

	/**
	 * Works out the hinge point and the balance point once, from the full tree. Later changes to the block set
	 * (an explosion breaking some) must not move them, or the tree would visibly jump.
	 */
	private fun lockGeometry(structural: Set<BlockPos>, minY: Int) {
		val dir = fallDirection

		// The hinge is at the underside of the lowest log. If the block under it is gone the tree drops first.
		val lowestLog = structural.minOfOrNull { it.y } ?: minY
		val hingeY = lowestLog
		val baseTrunks = structural.filter { it.y == lowestLog }

		pivotOffset = if (baseTrunks.isNotEmpty()) {
			val outermostBase = baseTrunks.maxByOrNull { pos -> pos.x * dir.x + pos.z * dir.z } ?: BlockPos.ZERO
			Vec3(outermostBase.x + dir.x * 0.5, hingeY.toDouble(), outermostBase.z + dir.z * 0.5)
		} else {
			Vec3(dir.x * 0.5, hingeY.toDouble(), dir.z * 0.5)
		}

		val body = buildBody()
		centerOfMass = Vec3(body.centerOfMassX, body.centerOfMassY, body.centerOfMassZ)
		geometryReady = true

		if (!level().isClientSide) createPhysics(body, dir)
	}

	private fun buildBody(): TreeBody {
		val centers = DoubleArray(treeBlocks.size * 3)
		val masses = DoubleArray(treeBlocks.size)

		var i = 0
		for ((rel, state) in treeBlocks) {
			centers[i * 3] = rel.x.toDouble()
			centers[i * 3 + 1] = rel.y + 0.5
			centers[i * 3 + 2] = rel.z.toDouble()
			masses[i] = massOf(state)
			i++
		}
		return TreeBody(centers, masses)
	}

	private fun colliderArray(): DoubleArray {
		val offsets = DoubleArray(colliderOffsets.size * 3)
		colliderOffsets.forEachIndexed { i, v ->
			offsets[i * 3] = v.x
			offsets[i * 3 + 1] = v.y
			offsets[i * 3 + 2] = v.z
		}
		return offsets
	}

	private fun createPhysics(body: TreeBody, dir: Vec3) {
		val config = fallingTreesCommonConfig.value
		val newTerrain = MinecraftTerrain(level())
		terrain = newTerrain
		val created = TreePhysics(
			terrain = newTerrain,
			body = body,
			colliderOffsets = colliderArray(),
			pivot = doubleArrayOf(pivotOffset.x, pivotOffset.y, pivotOffset.z),
			dirX = dir.x,
			dirZ = dir.z,
			originX = x,
			originY = y,
			originZ = z,
			params = PhysicsParams(
				gravity = config.treeGravity.toDouble(),
				bounciness = config.treeBounciness.toDouble(),
				friction = config.treeFriction.toDouble(),
				hingeMassScale = massScale.toDouble(),
				maxHingeSpeed = maxSpeedForSize.toDouble()
			)
		)
		physics = created
		// The entity lives at the balance point from now on.
		setPos(created.x, created.y, created.z)
		boundingBox = makeBoundingBox(position())
	}

	// ---- ticking ----

	override fun tick() {
		super.tick()
		totalTicks++

		val currentLevel = level()
		if (currentLevel.isClientSide) {
			// The interpolation handler moves the position by itself (it never calls a per-step hook),
			// so the rotation is eased here, over the same two ticks.
			prevRotation.set(currentRotation)
			if (rotationSteps > 0) {
				currentRotation.slerp(targetRotation, 1.0f / rotationSteps)
				rotationSteps--
			}
			interpolationHandler.interpolate()
			boundingBox = makeBoundingBox(position())
			return
		}

		val serverLevel = currentLevel as ServerLevel
		val physics = this.physics
		if (physics == null) {
			if (totalTicks > 20) discard()
			return
		}

		terrain?.beginTick()
		ensureBuffers(physics.colliderCount)
		copyPoints(physics, prevPoints)
		physics.tick()
		setPos(physics.x, physics.y, physics.z)
		boundingBox = makeBoundingBox(position())
		syncRotation(physics)
		copyPoints(physics, curPoints)

		val volume = physics.consumeImpactVolume()
		if (volume > 0f) {
			hadImpact = true
			playImpactSound(serverLevel, volume)
		}

		if (physics.phase != TreePhysics.Phase.ASLEEP) damageEntitiesInPath(serverLevel, physics)

		if (physics.finished || totalTicks >= MAX_LIFETIME_TICKS) {
			onTreeFinish(serverLevel, physics)
			discard()
		}
	}

	private fun ensureBuffers(colliders: Int) {
		if (prevPoints.size != colliders * 3) {
			prevPoints = DoubleArray(colliders * 3)
			curPoints = DoubleArray(colliders * 3)
		}
	}

	private fun copyPoints(p: TreePhysics, into: DoubleArray) {
		for (i in 0 until p.colliderCount) {
			p.colliderWorld(i, point)
			into[i * 3] = point[0]
			into[i * 3 + 1] = point[1]
			into[i * 3 + 2] = point[2]
		}
	}

	private fun syncRotation(p: TreePhysics) {
		val quat = p.rotation
		val next = Quaternionf(quat.x.toFloat(), quat.y.toFloat(), quat.z.toFloat(), quat.w.toFloat())
		val difference = abs(next.x - lastSentRotation.x) + abs(next.y - lastSentRotation.y) +
			abs(next.z - lastSentRotation.z) + abs(next.w - lastSentRotation.w)
		if (difference > 1.0e-4f) {
			lastSentRotation = next
			entityData.set(DATA_ROTATION, next)
		}
	}

	private fun damageEntitiesInPath(serverLevel: ServerLevel, p: TreePhysics) {
		val config = fallingTreesCommonConfig.value
		val count = p.colliderCount
		if (!config.enableFallingTreeDamage || count == 0) return

		damageCooldown.entries.removeIf { totalTicks - it.value > DAMAGE_COOLDOWN_TICKS }

		var minX = Double.MAX_VALUE; var minY = Double.MAX_VALUE; var minZ = Double.MAX_VALUE
		var maxX = -Double.MAX_VALUE; var maxY = -Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
		var fastest = 0.0
		for (i in 0 until count) {
			for (arr in arrayOf(prevPoints, curPoints)) {
				minX = min(minX, arr[i * 3]); maxX = max(maxX, arr[i * 3])
				minY = min(minY, arr[i * 3 + 1]); maxY = max(maxY, arr[i * 3 + 1])
				minZ = min(minZ, arr[i * 3 + 2]); maxZ = max(maxZ, arr[i * 3 + 2])
			}
			fastest = max(fastest, p.colliderSpeed(i))
		}
		if (fastest < MIN_HIT_SPEED) return

		val box = AABB(minX - 0.6, minY - 0.6, minZ - 0.6, maxX + 0.6, maxY + 0.6, maxZ + 0.6)
		val candidates = serverLevel.getEntitiesOfClass(LivingEntity::class.java, box) { entity ->
			entity.isAlive && !entity.isSpectator && entity.uuid !in damageCooldown
		}
		if (candidates.isEmpty()) return

		val damageSource = damageSources().fallingBlock(this)
		for (entity in candidates) {
			val entityBox = entity.boundingBox
			var hitSpeed = 0.0
			var hitDx = 0.0
			var hitDz = 0.0
			for (i in 0 until count) {
				val speed = p.colliderSpeed(i)
				if (speed < MIN_HIT_SPEED) continue
				// Check the start, middle and end of this tick's movement so fast trunks can't skip over entities.
				for (t in doubleArrayOf(0.0, 0.5, 1.0)) {
					val px = prevPoints[i * 3] + (curPoints[i * 3] - prevPoints[i * 3]) * t
					val py = prevPoints[i * 3 + 1] + (curPoints[i * 3 + 1] - prevPoints[i * 3 + 1]) * t
					val pz = prevPoints[i * 3 + 2] + (curPoints[i * 3 + 2] - prevPoints[i * 3 + 2]) * t
					if (entityBox.intersects(px - 0.5, py - 0.5, pz - 0.5, px + 0.5, py + 0.5, pz + 0.5)) {
						if (speed > hitSpeed) {
							hitSpeed = speed
							hitDx = curPoints[i * 3] - prevPoints[i * 3]
							hitDz = curPoints[i * 3 + 2] - prevPoints[i * 3 + 2]
						}
						break
					}
				}
			}
			if (hitSpeed <= 0.0) continue

			damageCooldown[entity.uuid] = totalTicks
			val speedRatio = (hitSpeed / 0.7).coerceIn(0.25, 1.25).toFloat()
			val rawDamage = (config.baseFallingTreeDamage + trunkBlockCount * config.damagePerTrunkBlock) * speedRatio
			entity.hurtServer(serverLevel, damageSource, rawDamage.coerceIn(1.0f, config.maxFallingTreeDamage))
			val len = max(1.0e-4, hypot(hitDx, hitDz))
			entity.push(hitDx / len * 0.35, 0.15, hitDz / len * 0.35)
		}
	}

	// ---- explosions ----

	override fun ignoreExplosion(explosion: Explosion): Boolean {
		if (!fallingTreesCommonConfig.value.treesReactToExplosions) return false
		val serverLevel = level() as? ServerLevel ?: return true
		if (lastExplosion === explosion) return true
		lastExplosion = explosion
		handleExplosion(serverLevel, explosion.center(), explosion.radius().toDouble())
		return true
	}

	/** Where the center of the block at [relative] is in the world right now. */
	private fun worldCenter(physics: TreePhysics, relative: BlockPos, tmp: Vector3d): Vec3 {
		tmp.set(relative.x - centerOfMass.x, relative.y + 0.5 - centerOfMass.y, relative.z - centerOfMass.z)
		physics.rotation.transform(tmp)
		return Vec3(physics.x + tmp.x, physics.y + tmp.y, physics.z + tmp.z)
	}

	/** The blast breaks the blocks it reaches, drops the pieces that lost their connection, and throws the rest. */
	private fun handleExplosion(serverLevel: ServerLevel, center: Vec3, radius: Double) {
		val physics = this.physics ?: return
		val tmp = Vector3d()

		var nearest = Double.MAX_VALUE
		val blasted = ArrayList<BlockPos>()
		for (relative in treeBlocks.keys) {
			val distance = worldCenter(physics, relative, tmp).distanceTo(center)
			nearest = min(nearest, distance)
			if (distance <= radius * 0.9) blasted.add(relative)
		}
		if (nearest > radius * 2.0) return

		val dropsByPos = HashMap<BlockPos, MutableList<ItemStack>>()
		for ((dropPos, stack) in pendingDrops) {
			dropsByPos.getOrPut(dropPos.subtract(originBlock)) { mutableListOf() }.add(stack)
		}
		fun popDrops(rel: BlockPos, chance: Double) {
			val stacks = dropsByPos.remove(rel) ?: return
			val at = BlockPos.containing(worldCenter(physics, rel, tmp))
			for (stack in stacks) {
				if (!stack.isEmpty && serverLevel.random.nextDouble() <= chance) Block.popResource(serverLevel, at, stack)
			}
		}

		if (blasted.isNotEmpty()) {
			// Vanilla destroys blocks of an explosion with a 1 / radius drop chance.
			for (relative in blasted) {
				popDrops(relative, 1.0 / max(1.0, radius))
				treeBlocks.remove(relative)
			}
			pruneDisconnected(::popDrops)
		}

		pendingDrops.clear()
		for ((relative, stacks) in dropsByPos) {
			val worldPos = originBlock.offset(relative)
			for (stack in stacks) pendingDrops.add(worldPos to stack)
		}

		if (treeBlocks.isEmpty()) {
			discard()
			return
		}
		if (blasted.isNotEmpty()) entityData.set(DATA_BLOCKS_STRING, encodeBlocksToString(treeBlocks))

		launchFromBlast(center, radius)
	}

	/** Keeps the biggest connected piece of the trunk. Everything that lost its connection drops as items. */
	private fun pruneDisconnected(popDrops: (BlockPos, Double) -> Unit) {
		val structural = treeBlocks.filterValues { isSolidStructuralBlock(it) }.keys
		val seen = HashSet<BlockPos>()
		var largest: Set<BlockPos> = emptySet()

		for (start in structural) {
			if (!seen.add(start)) continue

			val component = HashSet<BlockPos>()
			val queue = ArrayDeque<BlockPos>()
			component.add(start)
			queue.add(start)

			while (queue.isNotEmpty()) {
				val current = queue.removeFirst()
				for (dx in -1..1) for (dy in -1..1) for (dz in -1..1) {
					val next = current.offset(dx, dy, dz)
					if (next in structural && seen.add(next)) {
						component.add(next)
						queue.add(next)
					}
				}
			}
			if (component.size > largest.size) largest = component
		}

		val removed = ArrayList<BlockPos>()
		for ((relative, state) in treeBlocks) {
			val keep = if (isSolidStructuralBlock(state)) {
				relative in largest
			} else {
				// Leaves and decorations only stay while a kept log is close by.
				largest.any { kept ->
					abs(kept.x - relative.x) <= 6 && abs(kept.y - relative.y) <= 6 && abs(kept.z - relative.z) <= 6
				}
			}
			if (!keep) removed.add(relative)
		}
		for (relative in removed) {
			popDrops(relative, 1.0)
			treeBlocks.remove(relative)
		}
	}

	/**
	 * Hits the tree with a blast at [center]. The part of the tree nearest to it takes an impulse pointing away
	 * from the blast, a little upwards. Heavier trees move less, and trees that were hit off-center spin.
	 */
	fun launchFromBlast(center: Vec3, radius: Double) {
		val physics = this.physics ?: return
		val config = fallingTreesCommonConfig.value
		val count = physics.colliderCount
		if (count == 0) return

		// The collider nearest to the blast takes the hit.
		var best = 0
		var bestDist = Double.MAX_VALUE
		val at = DoubleArray(3)
		for (idx in 0 until count) {
			physics.colliderWorld(idx, at)
			val distance = Vec3(at[0], at[1], at[2]).distanceTo(center)
			if (distance < bestDist) {
				bestDist = distance
				best = idx
			}
		}
		physics.colliderWorld(best, at)

		val bodyMass = treeMass()
		val falloff = (1.0 - bestDist / (radius * 2.0)).coerceIn(0.1, 1.0)
		val speed = min(
			MAX_LAUNCH_SPEED,
			config.explosionLaunchScale * (radius / 4.0) * falloff * sqrt(REFERENCE_MASS / bodyMass)
		)

		var dx = at[0] - center.x
		var dy = at[1] - center.y + 0.4 * max(0.5, bestDist)
		var dz = at[2] - center.z
		val length = sqrt(dx * dx + dy * dy + dz * dz)
		if (length < 1.0e-6) {
			dx = 0.0; dy = 1.0; dz = 0.0
		} else {
			dx /= length; dy /= length; dz /= length
		}

		val impulse = speed * bodyMass
		physics.applyImpulse(at[0], at[1], at[2], dx * impulse, dy * impulse, dz * impulse)
	}

	private fun treeMass(): Double {
		var total = 0.0
		for (state in treeBlocks.values) total += massOf(state)
		return max(total, 1.0)
	}

	// ---- finishing ----

	private fun playImpactSound(serverLevel: ServerLevel, volume: Float) {
		serverLevel.playSound(
			null,
			blockPosition(),
			FallingTreesRegistries.treeImpactSound.get(),
			SoundSource.BLOCKS,
			volume,
			0.85f + serverLevel.random.nextFloat() * 0.25f
		)
	}

	private fun onTreeFinish(serverLevel: ServerLevel, physics: TreePhysics) {
		if (!hadImpact) playImpactSound(serverLevel, 1.0f)

		val tmp = Vector3d()
		for ((dropPos, stack) in pendingDrops) {
			if (stack.isEmpty) continue
			val relative = dropPos.subtract(originBlock)
			val target = BlockPos.containing(worldCenter(physics, relative, tmp))
			Block.popResource(serverLevel, target, stack)
		}
		pendingDrops.clear()
	}

	override fun hurtServer(
		level: ServerLevel,
		source: DamageSource,
		damage: Float
	): Boolean = false

	override fun readAdditionalSaveData(input: ValueInput) {}

	override fun addAdditionalSaveData(output: ValueOutput) {}

	private fun encodeBlocksToString(map: Map<BlockPos, BlockState>): String {
		val sb = StringBuilder()
		for ((pos, state) in map) {
			val stateId = Block.getId(state)
			sb.append(pos.x).append(',').append(pos.y).append(',').append(pos.z).append(':').append(stateId).append(';')
		}
		return sb.toString()
	}

	private fun decodeBlocksFromString(encoded: String): Map<BlockPos, BlockState> {
		val result = LinkedHashMap<BlockPos, BlockState>()
		if (encoded.isEmpty()) return result

		for (entry in encoded.split(';')) {
			if (entry.isEmpty()) continue
			val parts = entry.split(':')
			if (parts.size != 2) continue

			val coords = parts[0].split(',')
			if (coords.size != 3) continue

			val x = coords[0].toIntOrNull() ?: continue
			val y = coords[1].toIntOrNull() ?: continue
			val z = coords[2].toIntOrNull() ?: continue
			val stateId = parts[1].toIntOrNull() ?: continue

			val state = Block.stateById(stateId)
			if (!state.isAir) result[BlockPos(x, y, z)] = state
		}
		return result
	}
}
