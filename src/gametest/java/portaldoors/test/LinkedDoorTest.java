package portaldoors.test;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import portaldoors.DoorLinks;
import portaldoors.PortalDoors;
import portaldoors.Travel;
import portaldoors.Tunnel;

public class LinkedDoorTest {
	@GameTest
	public void walkThroughTunnelAndInstantly(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		MinecraftServer server = level.getServer();
		ServerPlayer player = helper.makeMockServerPlayerInLevel();
		BlockPos a = helper.absolutePos(new BlockPos(1, 2, 3));
		BlockPos b = helper.absolutePos(new BlockPos(5, 2, 3));
		door(level, a);
		door(level, b);

		helper.assertTrue(!DoorLinks.place(level, a, player.getUUID()), "first door should wait");
		helper.assertTrue(DoorLinks.place(level, b, player.getUUID()), "second door should link");
		helper.assertTrue(server.getLevel(Tunnel.DIMENSION) != null, "tunnel dimension did not load; levels=" + server.levelKeys()
				+ " types=" + server.registryAccess().lookup(Registries.DIMENSION_TYPE).map(r -> r.containsKey(PortalDoors.id("tunnel")))
				+ " stems=" + server.registryAccess().lookup(Registries.LEVEL_STEM).map(r -> r.keySet().toString()));

		// Tunnel travel: walk north to south through door A, then out of the far end.
		walk(player, level, Vec3.atBottomCenterOf(a).add(0, 0, -0.3), Vec3.atBottomCenterOf(a).add(0, 0, 0.1));
		helper.assertTrue(player.level().dimension().equals(Tunnel.DIMENSION), "player should be in the tunnel");
		Vec3 inside = player.position();
		step(player, new Vec3(inside.x, inside.y, 11.3));
		step(player, new Vec3(inside.x, inside.y, 11.7));
		helper.assertTrue(player.level() == level, "player should have left the tunnel");
		helper.assertTrue(player.position().distanceTo(Vec3.atBottomCenterOf(b)) < 1.5, "player should be at door B");

		// Instant travel.
		server.overworld().getGameRules().set(PortalDoors.instantTravel, true, server);
		walk(player, level, Vec3.atBottomCenterOf(a).add(0, 0, -0.3), Vec3.atBottomCenterOf(a).add(0, 0, 0.1));
		server.overworld().getGameRules().set(PortalDoors.instantTravel, false, server);
		helper.assertTrue(player.position().distanceTo(Vec3.atBottomCenterOf(b)) < 1.5, "instant travel should reach door B");

		// Breaking a door unlinks its partner.
		level.setBlock(b, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
		DoorLinks.prune(server);
		helper.assertTrue(DoorLinks.find(server, GlobalPos.of(level.dimension(), a)).orElseThrow().partner().isEmpty(),
				"surviving door should be unlinked");

		player.discard();
		helper.succeed();
	}

	private static void door(ServerLevel level, BlockPos pos) {
		BlockState state = PortalDoors.linkedDoor.defaultBlockState()
				.setValue(DoorBlock.FACING, Direction.SOUTH)
				.setValue(DoorBlock.OPEN, true);
		level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
		int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
		level.setBlock(pos, state.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), flags);
		level.setBlock(pos.above(), state.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), flags);
	}

	private static void walk(ServerPlayer player, ServerLevel level, Vec3 from, Vec3 to) {
		player.teleportTo(from.x, from.y, from.z);
		Travel.tickPlayer(player);
		step(player, from);
		step(player, to);
	}

	private static void step(ServerPlayer player, Vec3 to) {
		player.setPos(to.x, to.y, to.z);
		Travel.tickPlayer(player);
	}
}
