package dev.gegy.roles.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.gegy.roles.IdentifiableCommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.ServerFunctionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerFunctionManager.class)
public class ServerFunctionManagerMixin {
    @ModifyReturnValue(method = "getGameLoopSender", at = @At("RETURN"))
    private CommandSourceStack setIdentityType(CommandSourceStack source) {
        var identifiableSource = (IdentifiableCommandSource) source;
        identifiableSource.player_roles$setIdentityType(IdentifiableCommandSource.Type.FUNCTION);
        return source;
    }
}
