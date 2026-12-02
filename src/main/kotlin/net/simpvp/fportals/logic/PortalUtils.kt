package net.simpvp.fportals.logic

import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.network.chat.Style
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.players.NameAndId
import net.minecraft.world.level.GameType
import net.minecraft.stats.Stats
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Relative
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.entity.EntityTypeTest
import net.minecraft.world.phys.AABB
import net.simpvp.fportals.LOGGER
import net.simpvp.fportals.PortalBlocks
import net.simpvp.fportals.db.PortalPos
import net.simpvp.fportals.db.SQLite
import net.simpvp.fportals.util.DelayedTasks
import net.simpvp.mixin.ServerPlayerMixin
import java.util.UUID
import kotlin.math.max

object PortalUtils {

	val justTeleportedEntities = HashSet<UUID>()
	private var teleportableEntities: Set<EntityType<*>> = emptySet()

	fun isOp(server: MinecraftServer, player: ServerPlayer): Boolean =
		server.playerList.isOp(NameAndId(player.gameProfile))

	fun getLevel(server: MinecraftServer, name: String): ServerLevel? {
		val id = Identifier.tryParse(name) ?: return null
		return server.getLevel(ResourceKey.create(Registries.DIMENSION, id))
	}

	fun worldName(level: ServerLevel): String = level.dimension().identifier().toString()

	private fun sendMsg(player: ServerPlayer, message: Component, overlay: Boolean) {
		if (overlay) {
			player.sendOverlayMessage(message)
		} else {
			player.sendSystemMessage(message)
		}
	}

	fun teleport(player: ServerPlayer, portal: PortalPos) {
		if (justTeleportedEntities.contains(player.uuid)) {
			return
		}
		val server = (player as ServerPlayerMixin).fportalsServer()
		val location = BlockPos.containing(player.position().x, player.position().y, player.position().z)
		val from = PortalPos(location, worldName(player.level()))

		val lookup = SQLite.getOtherPortal(PortalPos(portal.x, portal.y, portal.z, worldName(player.level())))
		if (lookup == null) {
			LOGGER.info(String.format("%s destination was null at %d %d %d %s", player.name.string, location.x, location.y, location.z, worldName(player.level())))
			return
		}

		// We want the user to face the same way they did before using the portal
		val yaw = player.yRot
		val pitch = player.xRot

		// The portal is not guaranteed to still exist, e.g. if it was broken
		val destinationLevel = getLevel(server, lookup.destination.world)
		if (destinationLevel == null) {
			LOGGER.info("Destination world does not exist, skipping teleport: " + lookup.destination.world)
			return
		}
		val destPos = lookup.destination.toBlockPos()
		if (!PortalCheck.isValidPortal(destinationLevel, destPos)) {
			LOGGER.info("${player.name.string} destination portal frame is missing.")
			SQLite.deletePortalPair(lookup)
			return
		}

		// Track first usage of this portal pair and alert admins
		val portalUsers = SQLite.getPortalUsers(lookup.a)
		if (!portalUsers.contains(player.uuid) && player.gameMode() == GameType.SURVIVAL) {
			SQLite.addPortalUser(lookup.a, lookup.b, player.uuid)
			LOGGER.info(String.format("%s just used a portal for the first time at '%d %d %d %s'", player.name.string, portal.x, portal.y, portal.z, portal.world))
			val playedTicks = server.playerList.getPlayerStats(player)
				.getValue(Stats.CUSTOM.get(Stats.PLAY_TIME))
			val playedHours = playedTicks / 72000.0
			for (p in server.playerList.getPlayers()) {
				if (!isOp(server, p)) continue
				if (playedHours < SQLite.getPlaytimeConstraint(p.uuid.toString()).toDouble()) {
					val dest = lookup.destination
					val msg = "First use of this portal by " + player.name.string +
						" with playtime of " + String.format("%.2f", playedHours) + " hours"
					val cmd = "/tpc " + dest.x + " " + dest.y + " " + dest.z + " " + dest.world
					sendMsg(
						p,
						Component.literal(msg)
							.withStyle(
								Style.EMPTY
									.withClickEvent(ClickEvent.RunCommand(cmd))
									.withHoverEvent(HoverEvent.ShowText(Component.literal("Click to teleport")))
							)
							.withStyle(ChatFormatting.DARK_RED),
						true
					)
				}
			}
		}

		LOGGER.info(String.format("Portal teleporting %s from '%d %d %d %s' to '%d %d %d %s'", 
			player.name.string, portal.x, portal.y, portal.z, portal.world,
			lookup.destination.x, lookup.destination.y, lookup.destination.z, lookup.destination.world))

		val differentWorld = portal.world != lookup.destination.world
		val safeLocation: Triple<Double, Double, Double>
		if (differentWorld) {
			val safe = findSafeLocation(destinationLevel, lookup.destination, player)
			if (safe == null) {
				sendMsg(player, Component.literal("No safe location in destination world found.").withStyle(ChatFormatting.RED), true)
				return
			}
			safeLocation = safe
		} else {
			safeLocation = Triple(
				lookup.destination.x + 0.5,
				lookup.destination.y.toDouble(),
				lookup.destination.z + 0.5
			)
		}

		if (differentWorld) {
			player.teleportTo(destinationLevel, safeLocation.first, safeLocation.second, safeLocation.third, emptySet(), yaw, pitch, false)
		} else {
			player.teleportTo(safeLocation.first, safeLocation.second, safeLocation.third)
			player.yRot = yaw
			player.xRot = pitch
		}

		teleportNearby(from, lookup.destination, safeLocation, player)
		unsneak(player)
		setTeleported(player)
	}

