package net.simpvp.fportals.logic

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.simpvp.fportals.PortalBlocks

/**
 * Checks whether the given location contains a valid portal, meaning
 * whether the location has obsidian set up in such a way that would
 * create a valid portal (no SQL lookups).
 */
object PortalCheck {

	private val PATH_EASTWEST = arrayOf(
		Direction.DOWN, Direction.EAST, Direction.UP,
		Direction.UP, Direction.UP, Direction.WEST, Direction.WEST,
		Direction.DOWN, Direction.DOWN, Direction.DOWN
	)

	private val PATH_NORTH_SOUTH = arrayOf(
		Direction.DOWN, Direction.SOUTH,
		Direction.UP, Direction.UP, Direction.UP, Direction.NORTH,
		Direction.NORTH, Direction.DOWN, Direction.DOWN, Direction.DOWN
	)

	/**
	 * @param portal the location of the portal, given the lower block in its center
	 * @param broken a hack for the check used in BlockBreak: the location of a
	 * block that has just been broken, such that it can be counted as air, given
	 * that blocks are not actually broken until the break is finished.
	 */
	fun isValidPortal(level: Level, portal: BlockPos, broken: BlockPos? = null): Boolean {
		var block = portal
		var eastWestValid = true

		for (dir in PATH_EASTWEST) {
			block = block.relative(dir)
			val isFrame = level.getBlockState(block).block in PortalBlocks.FRAMES
			val isBroken = broken != null && block == broken
			if (DEBUG) println("[fportals-debug] EW check at $block: isFrame=$isFrame, isBroken=$isBroken")
			if (!isFrame || isBroken) {
				eastWestValid = false
				break
			}
		}

		if (eastWestValid) {
			return true
		}

		block = portal
		for (dir in PATH_NORTH_SOUTH) {
			block = block.relative(dir)
			val isFrame = level.getBlockState(block).block in PortalBlocks.FRAMES
			val isBroken = broken != null && block == broken
			if (DEBUG) println("[fportals-debug] NS check at $block: isFrame=$isFrame, isBroken=$isBroken")
			if (!isFrame || isBroken) {
				return false
			}
		}
		return true
	}

	private const val DEBUG = true
}
