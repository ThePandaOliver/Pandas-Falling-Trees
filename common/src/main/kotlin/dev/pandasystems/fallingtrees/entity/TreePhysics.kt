package dev.pandasystems.fallingtrees.entity

import org.joml.Matrix3d
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

fun interface BoxVisitor {
	fun visit(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double)
}

/** The world as the tree physics sees it: a pile of solid boxes. Leaves are not part of it. */
interface TreeTerrain {
	/** Calls [visitor] for every solid box that overlaps (or touches) the given region. */
	fun forEachBox(
		minX: Double, minY: Double, minZ: Double,
		maxX: Double, maxY: Double, maxZ: Double,
		visitor: BoxVisitor
	)
}

data class PhysicsParams(
	/** Blocks per tick squared. */
	val gravity: Double = 0.08,
	/** 0 = lands dead, 1 = perfectly bouncy. */
	val bounciness: Double = 0.25,
	/** How much sideways force the ground can take before the tree slides. */
	val friction: Double = 0.8,
	/** Only used by the hinge start: bigger trees tip over more slowly. */
	val hingeMassScale: Double = 1.0,
	val maxHingeSpeed: Double = 4.2
)

/**
 * The movement of one falling tree. One small rigid body with three phases:
 *
 * 1. [Phase.HINGED]: the chop. The tree pivots about the stump edge like a door, until it touches something.
 * 2. [Phase.FREE]: a normal physical object. It has a velocity and a spin, gravity pulls it down, and every
 *    block that overlaps the world is pushed back out and stopped, with friction and a little bounce.
 * 3. [Phase.ASLEEP]: it has settled. Nothing moves any more, so it can't start creeping by itself.
 *
 * Positions and velocities are in blocks and blocks per tick. Spin is in radians per tick.
 *
 * All offsets passed in are in the frame of the block the tree was cut from: [colliderOffsets] are
 * the centres of the blocks that collide, [pivot] is the hinge point, and the origin block sits
 * at ([originX], [originY], [originZ]) in the world.
 */
