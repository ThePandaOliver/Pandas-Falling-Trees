package dev.pandasystems.fallingtrees.tree.analysis

import kotlin.math.abs

/** Position packing identical to [net.minecraft.core.BlockPos.asLong], without depending on Minecraft classes. */
internal object Geo {
	const val DOWN = 0
	const val UP = 1
	const val ALL_FACES = 0b111111

	/** Same order as [net.minecraft.core.Direction]: DOWN, UP, NORTH, SOUTH, WEST, EAST. */
	val DIRS: Array<IntArray> = arrayOf(
		intArrayOf(0, -1, 0),
		intArrayOf(0, 1, 0),
		intArrayOf(0, 0, -1),
		intArrayOf(0, 0, 1),
		intArrayOf(-1, 0, 0),
		intArrayOf(1, 0, 0)
	)

	/** All 26 neighbours, faces first. */
	val N26: List<IntArray> = buildList {
		addAll(DIRS)
		for (dy in -1..1) for (dx in -1..1) for (dz in -1..1) {
			if (abs(dx) + abs(dy) + abs(dz) > 1) add(intArrayOf(dx, dy, dz))
		}
	}

	fun pack(x: Int, y: Int, z: Int): Long =
		((x.toLong() and 0x3FFFFFF) shl 38) or ((z.toLong() and 0x3FFFFFF) shl 12) or (y.toLong() and 0xFFF)

	fun x(p: Long): Int = (p shr 38).toInt()
	fun y(p: Long): Int = (p shl 52 shr 52).toInt()
	fun z(p: Long): Int = (p shl 26 shr 38).toInt()

	fun offset(p: Long, o: IntArray): Long = pack(x(p) + o[0], y(p) + o[1], z(p) + o[2])
	fun offset(p: Long, dx: Int, dy: Int, dz: Int): Long = pack(x(p) + dx, y(p) + dy, z(p) + dz)
	fun below(p: Long): Long = offset(p, 0, -1, 0)

	fun isFace(o: IntArray): Boolean = abs(o[0]) + abs(o[1]) + abs(o[2]) == 1

	fun distSq(a: Long, b: Long): Long {
		val dx = (x(a) - x(b)).toLong()
		val dy = (y(a) - y(b)).toLong()
		val dz = (z(a) - z(b)).toLong()
		return dx * dx + dy * dy + dz * dz
	}

	fun chebyshev(a: Long, b: Long): Int =
		maxOf(abs(x(a) - x(b)), abs(y(a) - y(b)), abs(z(a) - z(b)))
}
