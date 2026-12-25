package dev.pandasystems.fallingtrees.client

import dev.pandasystems.fallingtrees.FallingTreesRegistries
import dev.pandasystems.fallingtrees.client.rendering.TreeRenderer
import dev.pandasystems.pandalib.core.rendering.RendererRegistry
import java.util.function.Supplier


class FallingTreesClientMain {
	init {
		instance = this

		RendererRegistry.registerEntityRenderer(Supplier { FallingTreesRegistries.treeEntity.get() }, ::TreeRenderer)
	}

	companion object {
		lateinit var instance: FallingTreesClientMain
			private set
	}
}
