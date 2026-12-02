package net.simpvp.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.simpvp.fportals.PortalEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces the Spigot BlockBreakEvent listener: when a player breaks an
 * obsidian block that was part of a portal, deactivate that portal.
 */
@Mixin(ServerPlayerGameMode.class)
public class ServerPlayerGameModeBreakMixin {

	@Inject(method = "destroyBlock", at = @At("HEAD"))
	private void fportals$onDestroyBlockStart(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		PortalEvents.onBlockBreakStart((ServerPlayerGameMode) (Object) this, pos);
	}
}
