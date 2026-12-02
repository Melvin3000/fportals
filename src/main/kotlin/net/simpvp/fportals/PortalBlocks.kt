package net.simpvp.fportals

import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Block

/**
 * Blocks and world names used by the portal logic, mirroring the
 * original Spigot plugin's Portals.FRAMES set and world name checks.
 */
object PortalBlocks {

	/** Blocks a portal frame can use interchangeably */
	val FRAMES: Set<Block> = setOf(
		Blocks.OBSIDIAN,
		Blocks.CRYING_OBSIDIAN
	)

	/**
	 * Other pressure plates send multiple events when stepped on,
	 * so only wood and stone plates trigger portal teleports.
	 */
	val PLATES: Set<Block> = setOf(
		Blocks.STONE_PRESSURE_PLATE,
		Blocks.OAK_PRESSURE_PLATE,
		Blocks.SPRUCE_PRESSURE_PLATE,
		Blocks.BIRCH_PRESSURE_PLATE,
		Blocks.JUNGLE_PRESSURE_PLATE,
		Blocks.ACACIA_PRESSURE_PLATE,
		Blocks.DARK_OAK_PRESSURE_PLATE
	)

	/**
	 * Worlds (dimension ids) where portals can be created.
	 * Populated from config/fportals/config.yml on server start.
	 */
	var PORTAL_WORLDS: Set<String> = setOf(
		"minecraft:overworld",
		"minecraft:the_nether",
		"minecraft:the_end"
	)

	/** Worlds where an unset portal is removed on death */
	val DEATH_WORLDS: Set<String>
		get() = PORTAL_WORLDS + "pvp"
}
