package dev.pandasystems.fallingtrees.tree.analysis

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Tests the pure analysis on ASCII fixtures. Layers are listed bottom-up, the first layer being y=1 on top of a
 * ground plane at y=0. Inside a layer, rows run along z and columns along x.
 *
 * `.` air  `L` log  `O` log that is the origin  `P` placed (stripped) log  `l` leaf  `D` decoration
 * `F` foreign block  `I` intent block  `G` ground  `:` ground-free air (no ground plane below, see [fixture])
 */
class TreeAnalyzerTest {
	private class Fixture(
		val blocks: Map<Long, BlockClass>,
		val origin: Long,
		val groundPlane: Boolean
	) : TreeWorld {
		override fun classify(pos: Long): BlockClass =
			blocks[pos] ?: if (groundPlane && Geo.y(pos) <= 0) BlockClass.GROUND else BlockClass.AIR
	}

	private fun fixture(groundPlane: Boolean = true, vararg layers: List<String>): Fixture {
		val blocks = HashMap<Long, BlockClass>()
		var origin: Long? = null
		layers.forEachIndexed { layerIndex, rows ->
			val y = layerIndex + 1
			rows.forEachIndexed { z, row ->
				row.forEachIndexed { x, c ->
					val pos = Geo.pack(x, y, z)
					val cls = when (c) {
						'L' -> BlockClass.LOG
						'O' -> BlockClass.LOG.also { origin = pos }
						'P' -> BlockClass.PLACED_LOG
						'l' -> BlockClass.LEAF
						'D' -> BlockClass.DECORATION
						'F' -> BlockClass.FOREIGN
						'I' -> BlockClass.INTENT
						'G' -> BlockClass.GROUND
						else -> null
					}
					if (cls != null) blocks[pos] = cls
				}
			}
		}
		return Fixture(blocks, requireNotNull(origin) { "fixture has no origin 'O'" }, groundPlane)
	}

	private fun run(f: Fixture, params: AnalysisParams = AnalysisParams()): TreeAnalysis =
		TreeAnalyzer.analyze(f, f.origin, params)

	/** A 1x1 oak: trunk 4 tall in the middle of a 3x3 footprint, leaves around its top and one more layer above. */
	private fun oak(originLayer: Int): Fixture {
		fun trunk(layer: Int) = if (layer == originLayer) 'O' else 'L'
		val layers = mutableListOf<List<String>>()
		for (layer in 1..3) layers.add(listOf("...", ".${trunk(layer)}.", "..."))
		layers.add(listOf("lll", "l${trunk(4)}l", "lll"))
		layers.add(listOf("lll", "lll", "lll"))
		return fixture(true, *layers.toTypedArray())
	}

	@Test
	fun `cutting the base of a single tree fells all of it`() {
		val result = run(oak(originLayer = 1))
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(4, result.logs.size)
		assertEquals(8 + 9, result.leaves.size)
		assertTrue(result.attachments.isEmpty())
		assertEquals(result.origin, result.logs.first())
	}

	@Test
	fun `cutting mid trunk fells only the part above the cut`() {
		val result = run(oak(originLayer = 2))
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(3, result.logs.size)
		assertTrue(result.logs.all { Geo.y(it) >= 2 })
	}

