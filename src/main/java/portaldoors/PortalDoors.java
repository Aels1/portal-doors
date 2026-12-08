package portaldoors;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.gamerule.v1.GameRuleBuilder;

public class PortalDoors implements ModInitializer {
	public static final String MOD_ID = "portaldoors";

	public static Block linkedDoor;
	public static Item linkedDoorItem;
	public static GameRule<Boolean> instantTravel;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, id("linked_door"));
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id("linked_door"));

		linkedDoor = Registry.register(BuiltInRegistries.BLOCK, blockKey,
				new LinkedDoorBlock(BlockSetType.OAK, BlockBehaviour.Properties.ofFullCopy(Blocks.OAK_DOOR).setId(blockKey)));
		linkedDoorItem = Registry.register(BuiltInRegistries.ITEM, itemKey,
				new DoubleHighBlockItem(linkedDoor, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));

		instantTravel = GameRuleBuilder.forBoolean(false)
				.category(GameRuleCategory.MISC)
				.buildAndRegister(id("instant_travel"));

		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS)
				.register(output -> output.accept(linkedDoorItem));

		DoorLinks.register();
		Tunnel.register();

		ServerTickEvents.END_SERVER_TICK.register(Travel::tick);

		// The tunnel is a sealed space: breaking its walls would drop you into the void.
		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
				!level.dimension().equals(Tunnel.DIMENSION) || player.isCreative());
	}
}
