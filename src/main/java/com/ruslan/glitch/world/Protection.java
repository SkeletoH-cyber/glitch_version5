package com.ruslan.glitch.world;

import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.item.BlockItem;
import net.minecraft.util.ActionResult;

/** В мирах Глича блоки нельзя ломать и ставить (в креативе можно, для экспериментов). */
public final class Protection {
    private Protection() {}

    public static void register() {
        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                player.isCreative() || !Dreams.isGlitchWorld(world));
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (Dreams.isGlitchWorld(world) && !player.isCreative()
                    && player.getStackInHand(hand).getItem() instanceof BlockItem) {
                return ActionResult.FAIL;
            }
            return ActionResult.PASS;
        });
    }
}