	@Test
	fun `cutting the top log of a grounded trunk does nothing when ground separation is required`() {
		val result = run(oak(originLayer = 4))
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.STILL_GROUNDED, result.reason)
	}

	@Test
	fun `without ground separation any cut fells everything from the origin up`() {
		val result = run(oak(originLayer = 4), AnalysisParams(requireFullGroundSeparation = false))
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(listOf(4), result.logs.map { Geo.y(it) })
	}

	@Test
	fun `a 2x2 trunk stands until the whole layer is cut`() {
		fun layer(vararg rows: String) = rows.toList()
		// 2x2 trunk, 3 tall, with the origin being one of the logs at y=2.
		val standing = fixture(
			true,
			layer("LL", "LL"),
			layer("OL", "LL"),
			layer("LL", "LL")
		)
		val result = run(standing, AnalysisParams(hasLeaves = false))
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.STILL_GROUNDED, result.reason)

		// The last log of that layer: the other three have been removed.
		val lastLog = fixture(
			true,
			layer("LL", "LL"),
			layer("O.", ".."),
			layer("LL", "LL")
		)
		val fall = run(lastLog, AnalysisParams(hasLeaves = false))
		assertIs<TreeAnalysis.Fall>(fall)
		assertEquals(1 + 4, fall.logs.size)
	}

	@Test
	fun `touching trees are separated and only the origin tree falls`() {
		// Two trunks 6 apart whose side branches meet at y=4, canopies overlapping at x=3.
		val width = 11
		fun row(vararg at: Pair<Int, Char>): String {
			val chars = CharArray(width) { '.' }
			for ((x, c) in at) chars[x] = c
			return String(chars)
		}
		val layers = mutableListOf<List<String>>()
		layers.add(listOf(row(1 to 'O', 9 to 'L'))) // y=1 trunk bases at x=1 and x=9
		layers.add(listOf(row(1 to 'L', 9 to 'L')))
		layers.add(listOf(row(1 to 'L', 9 to 'L')))
		layers.add(listOf(row(1 to 'L', 2 to 'L', 3 to 'L', 4 to 'L', 5 to 'L', 6 to 'L', 7 to 'L', 8 to 'L', 9 to 'L')))
		val f = fixtureWithLeavesRadius(layers, leafRadius = 3)
		val result = run(f)
		assertIs<TreeAnalysis.Fall>(result)
		assertFalse(result.logs.any { Geo.x(it) >= 6 }, "the right-hand tree's logs must stay")
		assertTrue(result.logs.any { Geo.x(it) == 2 })
		assertTrue(result.leaves.isNotEmpty())
		assertFalse(result.leaves.any { Geo.x(it) > 6 }, "leaves of the right-hand tree must stay")
	}

	/** Adds a ring of leaves of the given radius around every log at y=4. */
	private fun fixtureWithLeavesRadius(layers: List<List<String>>, leafRadius: Int): Fixture {
		val base = fixture(true, *layers.toTypedArray())
		val blocks = HashMap(base.blocks)
		for ((pos, cls) in base.blocks) {
			if (cls != BlockClass.LOG || Geo.y(pos) != 4) continue
			for (dx in -leafRadius..leafRadius) for (dz in -1..1) for (dy in 0..1) {
				val p = Geo.offset(pos, dx, dy, dz)
				if (p !in blocks) blocks[p] = BlockClass.LEAF
			}
		}
		return Fixture(blocks, base.origin, true)
	}

	@Test
	fun `a wall of planks against the trunk means the tree is part of a build`() {
		val withWall = oak(originLayer = 1).let { f ->
			val blocks = HashMap(f.blocks)
			for (y in 1..3) for (z in 0..2) blocks[Geo.pack(2, y, z)] = BlockClass.FOREIGN
			Fixture(blocks, f.origin, true)
		}
		val result = run(withWall)
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.BUILT_STRUCTURE, result.reason)
	}

	@Test
	fun `a single torch on the trunk falls off with the tree`() {
		val f = oak(originLayer = 1).let {
			Fixture(it.blocks + (Geo.pack(2, 2, 1) to BlockClass.FOREIGN), it.origin, true)
		}
		val result = run(f)
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(listOf(Geo.pack(2, 2, 1)), result.attachments)
	}

	@Test
	fun `a door against the trunk means the tree is part of a build`() {
		val f = oak(originLayer = 1).let {
			Fixture(it.blocks + (Geo.pack(2, 2, 1) to BlockClass.INTENT), it.origin, true)
		}
		val result = run(f)
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.BUILT_STRUCTURE, result.reason)
	}

	@Test
	fun `a stripped log in the falling part means the tree is part of a build`() {
		val f = oak(originLayer = 1).let {
			Fixture(it.blocks + (Geo.pack(1, 3, 1) to BlockClass.PLACED_LOG), it.origin, true)
		}
		val result = run(f)
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.BUILT_STRUCTURE, result.reason)
	}

	@Test
	fun `a flat sheet of logs is not a tree`() {
		val sheet = fixture(
			true,
			listOf("OLL", "LLL", "LLL")
		)
		val result = run(sheet, AnalysisParams(hasLeaves = false, requireFullGroundSeparation = false))
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.BUILT_STRUCTURE, result.reason)
	}

	@Test
	fun `an already severed trunk falls as one piece`() {
		val floating = fixture(
			false,
			listOf("...", "...", "..."),
			listOf("...", ".O.", "..."),
			listOf("...", ".L.", "..."),
			listOf("lll", "lLl", "lll"),
			listOf("lll", "lll", "lll")
		)
		val result = run(floating)
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(3, result.logs.size)
	}

	@Test
	fun `too many logs is rejected as a structure`() {
		val result = run(oak(originLayer = 1), AnalysisParams(maxTrunkBlocks = 3))
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.TOO_BIG, result.reason)
	}

	@Test
	fun `a trunk without a canopy does not fall`() {
		val bare = fixture(
			true,
			listOf("O"), listOf("L"), listOf("L"), listOf("L")
		)
		val result = run(bare)
		assertIs<TreeAnalysis.Reject>(result)
		assertEquals(RejectReason.NO_CANOPY, result.reason)
	}

	@Test
	fun `vines on the trunk fall with it including the hanging part`() {
		val f = oak(originLayer = 1).let {
			val blocks = HashMap(it.blocks)
			// A vine on the side of the trunk at y=3 hanging down to y=1.
			for (y in 1..3) blocks[Geo.pack(2, y, 1)] = BlockClass.DECORATION
			Fixture(blocks, it.origin, true)
		}
		val result = run(f)
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(3, result.decorations.size)
	}

	@Test
	fun `a column plant falls from the cut upwards`() {
		val cactus = fixture(
			true,
			listOf("L"), listOf("O"), listOf("L"), listOf("L")
		)
		val result = run(cactus, AnalysisParams(shape = TrunkShape.COLUMN, hasLeaves = false))
		assertIs<TreeAnalysis.Fall>(result)
		assertEquals(3, result.logs.size)
	}
}
