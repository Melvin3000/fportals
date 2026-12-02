package net.simpvp.fportals.db

import net.minecraft.core.BlockPos
import net.simpvp.fportals.LOGGER
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.Statement
import java.util.UUID

/** Portal position, stored in the database */
data class PortalPos(
	val x: Int,
	val y: Int,
	val z: Int,
	val world: String
) {
	constructor(pos: BlockPos, world: String) : this(pos.x, pos.y, pos.z, world)

	fun toBlockPos() = BlockPos(x, y, z)
}

/** A portal from the database (location + primary key) */
class PortalLocation(val pos: PortalPos, val id: Int)

/** Result of looking up the other half of a portal pair */
class PortalLookup(val a: Int, val b: Int, val destination: PortalPos)

/**
 * SQLite backend, ported from the original plugin.
 * Database file: config/fportals/Portals.sqlite
 */
object SQLite {

	private var conn: Connection? = null

	/**
	 * Opens the SQLite connection and migrates the schema.
	 */
	fun connect(databaseFile: File) {
		databaseFile.parentFile?.mkdirs()
		val database = "jdbc:sqlite:$databaseFile"

		try {
			Class.forName("org.sqlite.JDBC")
			conn = DriverManager.getConnection(database)

			var st: Statement = conn!!.createStatement()

			/* Get database version */
			val rs = st.executeQuery("PRAGMA user_version;")
			rs.next()
			var userVersion = rs.getInt("user_version")
			rs.close()
			st.close()

			/* Replicates the original plugin's switch (with fallthrough) */
			if (userVersion == 0) {
				LOGGER.info("Database not yet created. Creating ...")
				val query = 
					"CREATE TABLE portal_pairs " +
					"(id INTEGER PRIMARY KEY AUTOINCREMENT," +
					"x INT," +
					"y INT," +
					"z INT," +
					"world TEXT," +
					"pair INTEGER);" +
					"CREATE TABLE unset_portals " +
					"(id INTEGER PRIMARY KEY AUTOINCREMENT," +
					"x INT," +
					"y INT," +
					"z INT," +
					"world TEXT," +
					"uuid BLOB);" +
					"CREATE TABLE purchased_portals " +
					"(id INTEGER PRIMARY KEY AUTOINCREMENT," +
					"uuid BLOB," +
					"amount INT);" +
					"PRAGMA user_version = 1;"
				st = conn!!.createStatement()
				st.executeUpdate(query)
				st.close()
				userVersion = 1
			}
			if (userVersion == 1) {
				LOGGER.info("Migrating to version 2 ...")
				val query = 
					"DROP TABLE purchased_portals;" +
					"PRAGMA user_version = 2;"
				val st2 = conn!!.createStatement()
				st2.executeUpdate(query)
				st2.close()
				userVersion = 2
			}
			if (userVersion == 2) {
				LOGGER.info("Migrating to version 3 ...")
				val query = 
					"CREATE INDEX idx_portal_pairs_id ON portal_pairs (id);" +
					"CREATE INDEX idx_portal_pairs_coords ON portal_pairs (world, x, y, z);" +
					"CREATE INDEX idx_unset_portals_uuid ON unset_portals (uuid);" +
					"CREATE INDEX idx_unset_portals_coords ON unset_portals (world, x, y, z);" +
					"PRAGMA user_version = 3;"
				val st2 = conn!!.createStatement()
				st2.executeUpdate(query)
				st2.close()
				userVersion = 3
			}
			if (userVersion == 3) {
				LOGGER.info("Migrating to version 4 ...")
				val query = 
					"CREATE TABLE portal_users " +
					"(id INTEGER PRIMARY KEY AUTOINCREMENT," +
					"portal INTEGER," +
					"uuid BLOB," +
					"time INTEGER);" +
					"CREATE INDEX idx_portal_users_portal ON portal_users (portal);" +
					"CREATE TABLE portal_log " +
					"(id INTEGER PRIMARY KEY AUTOINCREMENT," +
					"uuid BLOB UNIQUE," +
					"play_time INT);" +
					"CREATE INDEX idx_portal_log_uuid ON portal_log (uuid);" +
					"PRAGMA user_version = 4;"
				val st2 = conn!!.createStatement()
				st2.executeUpdate(query)
				st2.close()
				userVersion = 4
			}
		} catch (e: Exception) {
			LOGGER.error("Could not connect to the portals database", e)
		}
	}

	/**
	 * Closes the database connection.
	 */
	fun close() {
		try {
			conn?.close()
		} catch (e: Exception) {
			LOGGER.error("Could not close the portals database", e)
		}
		conn = null
	}

