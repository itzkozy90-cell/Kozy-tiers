package dev.itzkozy.tiertags.mixin;

import dev.itzkozy.tiertags.TierTagsClient;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The name shown above a player's head comes from Player#getDisplayName.
 * We put the tier in front of it, on the client only.
 */
@Mixin(Player.class)
public abstract class PlayerMixin {
	@Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
	private void tiertags$addTier(CallbackInfoReturnable<Component> cir) {
		Player self = (Player) (Object) this;
		if (!self.level().isClientSide()) {
			return;
		}
		Component tagged = TierTagsClient.decorate(self.getScoreboardName(), cir.getReturnValue());
		if (tagged != null) {
			cir.setReturnValue(tagged);
		}
	}
}
