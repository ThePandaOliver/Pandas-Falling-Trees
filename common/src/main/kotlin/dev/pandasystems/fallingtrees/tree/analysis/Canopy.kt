package dev.pandasystems.fallingtrees.tree.analysis

/** Stage 3: which leaves belong to the falling logs rather than to a neighbouring tree or a staying part. */
internal object Canopy {
	/**
	 * Leaves are claimed by whichever log reaches them first. Every log that is not part of [felled] is a rival,
	 * whether it is a stump, the staying half of this tree or a completely separate tree.
	 */
	fun assign(world: TreeWorld, felled: Set<Long>, params: AnalysisParams): LinkedHashSet<Long> {
		if (!params.hasLeaves || params.maxLeafDistance <= 0 || params.maxLeafBlocks <= 0) return LinkedHashSet()

		val candidates = LinkedHashMap<Long, Int>()
		val rivals = LinkedHashSet<Long>()
		val queue = ArrayDeque<Pair<Long, Int>>()
		for (log in felled) queue.addLast(log to 0)

		while (queue.isNotEmpty() && candidates.size < params.maxLeafBlocks) {
			val (cur, dist) = queue.removeFirst()
			val curIsLog = dist == 0 && cur in felled
			for (o in Geo.N26) {
				val n = Geo.offset(cur, o)
				if (n in felled) continue
				val cls = world.classify(n)
				if (cls == BlockClass.LEAF) {
					if (!passesSupportGate(world, cur, curIsLog, n)) continue
					val nd = if (curIsLog) 1 else dist + if (Geo.isFace(o)) 1 else 2
					if (nd > params.maxLeafDistance) continue
					val prev = candidates[n]
					if (prev != null && prev <= nd) continue
					candidates[n] = nd
					queue.addLast(n to nd)
					if (candidates.size >= params.maxLeafBlocks) break
				} else if (cls.isLog) {
					rivals.add(n)
				}
			}
		}

		// Logs hugging the outer rim of the canopy are rivals too, even if our search never touched them.
		for (leaf in candidates.keys) {
			for (o in Geo.N26) {
				val n = Geo.offset(leaf, o)
				if (n !in felled && world.classify(n).isLog) rivals.add(n)
			}
		}

		val owned = if (rivals.isEmpty() || candidates.isEmpty()) {
			LinkedHashSet(candidates.keys)
		} else {
			dropRivalLeaves(world, candidates, felled, rivals)
		}
		return pruneDisconnected(felled, owned)
	}

	/**
	 * Vanilla leaves know their distance to the nearest log. Walking from a leaf to a neighbour with a lower
	 * distance walks towards a different log, which is how a search leaks into the neighbouring tree.
	 */
	private fun passesSupportGate(world: TreeWorld, cur: Long, curIsLog: Boolean, next: Long): Boolean {
		val nextDist = world.leafDistance(next)
		if (nextDist == 0) return true
		if (curIsLog) return nextDist <= 2
		val curDist = world.leafDistance(cur)
		return curDist == 0 || nextDist >= curDist
	}

	private fun dropRivalLeaves(
		world: TreeWorld,
		candidates: Map<Long, Int>,
		felled: Set<Long>,
		rivals: Set<Long>
	): LinkedHashSet<Long> {
		val rivalDist = HashMap<Long, Int>()
		val queue = ArrayDeque<Pair<Long, Int>>()

		for (rival in rivals) {
			for (o in Geo.N26) {
				val adj = Geo.offset(rival, o)
				if (adj in candidates && adj !in rivalDist && passesSupportGate(world, rival, true, adj)) {
					rivalDist[adj] = 1
					queue.addLast(adj to 1)
				}
			}
		}
		while (queue.isNotEmpty()) {
			val (cur, dist) = queue.removeFirst()
			for (o in Geo.N26) {
				val n = Geo.offset(cur, o)
				if (n !in candidates) continue
				if (!passesSupportGate(world, cur, false, n)) continue
				val nd = dist + if (Geo.isFace(o)) 1 else 2
				val prev = rivalDist[n]
				if (prev == null || nd < prev) {
					rivalDist[n] = nd
					queue.addLast(n to nd)
				}
			}
		}

		val owned = LinkedHashSet<Long>()
		for ((leaf, ourDist) in candidates) {
			val theirDist = rivalDist[leaf]
			if (theirDist == null || ourDist < theirDist) {
				owned.add(leaf)
			} else if (ourDist == theirDist && minDistSq(leaf, felled) <= minDistSq(leaf, rivals)) {
				owned.add(leaf)
			}
		}
		return owned
	}

	private fun minDistSq(pos: Long, logs: Set<Long>): Long {
		var min = Long.MAX_VALUE
		for (l in logs) {
			val d = Geo.distSq(pos, l)
			if (d < min) min = d
		}
		return min
	}

	/** Drop leaf pockets that lost their connection to the falling logs when rival leaves were removed. */
	private fun pruneDisconnected(felled: Set<Long>, owned: Set<Long>): LinkedHashSet<Long> {
		val reachable = LinkedHashSet<Long>()
		val queue = ArrayDeque<Long>()
		for (log in felled) {
			for (o in Geo.N26) {
				val n = Geo.offset(log, o)
				if (n in owned && reachable.add(n)) queue.addLast(n)
			}
		}
		while (queue.isNotEmpty()) {
			val cur = queue.removeFirst()
			for (o in Geo.N26) {
				val n = Geo.offset(cur, o)
				if (n in owned && reachable.add(n)) queue.addLast(n)
			}
		}
		return reachable
	}
}
