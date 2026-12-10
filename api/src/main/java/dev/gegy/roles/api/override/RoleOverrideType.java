package dev.gegy.roles.api.override;

import com.mojang.serialization.Codec;
import dev.gegy.roles.api.PlayerRolesApi;
import dev.gegy.roles.api.util.TinyRegistry;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

public final class RoleOverrideType<T> {
    public static final TinyRegistry<RoleOverrideType<?>> REGISTRY = TinyRegistry.create(PlayerRolesApi.ID);

    private final Identifier id;
    private final Codec<T> codec;
    private RoleChangeListener changeListener;
    @Nullable
    private String deprecation;

    private RoleOverrideType(Identifier id, Codec<T> codec) {
        this.id = id;
        this.codec = codec;
    }

    public static <T> RoleOverrideType<T> register(Identifier id, Codec<T> codec) {
        var type = new RoleOverrideType<>(id, codec);
        REGISTRY.register(id, type);
        return type;
    }

    public RoleOverrideType<T> withChangeListener(RoleChangeListener listener) {
        this.changeListener = listener;
        return this;
    }

    public RoleOverrideType<T> markAsDeprecated(String deprecation) {
        this.deprecation = deprecation;
        return this;
    }

    public Identifier getId() {
        return this.id;
    }


    @Nullable
    public String getDeprecationWarning() {
        return this.deprecation;
    }

    public Codec<T> getCodec() {
        return this.codec;
    }

    public void notifyChange(ServerPlayer player) {
        if (this.changeListener != null) {
            this.changeListener.onRoleChange(player);
        }
    }

    @Nullable
    public static RoleOverrideType<?> byId(Identifier id) {
        return REGISTRY.get(id);
    }

    @Override
    public String toString() {
        return "RoleOverrideType(" + this.id + ")";
    }
}
