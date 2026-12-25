package dev.pandasystems.fallingtrees.config.v0.client

import kotlinx.serialization.Serializable

@Serializable
data class SoundSettingsConfig(
	var enabled: Boolean = true,
	var startVolume: Float = 0.7f,
	var endVolume: Float = 0.7f,
)