	/**
	 * Attempts to find a safe location in the destination world by checking
	 * for space above the destination (a portal is not guaranteed to have
	 * air above it). Returns null if no space is found.
	 */
	private fun findSafeLocation(
		level: ServerLevel,
		destination: PortalPos,
		player: Player
	): Triple<Double, Double, Double>? {
		val startX = destination.x
		val startY = destination.y
		val startZ = destination.z

		val playerBB = player.boundingBox
		val widthX = playerBB.getXsize() / 2
		val widthZ = playerBB.getZsize() / 2
		val height = playerBB.getYsize()

		var simulatedBB = AABB(
			startX + 0.5 - widthX, startY.toDouble(), startZ + 0.5 - widthZ,
			startX + 0.5 + widthX, startY + height, startZ + 0.5 + widthZ
		)

		var verticalGap = 0.0

		for (y in startY until level.maxY) {
			val pos = BlockPos(startX, y, startZ)
			val shape = level.getBlockState(pos).getCollisionShape(level, pos)
			
			if (shape.isEmpty()) {
				verticalGap += 1.0
				if (verticalGap >= height) break
				continue
			}

			var optMaxY = Double.NaN
			val aabbs = shape.toAabbs()
			for (aabb in aabbs) {
				val shifted = aabb.move(startX.toDouble(), y.toDouble(), startZ.toDouble())
				
				val overlapX = (shifted.minX < simulatedBB.maxX && shifted.maxX > simulatedBB.minX)
				val overlapY = (shifted.minY < simulatedBB.maxY && shifted.maxY > simulatedBB.minY)
				val overlapZ = (shifted.minZ < simulatedBB.maxZ && shifted.maxZ > simulatedBB.minZ)
				
				if (overlapX && overlapY && overlapZ) {
					if (optMaxY.isNaN() || shifted.maxY > optMaxY) {
						optMaxY = shifted.maxY
					}
				}
			}
			
			if (!optMaxY.isNaN()) {
				verticalGap = 0.0
				simulatedBB = simulatedBB.move(0.0, optMaxY - simulatedBB.minY, 0.0)
				continue
			}

			verticalGap += 1.0
			if (verticalGap >= height) break
		}

		return Triple(startX + 0.5, simulatedBB.minY, startZ + 0.5)
	}

	/**
	 * Teleports entities within a 2 block radius of the source portal to the
	 * destination portal (if they are configured to be teleportable), then
	 * re-teleports the player to work around a client rendering quirk.
	 */
	private fun teleportNearby(
		from: PortalPos,
		entityDest: PortalPos,
		playerDest: Triple<Double, Double, Double>,
		player: ServerPlayer
	) {
		val level = player.level()
		val cx = from.x.toDouble()
		val cy = from.y.toDouble()
		val cz = from.z.toDouble()
		val box = AABB(cx - 2, cy - 2, cz - 2, cx + 2, cy + 2, cz + 2)
		val nearby = level.getEntities(EntityTypeTest.forClass(Entity::class.java), box) { true }

		var somethingTeleported = false
		val destinationWorld = entityDest.world
		val differentWorld = from.world != destinationWorld

		for (entity in nearby) {
			if (teleportableEntities.contains(entity.type)) {
				if (entity.vehicle != null) {
					continue
				}
				if (differentWorld) {
					val destLevel = getLevel((player as ServerPlayerMixin).fportalsServer(), destinationWorld) ?: continue
					entity.teleportTo(destLevel, entityDest.x.toDouble(), entityDest.y.toDouble(), entityDest.z.toDouble(), emptySet(), entity.yRot, entity.xRot, false)
					entity.teleportTo(destLevel, entityDest.x.toDouble(), entityDest.y.toDouble(), entityDest.z.toDouble(), emptySet(), entity.yRot, entity.xRot, false)
				}
				entity.teleportTo(entityDest.x.toDouble(), entityDest.y.toDouble(), entityDest.z.toDouble())
				somethingTeleported = true
			}
		}

		if (somethingTeleported) {
			DelayedTasks.schedule(1) {
				player.teleportTo(cx, cy, cz)
			}
			DelayedTasks.schedule(2) {
				player.teleportTo(playerDest.first, playerDest.second, playerDest.third)
			}
		}
	}

