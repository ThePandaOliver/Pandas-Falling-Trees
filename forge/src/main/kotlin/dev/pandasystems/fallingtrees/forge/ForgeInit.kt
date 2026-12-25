package dev.pandasystems.fallingtrees.forge

import dev.pandasystems.fallingtrees.FallingTreesMain
import dev.pandasystems.fallingtrees.client.FallingTreesClientMain
import dev.pandasystems.fallingtrees.modId
import net.minecraftforge.api.distmarker.Dist
import net.minecraftforge.fml.common.Mod
import net.minecraftforge.fml.loading.FMLEnvironment

@Mod(modId)
internal class ForgeInit {
	init {
		FallingTreesMain()
		if (FMLEnvironment.dist == Dist.CLIENT) {
			FallingTreesClientMain()
		}
	}
}
