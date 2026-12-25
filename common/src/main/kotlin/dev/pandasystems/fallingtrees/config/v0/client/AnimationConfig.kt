package dev.pandasystems.fallingtrees.config.v0.client

import kotlinx.serialization.Serializable

@Serializable
data class AnimationConfig(
	var fallAnimLength: Float = 2.5f,
	var bounceAngleHeight: Float = 10f,
	var bounceAnimLength: Float = 1f,
)
