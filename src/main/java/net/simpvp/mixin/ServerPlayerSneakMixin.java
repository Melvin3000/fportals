package net.simpvp.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.simpvp.fportals.PortalEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the Spigot PlayerToggleSneakEvent listener: when a player
 * starts sneaking on top of a valid portal, teleport them.
 * (In 26.3, setShiftKeyDown lives on Entity, so we mix there and
 * filter for ServerPlayer.)
 */
@Mixin(Entity.class)
public class ServerPlayerSneakMixin {

	@Inject(method = "setShiftKeyDown", at = @At("HEAD"))
	private void fportals$onSneakChange(boolean sneaking, CallbackInfo ci) {
		if (sneaking && (Object) this instanceof ServerPlayer player) {
			PortalEvents.onSneakStart(player);
		}
	}
}
