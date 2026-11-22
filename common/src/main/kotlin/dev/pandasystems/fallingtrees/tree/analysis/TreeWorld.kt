package dev.pandasystems.fallingtrees.tree.analysis

/**
 * What a block means to the tree analysis. The analysis never looks at real block states, only at these classes,
 * which keeps it a pure function that can be unit tested without bootstrapping Minecraft.
 */
enum class BlockClass {
	AIR,

	/** A log that world generation could have produced. */
	LOG,

	/** A log-like block that nature does not generate (stripped logs, wood blocks). A strong "player touched this" signal. */
	PLACED_LOG,
	LEAF,

	/** Vines, cocoa, bee nests and similar blocks that hang or attach to a tree. */
	DECORATION,

	/** Soil the tree can be rooted in. */
	GROUND,

	/** Things that naturally touch trees: grass, flowers, fluids, snow layers. Ignored by the analysis. */
	FILLER,

	/** A block that signals player intent: doors, beds, chests, crafting tables, anything with a block entity. */
	INTENT,

	/** Any other non-natural block: planks, glass, torches, ladders, persistent leaves. */
	FOREIGN;

	val isLog: Boolean get() = this == LOG || this == PLACED_LOG
	val isForeign: Boolean get() = this == FOREIGN || this == INTENT
}

/** Read-only view of the world as the analysis sees it. Positions are packed like [net.minecraft.core.BlockPos.asLong]. */
interface TreeWorld {
	fun classify(pos: Long): BlockClass

	/** Vanilla `LeavesBlock.DISTANCE` (1..7) of the leaf at [pos], or 0 if the block has no such property. */
	fun leafDistance(pos: Long): Int = 0

	/**
	 * Bit mask (indexed by [Geo.DIRS]) of the faces a decoration at [pos] hangs from or attaches to.
	 * Bit `i` means "the supporting block lies in direction `i` from this block".
	 */
	fun attachMask(pos: Long): Int = Geo.ALL_FACES
}

/** How the trunk of a tree is connected. */
enum class TrunkShape(internal val offsets: List<IntArray>) {
	/** Logs connect through faces, edges and corners. Normal trees. */
	BRANCHING_26(Geo.N26),

	/** Logs connect through faces only. Chorus plants. */
	CARDINAL_6(Geo.DIRS.toList()),

	/** Logs connect only straight up and down. Bamboo, cactus. */
	COLUMN(listOf(Geo.DIRS[0], Geo.DIRS[1]))
}

data class AnalysisParams(
	val shape: TrunkShape = TrunkShape.BRANCHING_26,
	val hasLeaves: Boolean = true,
	val requireFullGroundSeparation: Boolean = true,
	val maxTrunkBlocks: Int = 256,
	val maxLeafBlocks: Int = 512,
	val maxLeafDistance: Int = 6,
	val minLeaves: Int = 3,
	/** A foreign structure touching the tree with at least this many blocks makes the tree "built in". */
	val maxForeignBlocks: Int = 6,
	/** Split touching trees by their root clusters. */
	val treeSeparation: Boolean = true,
	/** Maximum Chebyshev distance of a log from the origin. */
	val scanRadius: Int = 32,
	/** Only do the cheap log and ground work. Used while mining, where the exact leaf set is irrelevant. */
	val lite: Boolean = false
)

enum class RejectReason {
	NOT_A_LOG,
	TOO_BIG,

	/** The cut did not separate the tree from the ground. */
	STILL_GROUNDED,

	/** The tree is integrated into a player build. */
	BUILT_STRUCTURE,
	NO_CANOPY,
	NOT_A_TREE
}

/** Extra data for the debug renderer. */
data class DebugInfo(
	val roots: Set<Long> = emptySet(),
	val cell: Set<Long> = emptySet(),
	val foreign: Set<Long> = emptySet()
)

sealed interface TreeAnalysis {
	data class Fall(
		val origin: Long,
		/** Every log that falls, nearest to the origin first. Includes the origin. */
		val logs: List<Long>,
		/** The subset of [logs] that sits on a side branch rather than the trunk. */
		val branchLogs: Set<Long>,
		val leaves: List<Long>,
		val decorations: List<Long>,
		/** Small player-placed blocks stuck to the tree. They break and drop as items instead of falling. */
		val attachments: List<Long>,
		/** The lowest log, a good base for the pivot. */
		val pivotHint: Long,
		val debug: DebugInfo
	) : TreeAnalysis

	data class Reject(val reason: RejectReason, val debug: DebugInfo = DebugInfo()) : TreeAnalysis
}
