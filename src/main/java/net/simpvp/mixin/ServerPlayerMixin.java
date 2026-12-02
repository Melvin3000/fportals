package net.simpvp.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Accessor for the ServerPlayer#server field.
 */
@Mixin(ServerPlayer.class)
public interface ServerPlayerMixin {

	@Accessor("server")
	MinecraftServer fportalsServer();
}
