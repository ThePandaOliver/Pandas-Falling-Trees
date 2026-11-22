package dev.pandasystems.fallingtrees.tree

import dev.pandasystems.fallingtrees.config.CommonConfig

/** The config matchers, parsed once instead of on every scan. Rebuilt only when the config actually changes. */
class CompiledConfig private constructor(
	val source: CommonConfig,
	val blacklist: BlockMatcher,
	val extraLogs: BlockMatcher,
	val extraLeaves: BlockMatcher,
	val ground: BlockMatcher
) {
	companion object {
		@Volatile
		private var current: CompiledConfig? = null

		fun of(config: CommonConfig): CompiledConfig {
			val cached = current
			if (cached != null && cached.source == config) return cached
			val compiled = CompiledConfig(
				source = config.copy(),
				blacklist = BlockMatcher.fromConfigStrings(config.blacklistedBlocks),
				extraLogs = BlockMatcher.fromConfigStrings(config.extraLogBlocks),
				extraLeaves = BlockMatcher.fromConfigStrings(config.extraLeafBlocks),
				ground = TreeBlocks.GROUND or BlockMatcher.fromConfigStrings(config.extraGroundBlocks)
			)
			current = compiled
			return compiled
		}
	}
}
