package portaldoors;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

/** The short, narrow passage between two linked doors. Each trip gets its own copy. */
public final class Tunnel {
	// Not final: the test server cannot create custom dimensions, so tests borrow another one.
	public static ResourceKey<Level> DIMENSION = ResourceKey.create(Registries.DIMENSION, PortalDoors.id("tunnel"));

	private static final int LENGTH = 12;
	private static final int FLOOR = 64;
	private static final int SPACING = 16;

	/** What a player in a tunnel needs to get out again, saved with the player. */
	public record Visit(GlobalPos source, Direction sourceFacing, GlobalPos target, Direction targetFacing, int slot, boolean forward) {
		static final Codec<Visit> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				GlobalPos.CODEC.fieldOf("source").forGetter(Visit::source),
				Direction.CODEC.fieldOf("source_facing").forGetter(Visit::sourceFacing),
				GlobalPos.CODEC.fieldOf("target").forGetter(Visit::target),
				Direction.CODEC.fieldOf("target_facing").forGetter(Visit::targetFacing),
				Codec.INT.fieldOf("slot").forGetter(Visit::slot),
				Codec.BOOL.fieldOf("forward").forGetter(Visit::forward)
		).apply(instance, Visit::new));
	}

	private static AttachmentType<Visit> visit;
	private static AttachmentType<Integer> nextSlot;

	private Tunnel() {
	}

	static void register() {
		visit = AttachmentRegistry.createPersistent(PortalDoors.id("visit"), Visit.CODEC);
		nextSlot = AttachmentRegistry.createPersistent(PortalDoors.id("next_slot"), Codec.INT);
	}

	static void enter(ServerPlayer player, Visit trip) {
		MinecraftServer server = player.level().getServer();
		ServerLevel tunnel = server.getLevel(DIMENSION);

		if (tunnel == null) {
			// Never strand the player: fall back to instant travel.
			Travel.leave(player, trip.target(), trip.targetFacing(), trip.forward(),
					trip.forward() ? trip.sourceFacing() : trip.sourceFacing().getOpposite());
			return;
		}

		int slot = server.overworld().getAttachedOrElse(nextSlot, 0);
		server.overworld().setAttached(nextSlot, (slot + 1) % 4096);

		Visit here = new Visit(trip.source(), trip.sourceFacing(), trip.target(), trip.targetFacing(), slot, trip.forward());
		build(tunnel, slot);
		player.setAttached(visit, here);

		// Keep the player looking the same way relative to the door they walked through.
		Direction heading = trip.forward() ? trip.sourceFacing() : trip.sourceFacing().getOpposite();
		float yaw = player.getYRot() + Direction.SOUTH.toYRot() - heading.toYRot();
		Travel.teleport(player, tunnel, new Vec3(slot * SPACING + 0.5, FLOOR, 2.0), yaw);
	}

	static void tickPlayer(ServerPlayer player, Vec3 from) {
		Visit trip = player.getAttached(visit);

		if (trip == null) {
			return;
		}

		ServerLevel tunnel = player.level();
		MinecraftServer server = tunnel.getServer();
		boolean sourceStands = DoorLinks.isDoor(server, trip.source());
		boolean targetStands = DoorLinks.isDoor(server, trip.target());

		if (!sourceStands && !targetStands) {
			// Step 3 will turn this into an exit to the ghost realm.
			player.sendSystemMessage(Component.translatable("portaldoors.both_gone"));
			exit(player, trip.target(), trip.targetFacing(), trip.forward(), Direction.SOUTH);
			return;
		}

		BlockPos near = new BlockPos(trip.slot() * SPACING, FLOOR, 0);
		BlockPos far = near.south(LENGTH - 1);
		setEnd(tunnel, near, sourceStands);
		setEnd(tunnel, far, targetStands);

		Vec3 now = player.position();

		if (from == null) {
			return;
		}

		if (targetStands && from.z < far.getZ() + 0.5 && now.z >= far.getZ() + 0.5) {
			exit(player, trip.target(), trip.targetFacing(), trip.forward(), Direction.SOUTH);
		} else if (sourceStands && from.z > near.getZ() + 0.5 && now.z <= near.getZ() + 0.5) {
			exit(player, trip.source(), trip.sourceFacing(), trip.forward(), Direction.NORTH);
		}
	}

	private static void exit(ServerPlayer player, GlobalPos door, Direction facing, boolean forward, Direction heading) {
		player.removeAttached(visit);
		Travel.leave(player, door, facing, forward, heading);
	}

	private static void build(ServerLevel level, int slot) {
		int x = slot * SPACING;
		level.getChunk(x >> 4, 0);

		for (int dx = -1; dx <= 1; dx++) {
			for (int y = FLOOR - 1; y <= FLOOR + 3; y++) {
				for (int z = -1; z <= LENGTH; z++) {
					BlockState state;

					if (y == FLOOR - 1) {
						state = Blocks.SOUL_SOIL.defaultBlockState();
					} else if (dx == 0 && y < FLOOR + 3 && z >= 0 && z < LENGTH) {
						state = Blocks.AIR.defaultBlockState();
					} else {
						state = Blocks.DEEPSLATE_TILES.defaultBlockState();
					}

					level.setBlock(new BlockPos(x + dx, y, z), state, Block.UPDATE_CLIENTS);
				}
			}
		}

		for (int z = 3; z < LENGTH; z += 5) {
			level.setBlock(new BlockPos(x, FLOOR + 2, z), Blocks.SOUL_LANTERN.defaultBlockState()
					.setValue(LanternBlock.HANGING, true), Block.UPDATE_CLIENTS);
		}
	}

	/** An end of the tunnel is an open door while its real door stands, and a wall once it breaks. */
	private static void setEnd(ServerLevel level, BlockPos pos, boolean open) {
		boolean hasDoor = level.getBlockState(pos).is(PortalDoors.linkedDoor);

		if (open && !hasDoor) {
			BlockState door = PortalDoors.linkedDoor.defaultBlockState()
					.setValue(DoorBlock.FACING, Direction.SOUTH)
					.setValue(DoorBlock.OPEN, true);
			int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
			level.setBlock(pos, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), flags);
			level.setBlock(pos.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), flags);
		} else if (!open && hasDoor) {
			int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
			level.setBlock(pos, Blocks.DEEPSLATE_TILES.defaultBlockState(), flags);
			level.setBlock(pos.above(), Blocks.DEEPSLATE_TILES.defaultBlockState(), flags);
		}
	}
}
