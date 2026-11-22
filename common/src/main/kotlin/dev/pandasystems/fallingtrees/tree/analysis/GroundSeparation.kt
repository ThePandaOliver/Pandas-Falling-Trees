package dev.pandasystems.fallingtrees.tree.analysis

/** Stage 6: decide which logs actually fall when [origin] is broken. */
internal object GroundSeparation {
	/**
	 * Returns the logs that fall (always including [origin]), or null if the tree stays standing.
	 *
	 * - `requireFullGroundSeparation`: remove the origin, then only logs that can no longer reach a root through
	 *   other logs fall. A 2x2 trunk therefore stands until its last log of that layer is cut.
	 * - otherwise: everything in the tree from the origin's height upwards falls.
	 */
	fun felledLogs(world: TreeWorld, cell: Set<Long>, origin: Long, params: AnalysisParams): Set<Long>? {
		if (!params.requireFullGroundSeparation) {
			val oy = Geo.y(origin)
			return cell.filterTo(LinkedHashSet()) { it == origin || Geo.y(it) >= oy }
		}

		val rest = HashSet<Long>(cell)
		rest.remove(origin)
		val seen = HashSet<Long>()
		val felled = LinkedHashSet<Long>()
		felled.add(origin)

		for (start in rest) {
			if (start in seen) continue
			val component = ArrayList<Long>()
			var anchored = false
			val queue = ArrayDeque<Long>()
			seen.add(start)
			queue.addLast(start)
			while (queue.isNotEmpty()) {
				val cur = queue.removeFirst()
				component.add(cur)
				if (TrunkGraph.isRoot(world, cur)) anchored = true
				for (o in params.shape.offsets) {
					val n = Geo.offset(cur, o)
					if (n in rest && seen.add(n)) queue.addLast(n)
				}
			}
			if (!anchored) felled.addAll(component)
		}

		return if (felled.size > 1) felled else null
	}
}
