package dev.pandasystems.fallingtrees.tree.analysis

/** Stage 5: is this tree part of somebody's build? */
internal object Structures {
	private const val COMPONENT_CAP = 64

	class Verdict(
		/** True if the tree is integrated into a build and must stay. */
		val isStructure: Boolean,
		/** Small foreign blocks that will break and drop when the tree falls. */
		val attachments: Set<Long>,
		val foreign: Set<Long>
	)

	fun analyze(
		world: TreeWorld,
		logs: Set<Long>,
		leaves: Collection<Long>,
		params: AnalysisParams
	): Verdict {
		if (logs.any { world.classify(it) == BlockClass.PLACED_LOG }) return Verdict(true, emptySet(), emptySet())
		if (hasFlatLogSlab(logs)) return Verdict(true, emptySet(), emptySet())
		if (params.lite) return Verdict(false, emptySet(), emptySet())

		// Foreign blocks touching the tree.
		val touching = LinkedHashSet<Long>()
		for (log in logs) {
			for (o in Geo.N26) {
				val n = Geo.offset(log, o)
				if (world.classify(n).isForeign) touching.add(n)
			}
		}
		for (leaf in leaves) {
			for (o in Geo.DIRS) {
				val n = Geo.offset(leaf, o)
				if (world.classify(n).isForeign) touching.add(n)
			}
		}

		val visited = HashSet<Long>()
		val attachments = LinkedHashSet<Long>()
		val foreign = LinkedHashSet<Long>()
		var structure = false

		for (start in touching) {
			if (start in visited) continue
			val component = ArrayList<Long>()
			var hasIntent = false
			var touchesGround = false
			val queue = ArrayDeque<Long>()
			visited.add(start)
			queue.addLast(start)
			while (queue.isNotEmpty() && component.size < COMPONENT_CAP) {
				val cur = queue.removeFirst()
				component.add(cur)
				val cls = world.classify(cur)
				if (cls == BlockClass.INTENT) hasIntent = true
				for (o in Geo.DIRS) {
					val n = Geo.offset(cur, o)
					val nc = world.classify(n)
					if (nc == BlockClass.GROUND) touchesGround = true
					if (nc.isForeign && visited.add(n)) queue.addLast(n)
				}
			}
			foreign.addAll(component)

			val tooLarge = component.size >= params.maxForeignBlocks || queue.isNotEmpty()
			if (hasIntent || tooLarge || (component.size >= 3 && touchesGround)) {
				structure = true
			} else {
				attachments.addAll(component)
			}
		}

		return Verdict(structure, if (structure) emptySet() else attachments, foreign)
	}

	/** Nature never generates a 3x3 sheet of logs (2x2 trunks are the thickest). Walls and floors do. */
	private fun hasFlatLogSlab(logs: Set<Long>): Boolean {
		for (center in logs) {
			if (slab(logs, center, 0, 2) || slab(logs, center, 1, 2) || slab(logs, center, 0, 1)) return true
		}
		return false
	}

	/** Checks a 3x3 plane through [center] spanned by axes [a] and [b] (0 = x, 1 = y, 2 = z). */
	private fun slab(logs: Set<Long>, center: Long, a: Int, b: Int): Boolean {
		for (da in -1..1) for (db in -1..1) {
			val d = IntArray(3)
			d[a] = da
			d[b] = db
			if (Geo.offset(center, d) !in logs) return false
		}
		return true
	}
}