	private fun unsneak(player: ServerPlayer) {
		DelayedTasks.schedule(1) {
			player.setShiftKeyDown(false)
		}
	}

	private fun setTeleported(entity: Entity) {
		justTeleportedEntities.add(entity.uuid)
		DelayedTasks.schedule(20) {
			justTeleportedEntities.remove(entity.uuid)
		}
	}

	/**
	 * Loads config/fportals/config.yml on server start:
	 * - Worlds: dimension ids where portals can be created
	 *   (defaults to overworld, the_nether, the_end if absent)
	 * - EnabledEntities: entity ids teleported along with the player
	 * - DisabledEntitiesAutomatic: regenerated on every start with all
	 *   entity ids NOT in EnabledEntities, for easy copying over
	 * Mirrors the original Bukkit config.yml handling.
	 */
	fun loadTeleportable(configFile: java.io.File) {
		configFile.parentFile?.mkdirs()
		val lines = if (configFile.exists()) configFile.readText().lines() else emptyList()

		val configuredWorlds = readList(lines, "Worlds")
		PortalBlocks.PORTAL_WORLDS = if (configuredWorlds != null && configuredWorlds.isNotEmpty()) {
			configuredWorlds.toSet()
		} else {
			setOf("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")
		}

		val enabledRaw = readList(lines, "EnabledEntities") ?: emptyList()
		val enabled = ArrayList<String>()
		val teleportable = HashSet<EntityType<*>>()
		for (name in enabledRaw) {
			val id = Identifier.tryParse(name) ?: continue
			BuiltInRegistries.ENTITY_TYPE.getOptional(id).ifPresent {
				teleportable.add(it)
			}
			if (teleportable.none { it.toString() == name }) {
				LOGGER.warn("Unknown entity in EnabledEntities: $name")
			} else {
				enabled.add(name)
			}
		}

		// Every entity in the game that is not enabled (like the original)
		val disabled = BuiltInRegistries.ENTITY_TYPE.keySet()
			.filter { it.toString() !in enabled }
			.sorted()

		// Write the config back so the server owner can see it (like saveConfig)
		val sb = StringBuilder()
		sb.append("# Fportals configuration\n")
		sb.append("# Worlds (dimension ids) where portals can be created.\n")
		sb.append("Worlds:\n")
		for (world in PortalBlocks.PORTAL_WORLDS) {
			sb.append("  - $world\n")
		}
		sb.append("# Entities that are teleported along with the player when using a portal.\n")
		sb.append("# Use vanilla entity ids, e.g. minecraft:bat\n")
		sb.append("EnabledEntities:\n")
		for (id in enabled) {
			sb.append("  - $id\n")
		}
		sb.append("# All entities in the game that are NOT in EnabledEntities, for easy copying over.\n")
		sb.append("# Regenerated automatically on server start.\n")
		sb.append("DisabledEntitiesAutomatic:\n")
		for (id in disabled) {
			sb.append("  - $id\n")
		}
		configFile.writeText(sb.toString())

		this.teleportableEntities = teleportable
		LOGGER.info("Loaded " + teleportable.size + " teleportable entities.")
	}

	/**
	 * Reads a YAML list under the given key from plain text lines.
	 * Returns null if the key is not present, an empty list if it has no
	 * entries. Only understands the simple format this mod writes
	 * (no snakeyaml on the classpath).
	 */
	private fun readList(lines: List<String>, key: String): List<String>? {
		val items = ArrayList<String>()
		var inList = false
		for (line in lines) {
			if (inList) {
				val trimmed = line.trim()
				when {
					trimmed.startsWith("-") -> items.add(trimmed.removePrefix("-").trim())
					line.isBlank() || trimmed.startsWith("#") -> Unit
					else -> break
				}
			} else if (line.trim() == "$key:") {
				inList = true
			}
		}
		return items
	}
}
