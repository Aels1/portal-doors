package portaldoors;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockSetType;

public class LinkedDoorBlock extends DoorBlock {
	public LinkedDoorBlock(BlockSetType type, Properties properties) {
		super(type, properties);
	}

	@Override
	public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		super.setPlacedBy(level, pos, state, placer, stack);

		if (level instanceof ServerLevel serverLevel && placer instanceof Player player) {
			if (level.dimension().equals(Tunnel.DIMENSION)) {
				return;
			}

			boolean linked = DoorLinks.place(serverLevel, pos, player.getUUID());
			player.sendSystemMessage(Component.translatable(linked ? "portaldoors.linked" : "portaldoors.waiting"));
		}
	}
}