class TreePhysics(
	private val terrain: TreeTerrain,
	private val body: TreeBody,
	colliderOffsets: DoubleArray,
	private val pivot: DoubleArray,
	private val dirX: Double,
	private val dirZ: Double,
	originX: Double,
	originY: Double,
	originZ: Double,
	private val params: PhysicsParams
) {
	enum class Phase { HINGED, FREE, ASLEEP }

	companion object {
		/** Collision cubes are as big as the blocks, so a tree lies flush on the ground. */
		const val HALF = 0.5
		private const val CONTACT_MARGIN = 0.02
		private const val SLOP = 0.01
		private const val MAX_CORRECTION = 0.2
		private const val ITERATIONS = 4
		private const val MAX_SUBSTEP_TRAVEL = 0.35
		private const val BOUNCE_MIN_SPEED = 0.3
		private const val IMPACT_MIN_SPEED = 0.2
		private const val AIR_DRAG = 0.01
		private const val ROLLING_RESISTANCE = 0.9
		private const val SETTLE_SPEED = 0.15
		private const val SETTLE_DAMPING = 0.6

		const val REST_SPEED = 0.015
		const val REST_SPIN = 0.01
		const val QUIET_TICKS = 8
		const val MAX_SETTLE_TICKS = 60
		const val FINISH_DELAY_TICKS = 25

		const val HINGE_RELEASE_ANGLE = 75.0
		const val MAX_HINGE_TICKS = 120
		private const val HINGE_START_SPEED = 0.12
		private const val HINGE_ACCEL = 0.38
		private const val HINGE_HIT_DEPTH = 0.03
	}

	var phase = Phase.HINGED
		private set

	/** Centre of mass, world position. */
	var x = originX + body.centerOfMassX
		private set
	var y = originY + body.centerOfMassY
		private set
	var z = originZ + body.centerOfMassZ
		private set
	var vx = 0.0
		private set
	var vy = 0.0
		private set
	var vz = 0.0
		private set
	var wx = 0.0
		private set
	var wy = 0.0
		private set
	var wz = 0.0
		private set

	/** Orientation of the tree. Identity means "still standing". */
	val rotation = Quaterniond()

	var finished = false
		private set

	private val hingeX = originX + pivot[0]
	private var hingeY = originY + pivot[1]
	private val hingeZ = originZ + pivot[2]
	private val axisX = dirZ
	private val axisZ = -dirX

	private var colliderRel = DoubleArray(0)
	private var hingeRel = DoubleArray(0)
	private var isBase = BooleanArray(0)
	private var maxReach = 0.0

	private var hingeAngle = 0.0
	/** False while the tree is still dropping onto whatever is under its base. */
	private var hingeSettled = false
	private var dropSpeed = 0.0
	private var hingeSpeed = HINGE_START_SPEED
	private var hingeTicks = 0

	private var contactTicks = -1
	private var quietTicks = 0
	private var restTicks = 0
	private var impactVolume = 0f
	private var impactCooldown = 0

	// scratch objects, so the tick doesn't allocate
	private val tmp = Vector3d()
	private val tmp2 = Vector3d()
	private val tmpQ = Quaterniond()
	private val rot = Matrix3d()
	private val rotT = Matrix3d()
	private val invInertiaWorld = Matrix3d()
	private val invMass = 1.0 / body.mass

	private class Contact(
		val nx: Double, val ny: Double, val nz: Double,
		val px: Double, val py: Double, val pz: Double,
		val depth: Double
	) {
		var bounceTarget = 0.0
		var normalImpulse = 0.0
		var frictionX = 0.0
		var frictionY = 0.0
		var frictionZ = 0.0
	}

	private val contacts = ArrayList<Contact>()

	init {
		setColliders(colliderOffsets)
	}

	val colliderCount: Int get() = colliderRel.size / 3

	/** Replaces the colliders after blocks were blown off. The tree's mass and balance point stay as they were. */
	fun setColliders(offsets: DoubleArray) {
		colliderRel = DoubleArray(offsets.size)
		hingeRel = DoubleArray(offsets.size)
		isBase = BooleanArray(offsets.size / 3)
		maxReach = 0.0
		for (i in 0 until offsets.size / 3) {
			colliderRel[i * 3] = offsets[i * 3] - body.centerOfMassX
			colliderRel[i * 3 + 1] = offsets[i * 3 + 1] - body.centerOfMassY
			colliderRel[i * 3 + 2] = offsets[i * 3 + 2] - body.centerOfMassZ
			hingeRel[i * 3] = offsets[i * 3] - pivot[0]
			hingeRel[i * 3 + 1] = offsets[i * 3 + 1] - pivot[1]
			hingeRel[i * 3 + 2] = offsets[i * 3 + 2] - pivot[2]
			// The layer next to the stump rests on it and must not count as landing.
			isBase[i] = offsets[i * 3 + 1] < pivot[1] + 1.0
			val reach = sqrt(
				colliderRel[i * 3] * colliderRel[i * 3] +
					colliderRel[i * 3 + 1] * colliderRel[i * 3 + 1] +
					colliderRel[i * 3 + 2] * colliderRel[i * 3 + 2]
			)
			if (reach > maxReach) maxReach = reach
		}
	}

	/** The volume (0 for none) of a hard impact during the last tick. Reading it clears it. */
	fun consumeImpactVolume(): Float {
		val v = impactVolume
		impactVolume = 0f
		return v
	}

	/** World position of the centre of collider [i]. */
	fun colliderWorld(i: Int, out: DoubleArray) {
		tmp.set(colliderRel[i * 3], colliderRel[i * 3 + 1], colliderRel[i * 3 + 2])
		rotation.transform(tmp)
		out[0] = x + tmp.x
		out[1] = y + tmp.y
		out[2] = z + tmp.z
	}

	/** How fast collider [i] is moving. Spin makes the far end of a tree much faster than its middle. */
	fun colliderSpeed(i: Int): Double {
		tmp.set(colliderRel[i * 3], colliderRel[i * 3 + 1], colliderRel[i * 3 + 2])
		rotation.transform(tmp)
		val sx = vx + wy * tmp.z - wz * tmp.y
		val sy = vy + wz * tmp.x - wx * tmp.z
		val sz = vz + wx * tmp.y - wy * tmp.x
		return sqrt(sx * sx + sy * sy + sz * sz)
	}

	/** Skips the hinge and makes the tree a free body at once. Used for trees that were never cut at the base. */
	fun startFree() {
		if (phase == Phase.HINGED) {
			hingeSpeed = 0.0
			release()
		}
	}

	/**
	 * Hits the tree with an impulse at a world point: it speeds up, and spins if the hit is off-centre.
	 * Also wakes a sleeping tree.
	 */
	fun applyImpulse(px: Double, py: Double, pz: Double, jx: Double, jy: Double, jz: Double) {
		if (phase == Phase.HINGED) {
			// Hit while still hinged: only a tree that had already started to tip keeps that motion.
			if (hingeAngle < 1.0) hingeSpeed = 0.0
			release()
		}
		if (phase == Phase.ASLEEP) {
			phase = Phase.FREE
			quietTicks = 0
			contactTicks = -1
			restTicks = 0
		}
		updateInverseInertia()
		addImpulse(px - x, py - y, pz - z, jx, jy, jz)
	}

	fun tick() {
		if (impactCooldown > 0) impactCooldown--
		when (phase) {
			Phase.HINGED -> hingeTick()
			Phase.FREE -> freeTick()
			Phase.ASLEEP -> {
				restTicks++
				if (restTicks >= FINISH_DELAY_TICKS) finished = true
			}
		}
	}

	// ---------------------------------------------------------------- hinge

	private fun hingeTick() {
		hingeTicks++
		if (hingeTicks > MAX_HINGE_TICKS) {
			release()
			return
		}
		if (!hingeSettled && !dropOntoSupport()) return

		val rad = Math.toRadians(max(0.0, hingeAngle))
		val torque = max(0.06, sin(rad) + 0.04 * cos(rad))
		hingeSpeed += HINGE_ACCEL * torque * params.hingeMassScale
		hingeSpeed = (hingeSpeed * 0.965).coerceAtMost(params.maxHingeSpeed)

		val target = hingeAngle + hingeSpeed
		if (hingeAngle > 5.0 && hingeSpeed > 0.0 && hitsAtHingeAngle(target)) {
			// Find the angle where it first touches, so it doesn't sink into whatever it hit.
			var low = hingeAngle
			var high = target
			repeat(6) {
				val mid = (low + high) * 0.5
				if (hitsAtHingeAngle(mid)) high = mid else low = mid
			}
			hingeAngle = low
			applyHingePose()
			release()
		} else {
			hingeAngle = target.coerceAtMost(HINGE_RELEASE_ANGLE)
			applyHingePose()
			if (hingeAngle >= HINGE_RELEASE_ANGLE) release()
		}
	}

	/** The rotation and position of the tree when it has tipped by [hingeAngle] degrees. */
	private fun applyHingePose() {
		rotation.rotationAxis(Math.toRadians(hingeAngle), axisX, 0.0, axisZ)
		tmp.set(body.centerOfMassX - pivot[0], body.centerOfMassY - pivot[1], body.centerOfMassZ - pivot[2])
		rotation.transform(tmp)
		x = hingeX + tmp.x
		y = hingeY + tmp.y
		z = hingeZ + tmp.z

		// Keep the velocity up to date, so damage and the later hand-over both know how fast it moves.
		val spin = Math.toRadians(hingeSpeed)
		wx = axisX * spin
		wy = 0.0
		wz = axisZ * spin
		vx = wy * (z - hingeZ) - wz * (y - hingeY)
		vy = wz * (x - hingeX) - wx * (z - hingeZ)
		vz = wx * (y - hingeY) - wy * (x - hingeX)
	}

	/** From here on the tree is a free body. It keeps the speed and spin it had. */
	private fun release() {
		applyHingePose()
		phase = Phase.FREE
	}

	private val topProbe = object : BoxVisitor {
		var top = Double.NaN
		var limit = 0.0
		override fun visit(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) {
			if (maxY <= limit && (top.isNaN() || maxY > top)) top = maxY
		}
	}

	/** The top of the highest solid box under the base of the tree, if there is one within reach. */
	private fun supportTop(reach: Double): Double {
		val cx = hingeX - dirX * 0.25
		val cz = hingeZ - dirZ * 0.25
		topProbe.top = Double.NaN
		topProbe.limit = hingeY + 0.05
		terrain.forEachBox(cx - 0.3, hingeY - reach, cz - 0.3, cx + 0.3, hingeY + 0.05, cz + 0.3, topProbe)
		return topProbe.top
	}

	/**
	 * A tree whose base has nothing right under it (the block it was cut from is gone) first drops straight
	 * down onto whatever is below, and only then starts to tip. Returns true once it is resting on something.
	 */
	private fun dropOntoSupport(): Boolean {
		val top = supportTop(dropSpeed + 1.0)
		if (!top.isNaN() && hingeY - top <= 0.05) {
			if (dropSpeed > IMPACT_MIN_SPEED) impactVolume = max(impactVolume, (dropSpeed / 0.8).coerceIn(0.25, 1.0).toFloat())
			hingeY = if (hingeY - top < 0.05) top else hingeY
			hingeSettled = true
			return true
		}
		dropSpeed += params.gravity
		hingeY -= dropSpeed
		if (!top.isNaN() && hingeY <= top) hingeY = top
		applyHingePose()
		vx = 0.0
		vy = -dropSpeed
		vz = 0.0
		wx = 0.0
		wz = 0.0
		return false
	}

	private val hitProbe = object : BoxVisitor {
		var cx = 0.0
		var cy = 0.0
		var cz = 0.0
		var hit = false
		override fun visit(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) {
			val ox = min(cx + HALF, maxX) - max(cx - HALF, minX)
			val oy = min(cy + HALF, maxY) - max(cy - HALF, minY)
			val oz = min(cz + HALF, maxZ) - max(cz - HALF, minZ)
			if (min(ox, min(oy, oz)) > HINGE_HIT_DEPTH) hit = true
		}
	}

	/** Would the tree touch anything at this tip angle? The layer around the stump never counts. */
	private fun hitsAtHingeAngle(angleDeg: Double): Boolean {
		tmpQ.rotationAxis(Math.toRadians(angleDeg), axisX, 0.0, axisZ)
		for (i in 0 until colliderCount) {
			if (isBase[i]) continue
			tmp.set(hingeRel[i * 3], hingeRel[i * 3 + 1], hingeRel[i * 3 + 2])
			tmpQ.transform(tmp)
			hitProbe.cx = hingeX + tmp.x
			hitProbe.cy = hingeY + tmp.y
			hitProbe.cz = hingeZ + tmp.z
			hitProbe.hit = false
			terrain.forEachBox(
				hitProbe.cx - HALF, hitProbe.cy - HALF, hitProbe.cz - HALF,
				hitProbe.cx + HALF, hitProbe.cy + HALF, hitProbe.cz + HALF,
				hitProbe
			)
			if (hitProbe.hit) return true
		}
		return false
	}

	// ----------------------------------------------------------------- free

	private fun freeTick() {
		val speed = sqrt(vx * vx + vy * vy + vz * vz) + sqrt(wx * wx + wy * wy + wz * wz) * maxReach
		val substeps = ceil(speed / MAX_SUBSTEP_TRAVEL).toInt().coerceIn(1, 4)
		var touched = false
		repeat(substeps) {
			if (step(1.0 / substeps)) touched = true
		}

		if (touched) {
			// A tree lying on the ground does not roll away like a ball. Once it is slow, it also stops rocking:
			// the colliders are fixed cubes, so a tilted tree otherwise keeps tipping from one cube to the next.
			val slow = sqrt(vx * vx + vy * vy + vz * vz) < SETTLE_SPEED &&
				sqrt(wx * wx + wy * wy + wz * wz) * maxReach < SETTLE_SPEED * 2
			val damping = if (slow) SETTLE_DAMPING else ROLLING_RESISTANCE
			if (slow) {
				vx *= damping
				vy *= damping
				vz *= damping
			}
			wx *= damping
			wy *= damping
			wz *= damping
			if (contactTicks < 0) contactTicks = 0
		}
		if (contactTicks >= 0) contactTicks++

		val moving = sqrt(vx * vx + vy * vy + vz * vz) >= REST_SPEED ||
			sqrt(wx * wx + wy * wy + wz * wz) >= REST_SPIN
		quietTicks = if (touched && !moving) quietTicks + 1 else 0

		// Settled, or it has had long enough to settle.
		if (quietTicks >= QUIET_TICKS || contactTicks >= MAX_SETTLE_TICKS) sleep()
	}

	private fun sleep() {
		vx = 0.0
		vy = 0.0
		vz = 0.0
		wx = 0.0
		wy = 0.0
		wz = 0.0
		phase = Phase.ASLEEP
		restTicks = 0
	}

	/** One slice of a tick. Returns true if the tree touched the world. */
	private fun step(dt: Double): Boolean {
		vy -= params.gravity * dt
		val drag = 1.0 - AIR_DRAG * dt
		vx *= drag
		vy *= drag
		vz *= drag
		wx *= drag
		wy *= drag
		wz *= drag

		updateInverseInertia()
		gatherContacts()

		var corrX = 0.0
		var corrY = 0.0
		var corrZ = 0.0

		if (contacts.isNotEmpty()) {
			var hardest = 0.0
			for (c in contacts) {
				val approach = -approachSpeed(c)
				if (approach > hardest) hardest = approach
				// A bounce only happens for a real hit, not for resting contact.
				c.bounceTarget = if (c.depth < 0.0) c.depth / dt else {
					if (approach > BOUNCE_MIN_SPEED) approach * params.bounciness else 0.0
				}

				val push = min(max(c.depth - SLOP, 0.0), MAX_CORRECTION)
				if (abs(c.nx) > 0.5 && push > abs(corrX)) corrX = c.nx * push
				if (abs(c.ny) > 0.5 && push > abs(corrY)) corrY = c.ny * push
				if (abs(c.nz) > 0.5 && push > abs(corrZ)) corrZ = c.nz * push
			}
			if (hardest > IMPACT_MIN_SPEED && impactCooldown == 0) {
				impactVolume = max(impactVolume, (hardest / 0.8).coerceIn(0.25, 1.0).toFloat())
				impactCooldown = 6
			}

			repeat(ITERATIONS) { for (c in contacts) solve(c) }
		}

		x += corrX + vx * dt
		y += corrY + vy * dt
		z += corrZ + vz * dt

		val spin = sqrt(wx * wx + wy * wy + wz * wz)
		if (spin > 1.0e-9) {
			tmpQ.rotationAxis(spin * dt, wx / spin, wy / spin, wz / spin)
			tmpQ.mul(rotation, rotation)
			rotation.normalize()
		}
		return contacts.isNotEmpty()
	}

	private fun updateInverseInertia() {
		rot.set(rotation)
		rotT.set(rot).transpose()
		invInertiaWorld.set(rot).mul(body.inverseInertia).mul(rotT)
	}

	private fun approachSpeed(c: Contact): Double {
		val rx = c.px - x
		val ry = c.py - y
		val rz = c.pz - z
		val vrx = vx + wy * rz - wz * ry
		val vry = vy + wz * rx - wx * rz
		val vrz = vz + wx * ry - wy * rx
		return vrx * c.nx + vry * c.ny + vrz * c.nz
	}

	/** How much a unit push along (dx,dy,dz) at relative point (rx,ry,rz) changes its own speed. */
	private fun effectiveMass(rx: Double, ry: Double, rz: Double, dx: Double, dy: Double, dz: Double): Double {
		// (r x d), spun through the inverse inertia, then crossed with r again.
		tmp.set(ry * dz - rz * dy, rz * dx - rx * dz, rx * dy - ry * dx)
		invInertiaWorld.transform(tmp)
		val ax = tmp.y * rz - tmp.z * ry
		val ay = tmp.z * rx - tmp.x * rz
		val az = tmp.x * ry - tmp.y * rx
		return invMass + dx * ax + dy * ay + dz * az
	}

	private fun addImpulse(rx: Double, ry: Double, rz: Double, jx: Double, jy: Double, jz: Double) {
		vx += jx * invMass
		vy += jy * invMass
		vz += jz * invMass
		tmp.set(ry * jz - rz * jy, rz * jx - rx * jz, rx * jy - ry * jx)
		invInertiaWorld.transform(tmp)
		wx += tmp.x
		wy += tmp.y
		wz += tmp.z
	}

	/** Stops the tree moving into the surface at contact [c], and applies friction along it. */
	private fun solve(c: Contact) {
		val rx = c.px - x
		val ry = c.py - y
		val rz = c.pz - z

		// Normal: remove the speed into the surface. The total push may never pull the tree towards it.
		val vn = approachSpeed(c)
		val denom = effectiveMass(rx, ry, rz, c.nx, c.ny, c.nz)
		var jn = (c.bounceTarget - vn) / denom
		val accumulated = max(c.normalImpulse + jn, 0.0)
		jn = accumulated - c.normalImpulse
		c.normalImpulse = accumulated
		addImpulse(rx, ry, rz, c.nx * jn, c.ny * jn, c.nz * jn)

		// Friction: oppose sliding, but never by more than friction x the push into the surface.
		val vrx = vx + wy * rz - wz * ry
		val vry = vy + wz * rx - wx * rz
		val vrz = vz + wx * ry - wy * rx
		val vnNow = vrx * c.nx + vry * c.ny + vrz * c.nz
		val tx = vrx - vnNow * c.nx
		val ty = vry - vnNow * c.ny
		val tz = vrz - vnNow * c.nz
		val slide = sqrt(tx * tx + ty * ty + tz * tz)
		if (slide < 1.0e-9) return
		val dx = tx / slide
		val dy = ty / slide
		val dz = tz / slide
		val jt = -slide / effectiveMass(rx, ry, rz, dx, dy, dz)

		var nfx = c.frictionX + dx * jt
		var nfy = c.frictionY + dy * jt
		var nfz = c.frictionZ + dz * jt
		val limit = params.friction * c.normalImpulse
		val length = sqrt(nfx * nfx + nfy * nfy + nfz * nfz)
		if (length > limit) {
			val scale = if (length > 1.0e-12) limit / length else 0.0
			nfx *= scale
			nfy *= scale
			nfz *= scale
		}
		addImpulse(rx, ry, rz, nfx - c.frictionX, nfy - c.frictionY, nfz - c.frictionZ)
		c.frictionX = nfx
		c.frictionY = nfy
		c.frictionZ = nfz
	}

	// -------------------------------------------------------------- contacts

	private val solidProbe = object : BoxVisitor {
		var found = false
		override fun visit(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) {
			found = true
		}
	}

	private fun isSolidAt(px: Double, py: Double, pz: Double): Boolean {
		solidProbe.found = false
		terrain.forEachBox(px - 1.0e-3, py - 1.0e-3, pz - 1.0e-3, px + 1.0e-3, py + 1.0e-3, pz + 1.0e-3, solidProbe)
		return solidProbe.found
	}

	/**
	 * Compares one collision cube with one box of the world. The contact is along the axis where they overlap
	 * the least, which is the way out that needs the shortest push. This is how vanilla treats entities, and it
	 * means a cube beside a ledge is pushed sideways, not lifted over it.
	 */
	private inner class ContactCollector : BoxVisitor {
		var cx = 0.0
		var cy = 0.0
		var cz = 0.0

		override fun visit(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) {
			val loX = max(cx - HALF, minX)
			val hiX = min(cx + HALF, maxX)
			val loY = max(cy - HALF, minY)
			val hiY = min(cy + HALF, maxY)
			val loZ = max(cz - HALF, minZ)
			val hiZ = min(cz + HALF, maxZ)
			val ox = hiX - loX
			val oy = hiY - loY
			val oz = hiZ - loZ
			if (ox < -CONTACT_MARGIN || oy < -CONTACT_MARGIN || oz < -CONTACT_MARGIN) return

			// Smallest overlap wins. Up wins a tie, so a tree on flat ground never gets sideways contacts.
			var axis = 1
			var depth = oy
			if (ox < depth - 1.0e-9) { axis = 0; depth = ox }
			if (oz < depth - 1.0e-9) { axis = 2; depth = oz }

			val centre = when (axis) {
				0 -> cx
				1 -> cy
				else -> cz
			}
			val boxMid = when (axis) {
				0 -> (minX + maxX) * 0.5
				1 -> (minY + maxY) * 0.5
				else -> (minZ + maxZ) * 0.5
			}
			val sign = if (centre >= boxMid) 1.0 else -1.0
			val face = when (axis) {
				0 -> if (sign > 0) maxX else minX
				1 -> if (sign > 0) maxY else minY
				else -> if (sign > 0) maxZ else minZ
			}

			// Contact point: on the touching face, in the middle of the overlapping patch.
			val px = if (axis == 0) face else (loX + hiX) * 0.5
			val py = if (axis == 1) face else (loY + hiY) * 0.5
			val pz = if (axis == 2) face else (loZ + hiZ) * 0.5

			// A face that is covered by another solid block is inside the ground, not a surface. Skip it.
			val nx = if (axis == 0) sign else 0.0
			val ny = if (axis == 1) sign else 0.0
			val nz = if (axis == 2) sign else 0.0
			if (isSolidAt(px + nx * 0.05, py + ny * 0.05, pz + nz * 0.05)) return

			contacts.add(Contact(nx, ny, nz, px, py, pz, depth))
		}
	}

	private val collector = ContactCollector()

	private fun gatherContacts() {
		contacts.clear()
		for (i in 0 until colliderCount) {
			tmp2.set(colliderRel[i * 3], colliderRel[i * 3 + 1], colliderRel[i * 3 + 2])
			rotation.transform(tmp2)
			collector.cx = x + tmp2.x
			collector.cy = y + tmp2.y
			collector.cz = z + tmp2.z
			val m = HALF + CONTACT_MARGIN
			terrain.forEachBox(
				collector.cx - m, collector.cy - m, collector.cz - m,
				collector.cx + m, collector.cy + m, collector.cz + m,
				collector
			)
		}
	}
}
