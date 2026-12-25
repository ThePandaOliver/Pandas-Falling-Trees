package dev.pandasystems.fallingtrees.config.v0

import dev.pandasystems.fallingtrees.config.v0.client.AnimationConfig
import dev.pandasystems.fallingtrees.config.v0.client.SoundSettingsConfig
import kotlinx.serialization.Serializable

@Serializable
data class ClientConfigV0(
	var miningShould: MiningOptionEnum = MiningOptionEnum.CHOP_TREE,
	var miningWhileCrouchingShould: MiningOptionEnum = MiningOptionEnum.MINE_SINGLE_BLOCK,

	val soundSettings: SoundSettingsConfig = SoundSettingsConfig(),
	val animation: AnimationConfig = AnimationConfig(),
)

enum class MiningOptionEnum {
	CHOP_TREE,
	MINE_SINGLE_BLOCK
}
