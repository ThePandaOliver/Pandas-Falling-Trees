package dev.pandasystems.fallingtrees.tree.analysis

import java.util.PriorityQueue

/** Stage 2: the connected log component around the origin, split into separate trees. */
internal object TrunkGraph {
	class Flood(val logs: LinkedHashSet<Long>, val tooBig: Boolean)

	/** Flood the whole log component around [origin]. Not cut at the origin's Y, so the stump below is seen too. */
	fun flood(world: TreeWorld, origin: Long, params: AnalysisParams): Flood {
		val logs = LinkedHashSet<Long>()
		val queue = ArrayDeque<Long>()
		logs.add(origin)
		queue.addLast(origin)
		while (queue.isNotEmpty()) {
			val cur = queue.removeFirst()
			for (o in params.shape.offsets) {
				val n = Geo.offset(cur, o)
				if (n in logs) continue
				if (Geo.chebyshev(n, origin) > params.scanRadius) continue
				if (!world.classify(n).isLog) continue
				if (logs.size >= params.maxTrunkBlocks) return Flood(logs, tooBig = true)
				logs.add(n)
				queue.addLast(n)
			}
		}
		return Flood(logs, tooBig = false)
	}

	/** A log with soil directly below it is a root. */
	fun isRoot(world: TreeWorld, log: Long): Boolean = world.classify(Geo.below(log)) == BlockClass.GROUND

	class Cell(
		/** Logs of the tree the origin belongs to. */
		val logs: Set<Long>,
		val roots: Set<Long>,
		/** Logs on a side branch, by branch order of at least 1. */
		val branchLogs: Set<Long>
	)

	private class Entry(val cost: Double, val pos: Long, val cluster: Int, val order: Int)

	/**
	 * Splits [flood] into one cell per root cluster and returns the cell of [origin].
	 * Edge costs make a log belong to the root it can be reached from by the shortest, most upward path.
	 */
	fun partition(world: TreeWorld, flood: Flood, origin: Long, params: AnalysisParams): Cell {
		val all = flood.logs
		val roots = all.filterTo(LinkedHashSet()) { isRoot(world, it) }

		if (roots.isEmpty()) {
			// An already severed chunk of a tree: nothing to split by.
			return Cell(all, emptySet(), emptySet())
		}

		// Cluster roots by adjacency so that a 2x2 trunk is a single root.
		val clusterOf = HashMap<Long, Int>()
		var clusterCount = 0
		for (root in roots) {
			if (root in clusterOf) continue
			val id = clusterCount++
			val queue = ArrayDeque<Long>()
			clusterOf[root] = id
			queue.addLast(root)
			while (queue.isNotEmpty()) {
				val cur = queue.removeFirst()
				for (o in Geo.N26) {
					val n = Geo.offset(cur, o)
					if (n in roots && n !in clusterOf) {
						clusterOf[n] = id
						queue.addLast(n)
					}
				}
			}
		}

		if (!params.treeSeparation || clusterCount == 1) {
			return Cell(all, roots, branchesOf(all, roots, params))
		}

		val owner = HashMap<Long, Int>()
		val bestCost = HashMap<Long, Double>()
		val order = HashMap<Long, Int>()
		val pq = PriorityQueue<Entry>(compareBy<Entry> { it.cost }.thenBy { it.cluster })
		for (root in roots) {
			bestCost[root] = 0.0
			pq.add(Entry(0.0, root, clusterOf.getValue(root), 0))
		}
		while (pq.isNotEmpty()) {
			val e = pq.poll()
			if (e.pos in owner) continue
			owner[e.pos] = e.cluster
			order[e.pos] = e.order
			for (o in params.shape.offsets) {
				val n = Geo.offset(e.pos, o)
				if (n !in all || n in owner) continue
				val straightUp = o[0] == 0 && o[2] == 0 && o[1] > 0
				val cost = e.cost + when {
					straightUp -> 1.0
					o[1] < 0 -> 3.0
					else -> 1.5
				}
				val prev = bestCost[n]
				if (prev == null || cost < prev) {
					bestCost[n] = cost
					pq.add(Entry(cost, n, e.cluster, if (straightUp) e.order else e.order + 1))
				}
			}
		}

		val originCluster = owner[origin] ?: return Cell(all, roots, emptySet())
		val cell = all.filterTo(LinkedHashSet()) { owner[it] == originCluster }
		val cellRoots = roots.filterTo(LinkedHashSet()) { clusterOf[it] == originCluster }
		val branches = cell.filterTo(LinkedHashSet()) { (order[it] ?: 0) >= 1 }
		return Cell(cell, cellRoots, branches)
	}

	/** Branch order when no splitting was necessary: BFS from the roots, +1 for every non straight-up step. */
	private fun branchesOf(all: Set<Long>, roots: Set<Long>, params: AnalysisParams): Set<Long> {
		val order = HashMap<Long, Int>()
		val queue = ArrayDeque<Long>()
		for (r in roots) {
			order[r] = 0
			queue.addLast(r)
		}
		while (queue.isNotEmpty()) {
			val cur = queue.removeFirst()
			val curOrder = order.getValue(cur)
			for (o in params.shape.offsets) {
				val n = Geo.offset(cur, o)
				if (n !in all || n in order) continue
				val straightUp = o[0] == 0 && o[2] == 0 && o[1] > 0
				order[n] = if (straightUp) curOrder else curOrder + 1
				queue.addLast(n)
			}
		}
		return all.filterTo(HashSet()) { (order[it] ?: 0) >= 1 }
	}
}
