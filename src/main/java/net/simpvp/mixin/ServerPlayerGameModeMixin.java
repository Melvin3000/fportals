package net.simpvp.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor for the ServerPlayerGameMode#player field.
 */
@Mixin(ServerPlayerGameMode.class)
public interface ServerPlayerGameModeMixin {

	@Accessor("player")
	ServerPlayer fportalsPlayer();
}
