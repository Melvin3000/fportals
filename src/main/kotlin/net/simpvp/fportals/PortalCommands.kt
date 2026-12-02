package net.simpvp.fportals

import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import net.minecraft.ChatFormatting
import net.minecraft.commands.Commands
import net.minecraft.commands.CommandSourceStack
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.simpvp.fportals.db.SQLite
import net.simpvp.fportals.logic.PortalUtils

/**
 * The /portallog command, ported from the original plugin.
 * Sets an admin's playtime constraint (hours) for first-use alerts.
 */
object PortalCommands {

	fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
		dispatcher.register(
			Commands.literal("portallog")
				.then(
					Commands.argument("playtime", IntegerArgumentType.integer())
						.executes { ctx ->
							val source = ctx.source
							val entity = source.entity
							if (entity !is ServerPlayer) {
								source.sendFailure(Component.literal("You must be a player to use this command."))
								return@executes 0
							}
							if (!PortalUtils.isOp(source.server, entity)) {
								source.sendFailure(
									Component.literal("You must be an admin to use this command!").withStyle(ChatFormatting.RED)
								)
								return@executes 0
							}

							val playtime = IntegerArgumentType.getInteger(ctx, "playtime")
							SQLite.setPortallog(entity.uuid.toString(), playtime)
							if (playtime > 0) {
								source.sendSuccess(
									{
										Component.literal(
											"This command has been activated. You will be alerted when " +
												"new players use a portal. They must have a playtime of less " +
												"than $playtime hours to trigger the alert."
										).withStyle(ChatFormatting.GREEN)
									},
									true
								)
								LOGGER.info(String.format("%s set the portallog playtime to %d hours.",
									entity.name.string, playtime))
							} else {
								source.sendSuccess(
									{
										Component.literal("The portallog command has been turned off.").withStyle(ChatFormatting.RED)
									},
									true
								)
								LOGGER.info(String.format("%s turned off the portallog.", entity.name.string))
							}
							return@executes 1
						}
				)
		)
	}
}
