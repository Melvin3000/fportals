package net.simpvp.mixin;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockState;
import net.simpvp.fportals.PortalEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Replaces the Spigot BlockPlaceEvent listener: placing obsidian checks for
 * dangling portal entries, and placing a diamond/lapis block on a portal
 * frame creates a portal.
 */
@Mixin(BlockItem.class)
public class BlockItemMixin {

	@Inject(method = "placeBlock", at = @At("RETURN"))
	private void fportals$onPlaceBlock(BlockPlaceContext ctx, BlockState state, CallbackInfoReturnable<Boolean> cir) {
		if (Boolean.TRUE.equals(cir.getReturnValue())) {
			PortalEvents.onBlockPlace(ctx, state);
		}
	}
}
