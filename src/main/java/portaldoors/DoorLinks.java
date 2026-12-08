package portaldoors;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

/** Every placed linked door and its partner, saved with the world. */
public final class DoorLinks {
	public record Door(GlobalPos pos, UUID owner, Optional<GlobalPos> partner) {
		static final Codec<Door> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				GlobalPos.CODEC.fieldOf("pos").forGetter(Door::pos),
				UUIDUtil.CODEC.fieldOf("owner").forGetter(Door::owner),
				GlobalPos.CODEC.optionalFieldOf("partner").forGetter(Door::partner)
		).apply(instance, Door::new));
	}

	private static AttachmentType<List<Door>> doors;

	private DoorLinks() {
	}

	static void register() {
		doors = AttachmentRegistry.createPersistent(PortalDoors.id("doors"), Door.CODEC.listOf());
	}

	public static List<Door> all(MinecraftServer server) {
		return server.overworld().getAttachedOrElse(doors, List.of());
	}

	public static Optional<Door> find(MinecraftServer server, GlobalPos pos) {
		return all(server).stream().filter(door -> door.pos().equals(pos)).findFirst();
	}

	/** True if the lower half of a linked door stands here. Loads the chunk if needed. */
	public static boolean isDoor(MinecraftServer server, GlobalPos pos) {
		ServerLevel level = server.getLevel(pos.dimension());

		if (level == null) {
			return false;
		}

		BlockState state = level.getBlockState(pos.pos());
		return state.is(PortalDoors.linkedDoor) && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
	}

	/** Records a new door. Returns true if it linked to the owner's waiting door. */
	public static boolean place(ServerLevel level, BlockPos blockPos, UUID owner) {
		MinecraftServer server = level.getServer();
		GlobalPos pos = GlobalPos.of(level.dimension(), blockPos.immutable());
		prune(server);

		List<Door> list = new ArrayList<>(all(server));
		remove(list, pos);

		for (int i = list.size() - 1; i >= 0; i--) {
			Door other = list.get(i);

			if (other.owner().equals(owner) && other.partner().isEmpty()) {
				list.set(i, new Door(other.pos(), owner, Optional.of(pos)));
				list.add(new Door(pos, owner, Optional.of(other.pos())));
				save(server, list);
				return true;
			}
		}

		list.add(new Door(pos, owner, Optional.empty()));
		save(server, list);
		return false;
	}

	/** Forgets doors that have been broken. Doors in unloaded chunks are left alone. */
	public static void prune(MinecraftServer server) {
		List<GlobalPos> broken = new ArrayList<>();

		for (Door door : all(server)) {
			ServerLevel level = server.getLevel(door.pos().dimension());

			if (level != null && level.isLoaded(door.pos().pos()) && !isDoor(server, door.pos())) {
				broken.add(door.pos());
			}
		}

		if (!broken.isEmpty()) {
			List<Door> list = new ArrayList<>(all(server));
			broken.forEach(pos -> remove(list, pos));
			save(server, list);
		}
	}

	private static void remove(List<Door> list, GlobalPos pos) {
		list.removeIf(door -> door.pos().equals(pos));
		list.replaceAll(door -> door.partner().filter(pos::equals).isPresent()
				? new Door(door.pos(), door.owner(), Optional.empty())
				: door);
	}

	private static void save(MinecraftServer server, List<Door> list) {
		server.overworld().setAttached(doors, List.copyOf(list));
	}
}
