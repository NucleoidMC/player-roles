package dev.gegy.roles.mixin.command;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.brigadier.CommandDispatcher;
import dev.gegy.roles.override.command.CommandOverride;
import dev.gegy.roles.override.command.CommandTestContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(Commands.class)
public class CommandManagerMixin {
    @Inject(method = "sendCommands", at = @At("HEAD"))
    private void beforeSendCommandTree(ServerPlayer player, CallbackInfo ci) {
        CommandTestContext.startSuggesting();
    }

    @Inject(method = "sendCommands", at = @At("RETURN"))
    private void afterSendCommandTree(ServerPlayer player, CallbackInfo ci) {
        CommandTestContext.stopSuggesting();
    }


    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/commands/SuggestionBox;fromFullTree(Lcom/mojang/brigadier/CommandDispatcher;)Lnet/minecraft/commands/SuggestionBox;", shift = At.Shift.BEFORE))
    private void patchAllCommands(Consumer commandRegistration, CallbackInfo ci, @Local(name = "dispatcher") CommandDispatcher<CommandSourceStack> dispatcher) {
        CommandOverride.hookCommands(dispatcher);
    }
}