	/**
	 * Inserts a portal pair into the portal_pairs table.
	 */
	fun insertPortalPair(portal1: PortalPos, portal2: PortalPos, player: UUID) {
		val c = conn ?: return
		try {
			// https://github.com/xerial/sqlite-jdbc/issues/613
			// means we can't insert both rows at the same time.
			val insert = "INSERT INTO portal_pairs (x, y, z, world, pair) VALUES (?, ?, ?, ?, '-1')"
			var st: PreparedStatement = c.prepareStatement(insert, Statement.RETURN_GENERATED_KEYS)
			st.setInt(1, portal1.x)
			st.setInt(2, portal1.y)
			st.setInt(3, portal1.z)
			st.setString(4, portal1.world)
			st.executeUpdate()
			var rs = st.generatedKeys
			rs.next()
			val a = rs.getInt(1)
			rs.close()

			st.setInt(1, portal2.x)
			st.setInt(2, portal2.y)
			st.setInt(3, portal2.z)
			st.setString(4, portal2.world)
			st.executeUpdate()
			rs = st.generatedKeys
			rs.next()
			val b = rs.getInt(1)
			rs.close()
			st.close()

			// Update the two rows to reference each other's primary key
			val update = "WITH const(id, pair) AS (VALUES (?, ?), (?, ?)) UPDATE portal_pairs SET pair = (SELECT pair FROM const WHERE portal_pairs.id = const.id) WHERE id IN (SELECT id FROM const)"
			st = c.prepareStatement(update)
			st.setInt(1, a)
			st.setInt(2, b)
			st.setInt(3, b)
			st.setInt(4, a)
			st.executeUpdate()
			st.close()

			// The portal's creator is considered to know where the portal is.
			addPortalUser(a, b, player)
		} catch (e: Exception) {
			LOGGER.error("Could not insert portal pair", e)
		}
	}

	/**
	 * Delete a portal pair by id.
	 */
	private fun deletePortalPair(id: Int) {
		val c = conn ?: return
		try {
			var query = "DELETE FROM portal_users WHERE portal IN (?, (SELECT DISTINCT pair FROM portal_pairs WHERE id = ?))"
			var st: PreparedStatement = c.prepareStatement(query)
			st.setInt(1, id)
			st.setInt(2, id)
			st.executeUpdate()
			st.close()

			query = "DELETE FROM portal_pairs WHERE id IN (?, (SELECT DISTINCT pair FROM portal_pairs WHERE id = ?))"
			st = c.prepareStatement(query)
			st.setInt(1, id)
			st.setInt(2, id)
			st.executeUpdate()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not delete portal pair", e)
		}
	}

	fun deletePortalPair(portal: PortalLocation) {
		LOGGER.info(String.format("Disabling this portal at '%d %d %d %s'",
			portal.pos.x, portal.pos.y, portal.pos.z, portal.pos.world))
		deletePortalPair(portal.id)
	}

	fun deletePortalPair(portal: PortalLookup) {
		LOGGER.info(String.format("Disabling the portal going to '%d %d %d %s'",
			portal.destination.x, portal.destination.y, portal.destination.z, portal.destination.world))
		deletePortalPair(portal.a)
	}

