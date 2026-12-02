package net.simpvp.fportals

import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.ServerPlayerGameMode
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.simpvp.fportals.db.PortalPos
import net.simpvp.fportals.db.SQLite
import net.simpvp.fportals.logic.PortalCheck
import net.simpvp.fportals.logic.PortalUtils
import net.simpvp.fportals.util.DelayedTasks
import net.simpvp.mixin.ServerPlayerGameModeMixin
import net.simpvp.mixin.ServerPlayerMixin

/**
 * Central dispatch for all portal logic. The methods annotated with
 * @JvmStatic are called from mixins (replacing the Spigot event listeners).
 */
object PortalEvents {

	/**
	 * BlockBreakEvent: an obsidian frame block is about to be broken.
	 */
	@JvmStatic
	fun onBlockBreakStart(gameMode: ServerPlayerGameMode, pos: BlockPos) {
		val player = (gameMode as ServerPlayerGameModeMixin).fportalsPlayer()
		val level = player.level()
		if (level.getBlockState(pos).block !in PortalBlocks.FRAMES) {
			return
		}
		val blockPos = PortalPos(pos, PortalUtils.worldName(level))
		for (portal in SQLite.obsidianChecker(blockPos)) {
			if (!PortalCheck.isValidPortal(level, portal.pos.toBlockPos(), pos)) {
				LOGGER.info("Query returned positive by " + player.name.string)
				SQLite.deletePortalPair(portal)
			}
		}
	}

	// Set to true to trace portal-creation checks in the server log
	private const val DEBUG = false

	/**
	 * BlockPlaceEvent: a block was placed by a player.
	 */
	@JvmStatic
	fun onBlockPlace(ctx: BlockPlaceContext, state: BlockState) {
		if (DEBUG) LOGGER.info("[debug] onBlockPlace fired: ${state.block} at ${ctx.clickedPos} face=${ctx.clickedFace}")
		val level = ctx.level as? ServerLevel ?: run { if (DEBUG) LOGGER.info("[debug] level is not a ServerLevel"); return }
		val player = ctx.player as? ServerPlayer ?: run { if (DEBUG) LOGGER.info("[debug] player is not a ServerPlayer"); return }
		// In 26.3 BlockPlaceContext.getClickedPos() already returns the
		// placement position (relativePos), so no extra .relative(face).
		val placed = ctx.clickedPos
		onBlockPlace(level, player, placed, state.block)
	}

	fun onBlockPlace(level: ServerLevel, player: ServerPlayer, placed: BlockPos, block: Block) {
		if (block in PortalBlocks.FRAMES) {
			checkObsiPlacement(level, player, placed)
			return
		}
		if (block != Blocks.DIAMOND_BLOCK && block != Blocks.LAPIS_BLOCK) {
			return
		}
		val world = PortalUtils.worldName(level)
		if (world !in PortalBlocks.PORTAL_WORLDS) {
			if (DEBUG) LOGGER.info("[debug] world not allowed: $world")
			return
		}

		var location = placed
		// If the block below the placed block is NOT a frame, the placed
		// block is the top of the diamond/lapis pair and the pair starts
		// one block down. (If a frame is below, the placed block is the
		// bottom of the pair, sitting on top of the frame.)
		if (level.getBlockState(placed.below()).block !in PortalBlocks.FRAMES) {
			location = placed.below()
		}

		val belowState = level.getBlockState(location)
		val aboveState = level.getBlockState(location.above())
		val pairValid = (belowState.block == Blocks.DIAMOND_BLOCK && aboveState.block == Blocks.LAPIS_BLOCK)
			|| (belowState.block == Blocks.LAPIS_BLOCK && aboveState.block == Blocks.DIAMOND_BLOCK)
		if (!pairValid) {
			if (DEBUG) LOGGER.info("[debug] pair invalid at ${location}: below=${belowState.block} above=${aboveState.block}")
			return
		}
		if (!PortalCheck.isValidPortal(level, location)) {
			if (DEBUG) LOGGER.info("[debug] frame invalid at ${location}")
			return
		}
		val pos = PortalPos(location, world)
		if (SQLite.getPortalByLocation(pos) > 0) {
			if (DEBUG) LOGGER.info("[debug] portal already exists at ${pos}")
			return
		}
		if (SQLite.getUnsetByLocation(pos) > 0) {
			if (DEBUG) LOGGER.info("[debug] unset portal already exists at ${pos}")
			return
		}

		setPortal(level, location, player)
	}

