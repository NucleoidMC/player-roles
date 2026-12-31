package dev.gegy.roles.override.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.serialization.Codec;
import dev.gegy.roles.PlayerRoles;
import dev.gegy.roles.api.PlayerRolesApi;
import dev.gegy.roles.api.override.RoleOverrideResult;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.Permissions;

public record CommandOverride(CommandOverrideRules rules) {
    public static final Codec<CommandOverride> CODEC = CommandOverrideRules.CODEC.xmap(
            CommandOverride::new,
            override -> override.rules
    );

    private static boolean registered;

    public static <T> void hookCommands(CommandDispatcher<T> dispatcher) {
        try {
            var hooks = CommandRequirementHooks.<T>tryCreate(createOverride());
            hooks.applyTo(dispatcher);
        } catch (ReflectiveOperationException e) {
            PlayerRoles.LOGGER.error("Failed to reflect into command requirements!", e);
        }
    }

    static <T> CommandRequirementHooks.RequirementOverride<T> createOverride() {
        return (nodes, parent) -> {
            var command = MatchableCommand.compile(nodes);

            return new FlexiblePermissionProviderCheck<>(source -> {
                if (source instanceof PermissionContextOwner owner) {
                    return switch (canUseCommand(owner, command)) {
                        case ALLOW -> true;
                        case DENY -> false;
                        case HIDDEN -> !CommandTestContext.isSuggesting();
                        default -> parent.test(source);
                    };
                }

                return parent.test(source);
            });
        };
    }

    private static RoleOverrideResult canUseCommand(PermissionContextOwner source, MatchableCommand command) {
        if (doesBypassPermissions(source.getPermissionContext())) {
            return RoleOverrideResult.PASS;
        }

        var roles = PlayerRolesApi.lookup().byPermissionContext(source);
        return roles.overrides().test(PlayerRoles.COMMANDS, m -> m.test(command));
    }

    public static boolean doesBypassPermissions(PermissionContext source) {
        return source.permissionLevel() == PermissionLevel.OWNERS;
    }

    public RoleOverrideResult test(MatchableCommand command) {
        return this.rules.test(command);
    }
}
