package dev.pandasystems.fallingtrees.config.v0

import dev.pandasystems.fallingtrees.config.v0.common.TreeConfigs
import kotlinx.serialization.Serializable

@Serializable
data class CommonConfigV0(
	var disableCrouchMining: Boolean = false,
	var disableExtraToolDamage: Boolean = false,
	var disableExtraFoodExhaustion: Boolean = false,

	var treeLifetimeLength: Float = 4f,

	val dynamicMiningSpeed: DynamicMiningSpeedConfig = DynamicMiningSpeedConfig(),
	val trees: TreeConfigs = TreeConfigs(),
)

@Serializable
class DynamicMiningSpeedConfig {
	var disable = false
	var speedMultiplication = 0.5f
	var maxSpeedMultiplication = 16f
}
