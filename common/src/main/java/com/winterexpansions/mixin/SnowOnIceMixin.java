package com.winterexpansions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Snow lies on vanilla ice, so frozen lakes stay white (D15, the user). Vanilla lists ice in
 * {@code snow_layer_cannot_survive_on}; only that first tag check is wrapped, so packed ice and barriers keep it.
 * Runs on both sides, so the client never drops snow the server keeps.
 */
@Mixin(SnowLayerBlock.class)
abstract class SnowOnIceMixin {
    @WrapOperation(method = "canSurvive", at = @At(value = "INVOKE", ordinal = 0,
        target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/tags/TagKey;)Z"))
    private boolean winterexpansions$snowOnIce(BlockState below, TagKey<Block> tag, Operation<Boolean> original) {
        return original.call(below, tag) && !below.is(Blocks.ICE);
    }
}
