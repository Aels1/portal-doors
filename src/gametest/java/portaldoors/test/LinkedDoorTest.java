package portaldoors.test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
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
		checkDimensionFile(helper, server);
		ResourceKey<Level> realTunnel = Tunnel.DIMENSION;
		Tunnel.DIMENSION = Level.NETHER;

		try {
			// Walk through door A, then out of the far end to door B.
			enterTunnel(helper, player, level, a);
			leaveFarEnd(player);
			expectAt(helper, player, level, b, "far end should lead to door B");

			// Turn back: the near end returns you to door A.
			enterTunnel(helper, player, level, a);
			leaveNearEnd(player);
			expectAt(helper, player, level, a, "near end should lead back to door A");

			// One door breaks while you are inside: leave by the other.
			enterTunnel(helper, player, level, a);
			level.setBlock(b, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			leaveFarEnd(player);
			helper.assertTrue(player.level().dimension().equals(Tunnel.DIMENSION), "far end should be sealed");
			leaveNearEnd(player);
			expectAt(helper, player, level, a, "should escape by door A");

			// Both doors break: you are put out where one stood.
			door(level, b);
			enterTunnel(helper, player, level, a);
			level.setBlock(a, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			level.setBlock(b, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			Travel.tickPlayer(player);
			expectAt(helper, player, level, b, "should be thrown out where door B stood");
			door(level, a);
			door(level, b);
		} finally {
			Tunnel.DIMENSION = realTunnel;
		}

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

	/** Decodes the tunnel dimension with the same codec the game uses when it opens a world. */
	private static void checkDimensionFile(GameTestHelper helper, MinecraftServer server) {
		try (InputStream in = LinkedDoorTest.class.getResourceAsStream("/data/portaldoors/dimension/tunnel.json")) {
			JsonElement json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			DataResult<LevelStem> result = LevelStem.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, server.registryAccess()), json);
			helper.assertTrue(result.result().isPresent(), "bad tunnel dimension: " + result.error());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void enterTunnel(GameTestHelper helper, ServerPlayer player, ServerLevel level, BlockPos door) {
		walk(player, level, Vec3.atBottomCenterOf(door).add(0, 0, -0.3), Vec3.atBottomCenterOf(door).add(0, 0, 0.1));
		helper.assertTrue(player.level().dimension().equals(Tunnel.DIMENSION), "player should be in the tunnel");
	}

	private static void leaveFarEnd(ServerPlayer player) {
		Vec3 inside = player.position();
		step(player, new Vec3(inside.x, inside.y, 11.3));
		step(player, new Vec3(inside.x, inside.y, 11.7));
	}

	private static void leaveNearEnd(ServerPlayer player) {
		Vec3 inside = player.position();
		step(player, new Vec3(inside.x, inside.y, 0.7));
		step(player, new Vec3(inside.x, inside.y, 0.3));
	}

	private static void expectAt(GameTestHelper helper, ServerPlayer player, ServerLevel level, BlockPos door, String message) {
		helper.assertTrue(player.level() == level && player.position().distanceTo(Vec3.atBottomCenterOf(door)) < 1.5,
				message + " (at " + player.position() + " in " + player.level().dimension() + ")");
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
