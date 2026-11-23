package dev.pandasystems.fallingtrees.entity

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TreePhysicsTest {
	/** Terrain made of unit cubes. A cell (x,y,z) covers x..x+1, y..y+1, z..z+1. */
	private class Cells(val solid: (Int, Int, Int) -> Boolean) : TreeTerrain {
		override fun forEachBox(
			minX: Double, minY: Double, minZ: Double,
			maxX: Double, maxY: Double, maxZ: Double,
			visitor: BoxVisitor
		) {
			for (cx in floor(minX).toInt()..floor(maxX).toInt()) {
				for (cy in floor(minY).toInt()..floor(maxY).toInt()) {
					for (cz in floor(minZ).toInt()..floor(maxZ).toInt()) {
						if (!solid(cx, cy, cz)) continue
						visitor.visit(cx.toDouble(), cy.toDouble(), cz.toDouble(), cx + 1.0, cy + 1.0, cz + 1.0)
					}
				}
			}
		}
	}

	/** Ground up to y = 0. */
	private val flat = Cells { _, y, _ -> y < 0 }

	/** A trunk of [height] logs standing on the origin block, falling towards +x. */
	private fun tree(terrain: TreeTerrain, height: Int = 6, originY: Double = 0.0): TreePhysics {
		val centres = DoubleArray(height * 3)
		val masses = DoubleArray(height) { 1.0 }
		for (i in 0 until height) centres[i * 3 + 1] = i + 0.5
		val body = TreeBody(centres, masses)
		return TreePhysics(
			terrain, body, centres, doubleArrayOf(0.5, 0.0, 0.0), 1.0, 0.0,
			0.5, originY, 0.5, PhysicsParams(hingeMassScale = 0.85)
		)
	}

	private fun run(p: TreePhysics, maxTicks: Int = 400): Int {
		var ticks = 0
		while (!p.finished && ticks < maxTicks) {
			p.tick()
			ticks++
		}
		return ticks
	}

	/** Lowest point of the tree's collision cubes. */
	private fun lowest(p: TreePhysics): Double {
		val out = DoubleArray(3)
		var low = Double.MAX_VALUE
		for (i in 0 until p.colliderCount) {
			p.colliderWorld(i, out)
			low = minOf(low, out[1] - TreePhysics.HALF)
		}
		return low
	}

	private fun highest(p: TreePhysics): Double {
		val out = DoubleArray(3)
		var high = -Double.MAX_VALUE
		for (i in 0 until p.colliderCount) {
			p.colliderWorld(i, out)
			high = max(high, out[1] + TreePhysics.HALF)
		}
		return high
	}

	@Test
	fun `a tree on flat ground tips over and comes to rest`() {
		val p = tree(flat)
		val ticks = run(p)

		assertTrue(p.finished, "tree must finish")
		assertEquals(TreePhysics.Phase.ASLEEP, p.phase)
		assertTrue(ticks < 160, "took $ticks ticks")
		assertTrue(lowest(p) > -0.06, "sank ${lowest(p)} into the ground")
		// Lying down means all of it is within about one block of the ground.
		assertTrue(highest(p) < 1.6, "highest point ${highest(p)}")
	}

	@Test
	fun `once asleep the tree never moves again`() {
		val p = tree(flat)
		var guard = 0
		while (p.phase != TreePhysics.Phase.ASLEEP && guard++ < 300) p.tick()
		assertEquals(TreePhysics.Phase.ASLEEP, p.phase)

		val (x, y, z) = Triple(p.x, p.y, p.z)
		repeat(20) { p.tick() }
		assertEquals(x, p.x, 0.0)
		assertEquals(y, p.y, 0.0)
		assertEquals(z, p.z, 0.0)
	}

	@Test
	fun `a tree lying beside a ledge is not lifted over it`() {
		// A 1 block high step starting 6 blocks away in the falling direction.
		val ledge = Cells { x, y, _ -> y < 0 || (x >= 7 && y == 0) }
		val p = tree(ledge)
		run(p)

		assertTrue(p.finished)
		// It may rest against the ledge, but must not have been shoved up on top of it.
		assertTrue(p.y < 1.8, "centre of mass ended up at ${p.y}")
		assertTrue(lowest(p) > -0.06)
	}

	@Test
	fun `a tree on a gentle slope hardly moves`() {
		// Ground drops one block every 6 blocks along +x.
		val slope = Cells { x, y, _ -> y < -(max(0, x) / 6) }
		val p = tree(slope)
		val startX = p.x
		val startZ = p.z
		run(p)

		assertTrue(p.finished)
		val travelled = hypot(p.x - startX, p.z - startZ)
		assertTrue(travelled < 6.5, "moved $travelled blocks")
	}

	@Test
	fun `a tree on a steep slope slides a limited way and stops`() {
		// 45 degree staircase going down along +x.
		val steep = Cells { x, y, _ -> y < -max(0, x) }
		val p = tree(steep)
		run(p, maxTicks = 600)

		assertTrue(p.finished, "tree never settled")
		assertEquals(TreePhysics.Phase.ASLEEP, p.phase)
	}

	@Test
	fun `a tree cut at a cliff edge falls and lands`() {
		// Ground only for x < 1, plus a low floor 6 blocks down.
		val cliff = Cells { x, y, _ -> (x < 1 && y < 0) || y < -6 }
		val p = tree(cliff)
		run(p, maxTicks = 600)

		assertTrue(p.finished)
		assertTrue(p.y < -3.0, "ended at y=${p.y}")
	}

	@Test
	fun `an explosion impulse throws a tree several blocks`() {
		val p = tree(flat)
		p.startFree()
		// A hit from the side at the middle of the tree, about what the explosion code applies.
		val mass = 6.0
		p.applyImpulse(p.x - 1.0, p.y, p.z, 1.0 * mass, 0.5 * mass, 0.0)
		val startX = p.x
		run(p)

		assertTrue(p.finished)
		assertTrue(p.x - startX >= 8.0, "only flew ${p.x - startX} blocks")
		assertTrue(lowest(p) > -0.06, "sank ${lowest(p)} into the ground")
	}

	@Test
	fun `an explosion wakes a tree that was lying still`() {
		val p = tree(flat)
		var guard = 0
		while (p.phase != TreePhysics.Phase.ASLEEP && guard++ < 300) p.tick()
		val startX = p.x
		p.applyImpulse(p.x - 1.0, p.y, p.z, 4.0, 2.0, 0.0)
		assertEquals(TreePhysics.Phase.FREE, p.phase)
		run(p)
		assertTrue(abs(p.x - startX) > 3.0)
	}

	@Test
	fun `a tree with nothing around it just falls`() {
		val air = Cells { _, _, _ -> false }
		val p = tree(air)
		val startY = p.y
		repeat(30) { p.tick() }
		assertTrue(p.y < startY - 3.0, "fell only ${startY - p.y} blocks")
	}

	@Test
	fun `a tree settling on flat ground does not hop`() {
		val p = tree(flat)
		val ys = ArrayList<Double>()
		var freeAt = -1
		var guard = 0
		while (!p.finished && guard++ < 400) {
			p.tick()
			ys.add(lowest(p))
			if (freeAt < 0 && p.phase != TreePhysics.Phase.HINGED) freeAt = ys.size
		}
		// After it first touches down and is nearly still, the lowest point must not jump back up.
		// Allow the first landing bounce; everything after that must be calm.
		val settled = freeAt + 12
		var worstRise = 0.0
		for (i in settled.coerceAtLeast(1) until ys.size) worstRise = max(worstRise, ys[i] - ys[i - 1])
		assertTrue(worstRise < 0.02, "hopped by $worstRise after settling")
	}

	@Test
	fun `a tree whose cut block is gone drops one block and then tips`() {
		// Logs start one block above the ground, the way they do when the mined block is removed.
		val centres = DoubleArray(18)
		for (i in 0 until 6) centres[i * 3 + 1] = i + 1.5
		val body = TreeBody(centres, DoubleArray(6) { 1.0 })
		val p = TreePhysics(
			flat, body, centres, doubleArrayOf(0.5, 1.0, 0.0), 1.0, 0.0,
			0.5, 0.0, 0.5, PhysicsParams(hingeMassScale = 0.85)
		)
		val startY = p.y
		var droppedUpright = false
		var guard = 0
		while (!p.finished && guard++ < 400) {
			p.tick()
			if (p.y < startY - 0.9 && p.rotation.angle() < 0.05) droppedUpright = true
		}
		assertTrue(droppedUpright, "it should fall about a block before tilting")
		assertTrue(p.finished)
		assertTrue(lowest(p) > -0.06, "sank ${lowest(p)}")
		assertTrue(highest(p) < 1.6, "highest ${highest(p)}")
	}
}
