package com.frankloq.testmixin;

import com.frankloq.ResetAccessorsTest;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.players.NameAndId;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets a test treat one player as the owner of a singleplayer world. */
@Mixin(GameTestServer.class)
public class GameTestServerMixin {
    @Inject(method = "isSingleplayerOwner", at = @At("HEAD"), cancellable = true)
    private void hwr$testOwner(NameAndId player, CallbackInfoReturnable<Boolean> cir) {
        if (player.id().equals(ResetAccessorsTest.singleplayerOwner)) cir.setReturnValue(true);
    }
}
