package dev.gegy.roles.mixin.command;

import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.function.Predicate;

@org.spongepowered.asm.mixin.Mixin(net.minecraft.commands.CommandBox.class)
public interface CommandBoxAccessor {
    @Invoker
    static <T> Predicate<T> callConvertNodePermissionCheck(Predicate<T> original) {
        throw new UnsupportedOperationException();
    }
}
