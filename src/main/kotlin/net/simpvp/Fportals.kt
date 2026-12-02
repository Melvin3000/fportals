package net.simpvp

import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.simpvp.fportals.PortalCommands
import net.simpvp.fportals.PortalEvents
import net.simpvp.fportals.db.SQLite
import net.simpvp.fportals.logic.PortalUtils
import net.fabricmc.loader.api.FabricLoader
import net.simpvp.fportals.LOGGER
import java.io.File

class Fportals : ModInitializer {
	override fun onInitialize() {
		val configDir = FabricLoader.getInstance().configDir.toFile()
		SQLite.connect(File(configDir, "fportals/Portals.sqlite"))
		PortalUtils.loadTeleportable(File(configDir, "fportals/config.yml"))

		ServerTickEvents.END_SERVER_TICK.register { server ->
			PortalEvents.onTick(server)
		}
		ServerLivingEntityEvents.AFTER_DEATH.register { entity, damageSource ->
			PortalEvents.onPlayerDeath(entity)
		}
		CommandRegistrationCallback.EVENT.register { dispatcher, _, _ ->
			PortalCommands.register(dispatcher)
		}
		ServerLifecycleEvents.SERVER_STOPPING.register {
			SQLite.close()
		}

		LOGGER.info("Fportals initialized")
	}
}
