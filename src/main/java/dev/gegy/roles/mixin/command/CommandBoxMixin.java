package dev.gegy.roles.mixin.command;

import com.mojang.brigadier.tree.CommandNode;
import dev.gegy.roles.override.command.FlexiblePermissionProviderCheck;
import net.fabricmc.fabric.impl.permission.FabricPermissionCommandCheck;
import net.minecraft.commands.CommandBox;
import net.minecraft.server.permissions.PermissionSetSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Predicate;

@Mixin(CommandBox.class)
public class CommandBoxMixin {
    @Inject(method = "canNodeRun", at = @At(value = "INVOKE", target = "Ljava/lang/UnsupportedOperationException;<init>(Ljava/lang/String;)V"), cancellable = true)
    private static void handleFabricPermissionCheck(CommandNode<? extends PermissionSetSupplier> node, PermissionSetSupplier context, CallbackInfoReturnable<Boolean> cir) {
        if (node.getRequirement() instanceof FlexiblePermissionProviderCheck<?> check) {
            cir.setReturnValue(check.cast().test(context));
        }
    }

    @Inject(method = "convertNodePermissionCheck", at = @At(value = "INVOKE", target = "Ljava/lang/UnsupportedOperationException;<init>(Ljava/lang/String;)V"), cancellable = true)
    private static void convertFabricPermissionCheck(Predicate<? extends PermissionSetSupplier> original, CallbackInfoReturnable<Predicate<PermissionSetSupplier>> cir) {
        if (original instanceof FlexiblePermissionProviderCheck<?> owner) {
            cir.setReturnValue(owner.cast());
        }
    }
}
