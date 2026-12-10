package dev.gegy.roles.api;

import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.NotNull;

public interface RoleLookup {
    RoleLookup EMPTY = new RoleLookup() {
        @Override
        @NotNull
        public RoleReader byEntity(Entity entity) {
            return RoleReader.EMPTY;
        }

        @Override
        @NotNull
        public RoleReader bySource(CommandSourceStack source) {
            return RoleReader.EMPTY;
        }

        @Override
        public @NotNull RoleReader byPermissionContext(PermissionContext context) {
            return RoleReader.EMPTY;
        }
    };

    @NotNull
    default RoleReader byPlayer(Player player) {
        return this.byEntity(player);
    }

    @NotNull
    RoleReader byEntity(Entity entity);

    @NotNull
    RoleReader bySource(CommandSourceStack source);

    @NotNull
    RoleReader byPermissionContext(PermissionContext context);

    @NotNull
    default RoleReader byPermissionContext(PermissionContextOwner context) {
        return byPermissionContext(context.getPermissionContext());
    }
}
