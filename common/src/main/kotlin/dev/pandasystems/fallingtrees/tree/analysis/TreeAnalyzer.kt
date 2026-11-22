package dev.pandasystems.fallingtrees.tree.analysis

/**
 * Entry point of the tree analysis. A pure function of the block classes around [origin]:
 *
 * 1. classify blocks (done by the [TreeWorld])
 * 2. flood the logs and split touching trees by root
 * 3. decide which logs fall (ground separation)
 * 4. assign leaves, then decorations
 * 5. check whether the tree is part of a build
 */
object TreeAnalyzer {
	fun analyze(world: TreeWorld, origin: Long, params: AnalysisParams): TreeAnalysis {
		if (!world.classify(origin).isLog) return TreeAnalysis.Reject(RejectReason.NOT_A_LOG)

		val flood = TrunkGraph.flood(world, origin, params)
		if (flood.tooBig) return TreeAnalysis.Reject(RejectReason.TOO_BIG, DebugInfo(cell = flood.logs))

		val cell = TrunkGraph.partition(world, flood, origin, params)
		val debug = DebugInfo(roots = cell.roots, cell = cell.logs)

		val felled = GroundSeparation.felledLogs(world, cell.logs, origin, params)
			?: return TreeAnalysis.Reject(RejectReason.STILL_GROUNDED, debug)

		val leaves = if (params.lite) LinkedHashSet() else Canopy.assign(world, felled, params)

		if (!params.lite) {
			if (felled.size <= 1 && leaves.isEmpty()) return TreeAnalysis.Reject(RejectReason.NOT_A_TREE, debug)
			if (params.hasLeaves && leaves.size < params.minLeaves) {
				return TreeAnalysis.Reject(RejectReason.NO_CANOPY, debug)
			}
		}

		val verdict = Structures.analyze(world, felled, leaves, params)
		if (verdict.isStructure) {
			return TreeAnalysis.Reject(RejectReason.BUILT_STRUCTURE, debug.copy(foreign = verdict.foreign))
		}

		val decorations = if (params.lite) emptySet() else Decorations.collect(world, felled, leaves)

		val ordered = felled.sortedBy { Geo.distSq(it, origin) }
		return TreeAnalysis.Fall(
			origin = origin,
			logs = ordered,
			branchLogs = cell.branchLogs.filterTo(HashSet()) { it in felled },
			leaves = leaves.toList(),
			decorations = decorations.toList(),
			attachments = verdict.attachments.toList(),
			pivotHint = felled.minWith(compareBy({ Geo.y(it) }, { Geo.distSq(it, origin) })),
			debug = debug.copy(foreign = verdict.foreign)
		)
	}
}
