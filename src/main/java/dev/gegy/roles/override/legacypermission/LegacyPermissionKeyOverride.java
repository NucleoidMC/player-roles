package dev.gegy.roles.override.legacypermission;

import com.mojang.serialization.Codec;
import dev.gegy.roles.PlayerRoles;
import dev.gegy.roles.api.PlayerRolesApi;
import dev.gegy.roles.api.override.RoleOverrideType;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionEvents;
import net.fabricmc.fabric.api.permission.v1.PermissionNode;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

@Deprecated
public record LegacyPermissionKeyOverride(LegacyPermissionKeyRules rules) {
    public static final Codec<LegacyPermissionKeyOverride> CODEC = LegacyPermissionKeyRules.CODEC.xmap(LegacyPermissionKeyOverride::new, override -> override.rules);

    public static void register() {
        var override = RoleOverrideType.register(PlayerRoles.identifier("permission_keys"), LegacyPermissionKeyOverride.CODEC)
                .withChangeListener(player -> {
                    var server = player.level().getServer();
                    server.getCommands().sendCommands(player);
                }).markAsDeprecated("Please migrate to the 'permissions' instead!");

        registerFabricPermissionApiCompatibility(override);
    }

    private static void registerFabricPermissionApiCompatibility(RoleOverrideType<LegacyPermissionKeyOverride> override) {
        PermissionEvents.ON_REQUEST.register(new PermissionEvents.OnRequest() {
            @Override
            public @Nullable <T> T handlePermissionRequest(@NonNull PermissionContext context, @NonNull PermissionNode<T> node) {
                if (node.codec() != Codec.BOOL) {
                    return null;
                }

                var roles = PlayerRolesApi.lookup().byPermissionContext(context);
                var result = roles.overrides().test(override, permissions -> permissions.rules.test(node.key()));

                return node.cast(switch (result) {
                    case ALLOW -> Boolean.TRUE;
                    case DENY -> Boolean.FALSE;
                    default -> null;
                });
            }
        });
    }
}
