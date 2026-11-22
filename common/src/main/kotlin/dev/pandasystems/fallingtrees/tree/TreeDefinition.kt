package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.tree.analysis.TrunkShape
import dev.pandasystems.pandalib.core.handles.Identifier

data class TreeDefinition(
	val id: Identifier,
	val shape: TrunkShape = TrunkShape.BRANCHING_26,
	val logs: BlockMatcher,
	val leaves: BlockMatcher = BlockMatcher.NONE,
	val decorations: BlockMatcher = BlockMatcher.NONE,
	/** Logs of this definition that nature does not place. Finding one means a player touched the tree. */
	val placedLogs: BlockMatcher = BlockMatcher.NONE,
	/** Overrides the `minLeavesRequired` config value for this kind of tree. */
	val minLeaves: Int? = null
) {
	val hasLeaves: Boolean
		get() = leaves !== BlockMatcher.NONE
}
