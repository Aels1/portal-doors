package portaldoors;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Watches players walking through doorways and moves them to the other side. */
public final class Travel {
	private static final Map<UUID, GlobalPosition> LAST = new HashMap<>();

	private record GlobalPosition(ServerLevel level, Vec3 pos) {
	}

	private Travel() {
	}

	static void tick(MinecraftServer server) {
		DoorLinks.prune(server);

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			tickPlayer(player);
		}
	}

	public static void tickPlayer(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 now = player.position();
		GlobalPosition before = LAST.put(player.getUUID(), new GlobalPosition(level, now));

		if (player.isSpectator() || !player.isAlive()) {
			return;
		}

		// A jump of more than a couple of blocks is a teleport, not walking.
		Vec3 from = before != null && before.level() == level && before.pos().distanceToSqr(now) < 4 ? before.pos() : null;

		if (level.dimension().equals(Tunnel.DIMENSION)) {
			Tunnel.tickPlayer(player, from);
		} else if (from != null) {
			checkDoorways(player, from, now);
		}
	}

	private static void checkDoorways(ServerPlayer player, Vec3 from, Vec3 now) {
		ServerLevel level = player.level();
		MinecraftServer server = level.getServer();

		for (DoorLinks.Door door : DoorLinks.all(server)) {
			if (door.partner().isEmpty() || !door.pos().dimension().equals(level.dimension())) {
				continue;
			}

			BlockPos pos = door.pos().pos();
			Vec3 centre = Vec3.atBottomCenterOf(pos);

			if (now.distanceToSqr(centre) > 4 || Math.abs(now.y - centre.y) > 0.75) {
				continue;
			}

			BlockState state = level.getBlockState(pos);

			if (!state.is(PortalDoors.linkedDoor) || !state.getValue(DoorBlock.OPEN)) {
				continue;
			}

			Direction facing = state.getValue(DoorBlock.FACING);
			double was = along(from.subtract(centre), facing);
			double is = along(now.subtract(centre), facing);
			double sideways = Math.abs(along(now.subtract(centre), facing.getClockWise()));
			boolean forward = was < 0 && is >= 0;
			boolean backward = was > 0 && is <= 0;

			if (sideways > 0.5 || !(forward || backward)) {
				continue;
			}

			enter(player, door.pos(), facing, door.partner().get(), forward);
			return;
		}
	}

	private static void enter(ServerPlayer player, GlobalPos source, Direction sourceFacing, GlobalPos target, boolean forward) {
		MinecraftServer server = player.level().getServer();

		if (!DoorLinks.isDoor(server, target)) {
			player.sendSystemMessage(Component.translatable("portaldoors.partner_gone"));
			return;
		}

		Direction targetFacing = server.getLevel(target.dimension()).getBlockState(target.pos()).getValue(DoorBlock.FACING);

		if (server.overworld().getGameRules().get(PortalDoors.instantTravel)) {
			leave(player, target, targetFacing, forward, forward ? sourceFacing : sourceFacing.getOpposite());
		} else {
			Tunnel.enter(player, new Tunnel.Visit(source, sourceFacing, target, targetFacing, 0, forward));
		}
	}

	/**
	 * Puts the player just outside a door.
	 *
	 * @param forward whether the trip began by walking in the front of the source door
	 * @param heading the direction the player was walking
	 */
	static void leave(ServerPlayer player, GlobalPos door, Direction facing, boolean forward, Direction heading) {
		ServerLevel level = player.level().getServer().getLevel(door.dimension());
		Direction out = forward ? facing.getOpposite() : facing;
		BlockState state = level.getBlockState(door.pos());

		if (state.is(PortalDoors.linkedDoor) && !state.getValue(DoorBlock.OPEN)) {
			((DoorBlock) PortalDoors.linkedDoor).setOpen(null, level, state, door.pos(), true);
		}

		if (!hasRoom(level, door.pos(), out)) {
			if (hasRoom(level, door.pos(), out.getOpposite())) {
				out = out.getOpposite();
			}
		}

		Vec3 target = outside(door.pos(), out);

		if (!hasRoom(level, door.pos(), out)) {
			target = Vec3.atBottomCenterOf(door.pos());
		}

		float yaw = player.getYRot() + out.toYRot() - heading.toYRot();
		teleport(player, level, target, yaw);
		level.playSound(null, door.pos(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.4F, 0.7F);
	}

	static void teleport(ServerPlayer player, ServerLevel level, Vec3 target, float yaw) {
		player.teleport(new TeleportTransition(level, target, Vec3.ZERO, yaw, player.getXRot(), TeleportTransition.DO_NOTHING));
		LAST.put(player.getUUID(), new GlobalPosition(level, target));
	}

	private static Vec3 outside(BlockPos door, Direction out) {
		return Vec3.atBottomCenterOf(door).add(out.getStepX() * 0.85, 0, out.getStepZ() * 0.85);
	}

	private static boolean hasRoom(ServerLevel level, BlockPos door, Direction out) {
		Vec3 p = outside(door, out);
		return level.noCollision(new AABB(p.x - 0.3, p.y + 0.01, p.z - 0.3, p.x + 0.3, p.y + 1.8, p.z + 0.3));
	}

	private static double along(Vec3 offset, Direction direction) {
		return offset.x * direction.getStepX() + offset.z * direction.getStepZ();
	}
}