	/**
	 * Gets the destination of a possible portal-pair. Returns null if there is
	 * no portal at the specified location.
	 */
	fun getOtherPortal(from: PortalPos): PortalLookup? {
		val c = conn ?: return null
		var ret: PortalLookup? = null
		try {
			val query = "SELECT * FROM portal_pairs WHERE id IN " +
				"(SELECT DISTINCT pair FROM portal_pairs " +
				"WHERE x = ? AND y = ? AND z = ? AND world = ?);"
			val st = c.prepareStatement(query)
			st.setInt(1, from.x)
			st.setInt(2, from.y)
			st.setInt(3, from.z)
			st.setString(4, from.world)

			val rs = st.executeQuery()
			while (rs.next()) {
				ret = PortalLookup(
					rs.getInt("id"),
					rs.getInt("pair"),
					PortalPos(rs.getInt("x"), rs.getInt("y"), rs.getInt("z"), rs.getString("world"))
				)
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not look up other portal", e)
		}
		return ret
	}

	/**
	 * Gets a portal by its exact location. Returns the id, -1 if none exists.
	 */
	fun getPortalByLocation(block: PortalPos): Int {
		val c = conn ?: return -1
		var id = -1
		try {
			val query = "SELECT id FROM portal_pairs " +
				"WHERE world = ? AND x = ? AND y = ? AND z = ?"
			val st = c.prepareStatement(query)
			st.setString(1, block.world)
			st.setInt(2, block.x)
			st.setInt(3, block.y)
			st.setInt(4, block.z)

			val rs = st.executeQuery()
			while (rs.next()) {
				id = rs.getInt("id")
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not get portal by location", e)
		}
		return id
	}

	/**
	 * Gets the unset portal location of a given player, if such exists.
	 */
	fun getUnsetPortal(uuid: UUID): PortalPos? {
		val c = conn ?: return null
		var portal: PortalPos? = null
		try {
			val query = "SELECT * FROM unset_portals WHERE uuid = ?"
			val st = c.prepareStatement(query)
			st.setString(1, uuid.toString())
			val rs = st.executeQuery()
			while (rs.next()) {
				portal = PortalPos(rs.getInt("x"), rs.getInt("y"), rs.getInt("z"), rs.getString("world"))
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not get unset portal", e)
		}
		return portal
	}

	/**
	 * Gets an unset portal by its exact location. Returns the id, -1 if none exists.
	 */
	fun getUnsetByLocation(block: PortalPos): Int {
		val c = conn ?: return -1
		var id = -1
		try {
			val query = "SELECT id FROM unset_portals " +
				"WHERE world = ? AND x = ? AND y = ? AND z = ?"
			val st = c.prepareStatement(query)
			st.setString(1, block.world)
			st.setInt(2, block.x)
			st.setInt(3, block.y)
			st.setInt(4, block.z)

			val rs = st.executeQuery()
			while (rs.next()) {
				id = rs.getInt("id")
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not get unset portal by location", e)
		}
		return id
	}

	/**
	 * Inserts the location into the unset_portals table for the player.
	 */
	fun insertUnsetPortal(uuid: UUID, location: PortalPos) {
		val c = conn ?: return
		try {
			val query = "INSERT INTO unset_portals (x, y, z, world, uuid) VALUES (?, ?, ?, ?, ?)"
			val st = c.prepareStatement(query)
			st.setInt(1, location.x)
			st.setInt(2, location.y)
			st.setInt(3, location.z)
			st.setString(4, location.world)
			st.setString(5, uuid.toString())
			st.executeUpdate()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not insert unset portal", e)
		}
	}

	/**
	 * Removes the player's entries in the unset_portals table.
	 */
	fun deleteUnsetPortal(uuid: UUID) {
		val c = conn ?: return
		try {
			val query = "DELETE FROM unset_portals WHERE uuid = ?"
			val st = c.prepareStatement(query)
			st.setString(1, uuid.toString())
			st.executeUpdate()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not delete unset portal", e)
		}
	}

	/**
	 * Called whenever a frame block is broken or placed; finds portals
	 * within range of the block in the database.
	 */
	fun obsidianChecker(block: PortalPos): List<PortalLocation> {
		val c = conn
		val locations = ArrayList<PortalLocation>()
		if (c == null) return locations
		try {
			val query = "SELECT * FROM portal_pairs WHERE world = ? AND " +
				"x BETWEEN ? AND ? AND " +
				"y BETWEEN ? AND ? AND " +
				"z BETWEEN ? AND ?"
			val st = c.prepareStatement(query)
			st.setString(1, block.world)
			st.setInt(2, block.x - 1)
			st.setInt(3, block.x + 1)
			st.setInt(4, block.y - 2)
			st.setInt(5, block.y + 1)
			st.setInt(6, block.z - 1)
			st.setInt(7, block.z + 1)

			val rs = st.executeQuery()
			while (rs.next()) {
				val id = rs.getInt("id")
				locations.add(PortalLocation(PortalPos(rs.getInt("x"), rs.getInt("y"), rs.getInt("z"), block.world), id))
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Obsidian checker query failed", e)
		}
		return locations
	}

	/**
	 * Adds a player to the list of players that have used this portal.
	 */
	fun addPortalUser(a: Int, b: Int, uuid: UUID) {
		val c = conn ?: return
		try {
			val query = "INSERT INTO portal_users (portal, uuid, time) VALUES (?, ?, ?)"
			val st = c.prepareStatement(query)
			st.setString(2, uuid.toString())
			st.setLong(3, System.currentTimeMillis() / 1000L)

			st.setInt(1, a)
			st.executeUpdate()

			st.setInt(1, b)
			st.executeUpdate()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not add portal user", e)
		}
	}

	/**
	 * Gets the list of all players who have used this portal.
	 */
	fun getPortalUsers(id: Int): List<UUID> {
		val c = conn
		val userList = ArrayList<UUID>()
		if (c == null) return userList
		try {
			val query = "SELECT uuid FROM portal_users WHERE portal = ?"
			val st = c.prepareStatement(query)
			st.setInt(1, id)
			val rs = st.executeQuery()
			while (rs.next()) {
				val userUuid = rs.getString("uuid")
				try {
					userList.add(UUID.fromString(userUuid))
				} catch (e: Exception) {
					LOGGER.warn("Invalid uuid from portal_users: $userUuid")
				}
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not get portal users", e)
		}
		return userList
	}

	/**
	 * Gets the constraint that limits which players alert admins on portal use.
	 * All players with less hours than this will be logged.
	 */
	fun getPlaytimeConstraint(uuid: String): Int {
		val c = conn ?: return 0
		var portallogInt = 0
		try {
			val query = "SELECT * FROM portal_log WHERE uuid = ?"
			val st = c.prepareStatement(query)
			st.setString(1, uuid)
			val rs = st.executeQuery()
			while (rs.next()) {
				portallogInt = rs.getInt("play_time")
			}
			rs.close()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not get playtime constraint", e)
		}
		return portallogInt
	}

	/**
	 * Sets an admin's playtime constraint (in hours) for portal use alerts.
	 */
	fun setPortallog(uuid: String, playtime: Int) {
		val c = conn ?: return
		try {
			val query = "INSERT OR REPLACE INTO portal_log (uuid, play_time) VALUES (?, ?)"
			val st = c.prepareStatement(query)
			st.setString(1, uuid)
			st.setInt(2, playtime)
			st.executeUpdate()
			st.close()
		} catch (e: Exception) {
			LOGGER.error("Could not set portallog", e)
		}
	}
}
