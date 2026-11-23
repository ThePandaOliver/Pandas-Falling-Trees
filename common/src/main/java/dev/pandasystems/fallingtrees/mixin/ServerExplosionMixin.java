package dev.pandasystems.fallingtrees.mixin;

import dev.pandasystems.fallingtrees.tree.TreeExplosions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {
	@Shadow
	@Final
	private ServerLevel level;

	@Shadow
	@Final
	private Vec3 center;

	@Shadow
	@Final
	private float radius;

	/** Once the explosion has broken its blocks, check whether it left a tree without ground. */
	@Inject(method = "interactWithBlocks", at = @At("TAIL"))
	private void fallingtrees$launchSeparatedTrees(List<BlockPos> targetBlocks, CallbackInfo ci) {
		TreeExplosions.INSTANCE.onExplosion(level, center, radius, targetBlocks);
	}
}
