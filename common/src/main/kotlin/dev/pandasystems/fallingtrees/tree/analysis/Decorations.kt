package dev.pandasystems.fallingtrees.tree.analysis

/** Stage 4: vines, cocoa, bee nests and other blocks that hang from or attach to the falling tree. */
internal object Decorations {
	private const val MAX_HANGING = 32

	fun collect(world: TreeWorld, logs: Collection<Long>, leaves: Collection<Long>): LinkedHashSet<Long> {
		val result = LinkedHashSet<Long>()
		val anchors = sequenceOf(logs, leaves).flatten()
		val anchorSet = HashSet<Long>(logs).apply { addAll(leaves) }

		for (anchor in anchors) {
			for (i in Geo.DIRS.indices) {
				val n = Geo.offset(anchor, Geo.DIRS[i])
				if (n in anchorSet || n in result) continue
				if (world.classify(n) != BlockClass.DECORATION) continue
				// The anchor lies in direction (i xor 1) as seen from the decoration.
				if (world.attachMask(n) and (1 shl (i xor 1)) == 0) continue
				result.add(n)

				// Weeping vines, hanging moss and the like keep going downwards.
				var cursor = Geo.offset(n, Geo.DIRS[Geo.DOWN])
				var depth = 0
				while (depth < MAX_HANGING && cursor !in anchorSet && cursor !in result &&
					world.classify(cursor) == BlockClass.DECORATION
				) {
					result.add(cursor)
					cursor = Geo.offset(cursor, Geo.DIRS[Geo.DOWN])
					depth++
				}
			}
		}
		return result
	}
}
