package dev.pandasystems.fallingtrees.config

import dev.pandasystems.pandalib.config.ConfigManager
import dev.pandasystems.pandalib.config.handle.ConfigHandle
import dev.pandasystems.pandalib.config.store.FileConfigStore
import dev.pandasystems.pandalib.config.store.InMemoryConfigStore
import dev.pandasystems.pandalib.core.platform.MinecraftPaths

lateinit var fallingTreesCommonConfig: ConfigHandle<CommonConfig>
	private set

internal fun initConfigs() {
	fallingTreesCommonConfig = ConfigManager.load(
		FileConfigStore(MinecraftPaths.configPath.resolve("falling-trees-common.json")),
		{ CommonConfig() }
	)
}