	private fun setPortal(level: ServerLevel, location: BlockPos, player: ServerPlayer) {
		val uuid = player.uuid
		val world = PortalUtils.worldName(level)
		val unset = SQLite.getUnsetPortal(uuid)

		if (unset == null) {
			// No unset portal for this player, store this one
			SQLite.insertUnsetPortal(uuid, PortalPos(location, world))
			LOGGER.info(String.format("Portal unset by %s at %d %d %d %s",
				player.name.string, location.x, location.y, location.z, world))
			level.setBlock(location, Blocks.AIR.defaultBlockState(), 3, 0)
			level.setBlock(location.above(), Blocks.AIR.defaultBlockState(), 3, 0)
			return
		}

		// The player has an unset portal. The original deletes the row
		// FIRST, then checks validity: if the frame was broken, the
		// stale row is consumed and the next placement starts a fresh
		// unset instead of retrying the broken one forever.
		SQLite.deleteUnsetPortal(uuid)

		val unsetLevel = PortalUtils.getLevel((player as ServerPlayerMixin).fportalsServer(), unset.world)
		val unsetPos = unset.toBlockPos()
		if (unsetLevel == null || !PortalCheck.isValidPortal(unsetLevel, unsetPos)) {
			LOGGER.info("The other portal was broken, so it's been removed.")
			return
		}

		SQLite.insertPortalPair(PortalPos(location, world), unset, uuid)
		LOGGER.info(String.format("Portal set by %s from %d %d %d %s to %d %d %d %s",
			player.name.string,
			location.x, location.y, location.z, world,
			unset.x, unset.y, unset.z, unset.world))
		level.setBlock(location, Blocks.AIR.defaultBlockState(), 3, 0)
		level.setBlock(location.above(), Blocks.AIR.defaultBlockState(), 3, 0)
	}

	private fun checkObsiPlacement(level: ServerLevel, player: ServerPlayer, pos: BlockPos) {
		val blockPos = PortalPos(pos, PortalUtils.worldName(level))
		for (portal in SQLite.obsidianChecker(blockPos)) {
			if (!PortalCheck.isValidPortal(level, portal.pos.toBlockPos(), pos)) {
				LOGGER.info("Query returned positive by " + player.name.string)
				SQLite.deletePortalPair(portal)
			}
		}
	}

	/**
	 * PlayerToggleSneakEvent: the player started sneaking.
	 */
	@JvmStatic
	fun onSneakStart(player: ServerPlayer) {
		val level = player.level()
		val block = BlockPos.containing(player.position().x, player.position().y, player.position().z)
		if (PortalCheck.isValidPortal(level, block)) {
			PortalUtils.teleport(player, PortalPos(block, PortalUtils.worldName(level)))
		}
	}

	/**
	 * Called once per server tick: processes delayed tasks and checks
	 * whether any player is standing on a pressure plate that is part of
	 * a valid portal (replaces the Spigot PlayerInteractEvent listener).
	 */
	@JvmStatic
	fun onTick(server: MinecraftServer) {
		DelayedTasks.tick()
		for (player in server.playerList.getPlayers()) {
			onPlateCheck(player)
		}
	}

	private fun onPlateCheck(player: ServerPlayer) {
		val level = player.level()
		val pos = BlockPos.containing(player.position().x, player.position().y, player.position().z)
		if (level.getBlockState(pos).block !in PortalBlocks.PLATES) {
			return
		}
		if (!PortalCheck.isValidPortal(level, pos)) {
			return
		}
		// Short delay to stop players from teleporting to the wrong
		// location when they walk from one portal to another
		DelayedTasks.schedule(1) {
			PortalUtils.teleport(player, PortalPos(pos, PortalUtils.worldName(level)))
		}
	}

	/**
	 * LivingDeathEvent: remove the player's unset portal if they die
	 * in an allowed world.
	 */
	@JvmStatic
	fun onPlayerDeath(entity: LivingEntity) {
		val player = entity as? ServerPlayer ?: return
		if (PortalUtils.worldName(player.level()) !in PortalBlocks.DEATH_WORLDS) {
			return
		}
		SQLite.deleteUnsetPortal(player.uuid)
	}
}
