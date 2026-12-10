package dev.gegy.roles.mixin.command;

import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.function.Predicate;

@org.spongepowered.asm.mixin.Mixin(com.mojang.brigadier.tree.CommandNode.class)
public interface CommandNodeAccessor<T> {
    @Mutable
    @Accessor("requirement")
    void playerRoles$setRequirement(Predicate<T> requirement);
}
