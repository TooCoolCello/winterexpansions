package com.winterexpansions.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SpreadingSnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Grass and mycelium live under any snow layer short of a full block. Vanilla only keeps them under 1 layer, so the
 * winter snow this mod builds (up to maxLayers, D3) turned every lawn to dirt by spring. A full 8-layer stack still
 * kills them, as a snow block does.
 */
@Mixin(SpreadingSnowyDirtBlock.class)
abstract class GrassUnderSnowMixin {
    @Inject(method = "canBeGrass", at = @At("HEAD"), cancellable = true)
    private static void winterexpansions$liveUnderSnow(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        BlockState above = level.getBlockState(pos.above());
        if (above.is(Blocks.SNOW) && above.getValue(SnowLayerBlock.LAYERS) < 8) cir.setReturnValue(true);
    }
}
