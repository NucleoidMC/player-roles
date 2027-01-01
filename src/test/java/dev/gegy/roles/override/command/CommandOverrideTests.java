package dev.gegy.roles.override.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.gegy.roles.PlayerRoles;
import dev.gegy.roles.api.PlayerRolesApi;
import dev.gegy.roles.api.Role;
import dev.gegy.roles.api.RoleLookup;
import dev.gegy.roles.api.RoleReader;
import dev.gegy.roles.api.override.RoleOverrideReader;
import dev.gegy.roles.api.override.RoleOverrideResult;
import dev.gegy.roles.override.RoleOverrideMap;
import net.fabricmc.fabric.api.permission.v1.PermissionContext;
import net.fabricmc.fabric.api.permission.v1.PermissionContextOwner;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.fabricmc.fabric.impl.permission.FabricPermissionCommandCheck;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandBox;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.SuggestionBox;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.PermissionSetSupplier;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CommandOverrideTests {
    private static final Field REQUIREMENT_FIELD;
    private static final Method FILL_USABLE_COMMANDS_METHOD;

    static {
        try {
            REQUIREMENT_FIELD = CommandNode.class.getDeclaredField("requirement");
            REQUIREMENT_FIELD.setAccessible(true);

            FILL_USABLE_COMMANDS_METHOD = SuggestionBox.class.getDeclaredMethod(
                    "fillUsableCommands",
                    CommandNode.class,
                    CommandNode.class,
                    Object.class,
                    Map.class
            );
            FILL_USABLE_COMMANDS_METHOD.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private RoleLookup previousLookup;

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void setUp() {
        // Ensure PlayerRoles static initializer runs before we capture and override the lookup.
        assertNotNull(PlayerRoles.COMMANDS);
        this.previousLookup = PlayerRolesApi.lookup();
        CommandTestContext.stopSuggesting();
    }

    @AfterEach
    void tearDown() {
        CommandTestContext.stopSuggesting();
        PlayerRolesApi.setRoleLookup(this.previousLookup);
    }

    @Test
    void testGeyserLikeCommandRequirementInSuggestionBoxAndExecution() throws ReflectiveOperationException {
        setCommandRules(CommandOverrideRules.builder().build());

        var allowRoot = new AtomicBoolean(true);
        var allowReload = new AtomicBoolean(false);

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("geyser")
                .requires(new GeyserLikeCommandRequirement(allowRoot::get))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("reload")
                        .requires(new GeyserLikeCommandRequirement(allowReload::get))
                )
        );

        hookDispatcher(dispatcher);

        var suggestionContext = createSuggestionContext(PermissionLevel.ALL);
        var parseContext = createParseContext(PermissionLevel.ALL);
        PermissionSetSupplier noPermissionSource = () -> PermissionSet.NO_PERMISSIONS;

        // First: root allowed by Geyser, subcommand denied by Geyser
        var filtered = fillUsableCommands(dispatcher.getRoot(), suggestionContext);
        assertNotNull(filtered.getChild("geyser"), "geyser should be visible when Geyser predicate allows it");
        assertNull(filtered.getChild("geyser").getChild("reload"), "geyser reload should be hidden when Geyser predicate denies it");

        // Second: both root and subcommand allowed by Geyser
        allowReload.set(true);
        filtered = fillUsableCommands(dispatcher.getRoot(), suggestionContext);
        assertNotNull(filtered.getChild("geyser"));
        assertNotNull(filtered.getChild("geyser").getChild("reload"));

        // Third: root denied by Geyser
        allowRoot.set(false);
        filtered = fillUsableCommands(dispatcher.getRoot(), suggestionContext);
        assertNull(filtered.getChild("geyser"));

        // Verify ClientboundCommandsPacket NodeInspector.isRestricted (canNodeRun with non-PermissionContextOwner)
        var geyserNode = dispatcher.getRoot().getChild("geyser");
        var reloadNode = geyserNode.getChild("reload");
        assertTrue(canNodeRun(geyserNode, noPermissionSource));
        assertTrue(canNodeRun(reloadNode, noPermissionSource));

        // Verify ParseBox command execution context does not throw ClassCastException
        assertTrue(canUseConverted(geyserNode, parseContext));
        assertTrue(canUseConverted(reloadNode, parseContext));
    }

    @Test
    void testPlayerRolesOverridesWorkWithBothVanillaAndGeyserRequirements() throws ReflectiveOperationException {
        setCommandRules(CommandOverrideRules.builder()
                .add(matcher("gamemode creative"), RoleOverrideResult.ALLOW)
                .add(matcher("help"), RoleOverrideResult.DENY)
                .add(matcher("geyser reload"), RoleOverrideResult.ALLOW)
                .add(matcher("geyser ping"), RoleOverrideResult.HIDDEN)
                .build());

        var geyserAllowRoot = new AtomicBoolean(false);
        var geyserAllowReload = new AtomicBoolean(false);
        var geyserAllowPing = new AtomicBoolean(true);

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(Commands.literal("gamemode")
                .requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
                .then(Commands.literal("creative"))
                .then(Commands.literal("survival"))
        );
        dispatcher.register(Commands.literal("help"));
        dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("geyser")
                .requires(new GeyserLikeCommandRequirement(geyserAllowRoot::get))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("reload")
                        .requires(new GeyserLikeCommandRequirement(geyserAllowReload::get))
                )
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("ping")
                        .requires(new GeyserLikeCommandRequirement(geyserAllowPing::get))
                )
        );

        hookDispatcher(dispatcher);

        var playerSuggestion = createSuggestionContext(PermissionLevel.ALL);
        var playerParse = createParseContext(PermissionLevel.ALL);

        // Suggestions phase (Commands.sendCommands)
        CommandTestContext.startSuggesting();
        RootCommandNode<SuggestionContext> suggested;
        try {
            suggested = fillUsableCommands(dispatcher.getRoot(), playerSuggestion);
        } finally {
            CommandTestContext.stopSuggesting();
        }

        // Vanilla gamemode creative allowed by player-roles; survival denied by vanilla gamemaster check
        assertNotNull(suggested.getChild("gamemode"));
        assertNotNull(suggested.getChild("gamemode").getChild("creative"));
        assertNull(suggested.getChild("gamemode").getChild("survival"));

        // Vanilla help denied by player-roles
        assertNull(suggested.getChild("help"));

        // Geyser reload allowed by player-roles even though Geyser denies both root and reload
        assertNotNull(suggested.getChild("geyser"));
        assertNotNull(suggested.getChild("geyser").getChild("reload"));

        // Geyser ping hidden in suggestions by player-roles
        assertNull(suggested.getChild("geyser").getChild("ping"));

        // Command execution phase (ParseBox.parse, not suggesting)
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("gamemode"), playerParse));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("gamemode").getChild("creative"), playerParse));
        assertFalse(canUseConverted(dispatcher.getRoot().getChild("gamemode").getChild("survival"), playerParse));
        assertFalse(canUseConverted(dispatcher.getRoot().getChild("help"), playerParse));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("geyser"), playerParse));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("geyser").getChild("reload"), playerParse));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("geyser").getChild("ping"), playerParse));

        // Owner permission level bypasses player-roles overrides and delegates cleanly to converted parents
        var ownerSuggestion = createSuggestionContext(PermissionLevel.OWNERS);
        CommandTestContext.startSuggesting();
        RootCommandNode<SuggestionContext> ownerSuggested;
        try {
            ownerSuggested = fillUsableCommands(dispatcher.getRoot(), ownerSuggestion);
        } finally {
            CommandTestContext.stopSuggesting();
        }
        assertNotNull(ownerSuggested.getChild("help"), "owners bypass DENY override");
        assertNotNull(ownerSuggested.getChild("gamemode").getChild("survival"), "owners satisfy vanilla gamemaster check");
        assertNull(ownerSuggested.getChild("geyser"), "owners bypass ALLOW override and delegate to Geyser context check without CCE");

        // Verify isRestricted (canNodeRun with NO_PERMISSIONS)
        PermissionSetSupplier noPerms = () -> PermissionSet.NO_PERMISSIONS;
        assertFalse(canNodeRun(dispatcher.getRoot().getChild("gamemode"), noPerms), "gamemode remains restricted");
        assertTrue(canNodeRun(dispatcher.getRoot().getChild("help"), noPerms), "help remains unrestricted");
    }

    @Test
    void testRedirectedAliasWithGeyserLikeRequirement() throws ReflectiveOperationException {
        setCommandRules(CommandOverrideRules.builder()
                .add(matcher("g reload"), RoleOverrideResult.ALLOW)
                .build());

        var geyserAllowed = new AtomicBoolean(false);

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var geyserNode = dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("geyser")
                .requires(new GeyserLikeCommandRequirement(geyserAllowed::get))
                .then(LiteralArgumentBuilder.<CommandSourceStack>literal("reload")
                        .requires(new GeyserLikeCommandRequirement(geyserAllowed::get))
                )
        );
        dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("g")
                .redirect(geyserNode)
        );

        hookDispatcher(dispatcher);

        var suggestionContext = createSuggestionContext(PermissionLevel.ALL);
        var parseContext = createParseContext(PermissionLevel.ALL);
        PermissionSetSupplier noPerms = () -> PermissionSet.NO_PERMISSIONS;

        // No ClassCastException on either the alias or the redirected target
        var suggested = fillUsableCommands(dispatcher.getRoot(), suggestionContext);
        assertNotNull(suggested.getChild("g"));
        assertNotNull(suggested.getChild("geyser"));
        assertNotNull(suggested.getChild("geyser").getChild("reload"));

        assertTrue(canUseConverted(dispatcher.getRoot().getChild("g"), parseContext));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("geyser"), parseContext));
        assertTrue(canUseConverted(dispatcher.getRoot().getChild("geyser").getChild("reload"), parseContext));
        assertTrue(canNodeRun(dispatcher.getRoot().getChild("g"), noPerms));
        assertTrue(canNodeRun(dispatcher.getRoot().getChild("geyser"), noPerms));
    }

    @Test
    void testFabricPermissionPredicateWorksWithCommandOverride() throws ReflectiveOperationException {
        setCommandRules(CommandOverrideRules.builder()
                .add(matcher("fabriccmd"), RoleOverrideResult.ALLOW)
                .build());

        Predicate<CommandSourceStack> fabricCheck = PermissionPredicates.require(
                Identifier.fromNamespaceAndPath("test", "cmd"),
                PermissionLevel.GAMEMASTERS
        );
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("fabriccmd")
                .requires(fabricCheck)
        );

        hookDispatcher(dispatcher);

        var playerSuggestion = createSuggestionContext(PermissionLevel.ALL);
        var suggested = fillUsableCommands(dispatcher.getRoot(), playerSuggestion);
        assertNotNull(suggested.getChild("fabriccmd"));

        // Non-PermissionContextOwner fallback still marks gamemaster command as restricted
        assertFalse(canNodeRun(dispatcher.getRoot().getChild("fabriccmd"), () -> PermissionSet.NO_PERMISSIONS));
    }

    @Test
    void testUnconvertibleRequirementIsNotMaskedByFlexibleCheck() throws ReflectiveOperationException {
        setCommandRules(CommandOverrideRules.builder().build());

        Predicate<CommandSourceStack> unconvertible = CommandSourceStack::isPlayer;
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var brokenNode = dispatcher.register(LiteralArgumentBuilder.<CommandSourceStack>literal("broken")
                .requires(unconvertible)
        );
        var safeNode = dispatcher.register(Commands.literal("safe"));

        hookDispatcher(dispatcher);

        // Broken node keeps its original unconvertible predicate instead of being masked in FlexiblePermissionProviderCheck
        assertSame(unconvertible, brokenNode.getRequirement());
        assertThrows(UnsupportedOperationException.class, () -> convertRequirement(brokenNode.getRequirement()));

        // Safe node is still hooked normally
        assertEquals(FlexiblePermissionProviderCheck.class, safeNode.getRequirement().getClass());
        var suggested = fillUsableCommands(dispatcher.getRoot(), createSuggestionContext(PermissionLevel.ALL));
        assertNotNull(suggested.getChild("safe"));
    }

    private static void hookDispatcher(CommandDispatcher<CommandSourceStack> dispatcher) throws ReflectiveOperationException {
        var hooks = CommandRequirementHooks.<CommandSourceStack>create(
                CommandOverride.createOverride(),
                CommandOverrideTests::convertRequirement,
                CommandOverrideTests::setRequirement
        );
        hooks.applyTo(dispatcher);
    }

    @SuppressWarnings("unchecked")
    private static <T> Predicate<T> convertRequirement(Predicate<T> original) {
        if (original instanceof GeyserLikeCommandRequirement requirement) {
            return (Predicate<T>) requirement.forContext();
        } else if (original instanceof GeyserLikeContextCheck<?> check) {
            return (Predicate<T>) check;
        } else if (original instanceof FabricPermissionCommandCheck<?> check) {
            return check.cast();
        } else if (original instanceof FlexiblePermissionProviderCheck<?> check) {
            return check.cast();
        }

        return (Predicate<T>) CommandBoxAccess.convert((Predicate<? extends PermissionSetSupplier>) original);
    }

    @SuppressWarnings("unchecked")
    private static boolean canNodeRun(CommandNode<? extends PermissionSetSupplier> node, PermissionSetSupplier context) {
        var requirement = node.getRequirement();
        if (requirement instanceof GeyserLikeContextCheck<?> check) {
            return ((GeyserLikeContextCheck<PermissionSetSupplier>) check).test(context);
        } else if (requirement instanceof FabricPermissionCommandCheck<?> check) {
            return check.cast().test(context);
        } else if (requirement instanceof FlexiblePermissionProviderCheck<?> check) {
            return check.cast().test(context);
        }
        return CommandBoxAccess.canRun(node, context);
    }

    @SuppressWarnings("unchecked")
    private static boolean canUseConverted(CommandNode<CommandSourceStack> node, PermissionSetSupplier context) {
        Predicate<PermissionSetSupplier> converted = (Predicate<PermissionSetSupplier>) (Predicate<?>) convertRequirement(node.getRequirement());
        return converted.test(context);
    }

    @SuppressWarnings("unchecked")
    private static RootCommandNode<SuggestionContext> fillUsableCommands(
            RootCommandNode<CommandSourceStack> sourceRoot,
            SuggestionContext context
    ) throws ReflectiveOperationException {
        // Mirror SuggestionBox.fromFullTree converting node requirements before fillUsableCommands
        var convertedRoot = cloneForSuggestions(sourceRoot);
        var filteredRoot = new RootCommandNode<SuggestionContext>();
        var map = new HashMap<CommandNode<SuggestionContext>, CommandNode<SuggestionContext>>();
        map.put(convertedRoot, filteredRoot);

        try {
            FILL_USABLE_COMMANDS_METHOD.invoke(null, convertedRoot, filteredRoot, context, map);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw e;
        }
        return filteredRoot;
    }

    private static RootCommandNode<SuggestionContext> cloneForSuggestions(RootCommandNode<CommandSourceStack> sourceRoot) {
        var cloned = new java.util.IdentityHashMap<CommandNode<CommandSourceStack>, CommandNode<SuggestionContext>>();
        var root = new RootCommandNode<SuggestionContext>();
        for (var child : sourceRoot.getChildren()) {
            if (isConvertible(child.getRequirement())) {
                root.addChild(cloneNode(child, cloned));
            }
        }
        return root;
    }

    @SuppressWarnings("unchecked")
    private static CommandNode<SuggestionContext> cloneNode(
            CommandNode<CommandSourceStack> node,
            Map<CommandNode<CommandSourceStack>, CommandNode<SuggestionContext>> cloned
    ) {
        var existing = cloned.get(node);
        if (existing != null) {
            return existing;
        }
        var builder = LiteralArgumentBuilder.<SuggestionContext>literal(node.getName());
        builder.requires((Predicate<SuggestionContext>) (Predicate<?>) convertRequirement(node.getRequirement()));
        if (node.getRedirect() != null) {
            builder.redirect(cloneNode(node.getRedirect(), cloned));
        }
        for (var child : node.getChildren()) {
            builder.then(cloneNode(child, cloned));
        }
        var built = builder.build();
        cloned.put(node, built);
        return built;
    }

    private static boolean isConvertible(Predicate<CommandSourceStack> predicate) {
        try {
            convertRequirement(predicate);
            return true;
        } catch (UnsupportedOperationException e) {
            return false;
        }
    }

    private static <S> void setRequirement(CommandNode<S> node, Predicate<S> requirement) {
        try {
            REQUIREMENT_FIELD.set(node, requirement);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    private static void setCommandRules(CommandOverrideRules rules) {
        var overrideMap = new RoleOverrideMap();
        overrideMap.add(PlayerRoles.COMMANDS, new CommandOverride(rules));
        var reader = new RoleReader() {
            @Override
            public @NotNull Iterator<Role> iterator() {
                return Collections.emptyIterator();
            }

            @Override
            public boolean has(Role role) {
                return false;
            }

            @Override
            public RoleOverrideReader overrides() {
                return overrideMap;
            }
        };

        PlayerRolesApi.setRoleLookup(new RoleLookup() {
            @Override
            public @NotNull RoleReader byEntity(Entity entity) {
                return reader;
            }

            @Override
            public @NotNull RoleReader bySource(CommandSourceStack source) {
                return reader;
            }

            @Override
            public @NotNull RoleReader byPermissionContext(PermissionContext context) {
                return reader;
            }
        });
    }

    private static SuggestionContext createSuggestionContext(PermissionLevel level) {
        var permissionSet = LevelBasedPermissionSet.forLevel(level);
        var permissionContext = PermissionContext.create(UUID.randomUUID(), PermissionContext.Type.PLAYER, level);
        return (SuggestionContext) Proxy.newProxyInstance(
                CommandOverrideTests.class.getClassLoader(),
                new Class<?>[] { SuggestionContext.class, PermissionContextOwner.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "permissions" -> permissionSet;
                    case "getPermissionContext" -> permissionContext;
                    case "toString" -> "TestSuggestionContext(" + level + ")";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                }
        );
    }

    private static ParseContext createParseContext(PermissionLevel level) {
        var permissionSet = LevelBasedPermissionSet.forLevel(level);
        var permissionContext = PermissionContext.create(UUID.randomUUID(), PermissionContext.Type.PLAYER, level);
        return (ParseContext) Proxy.newProxyInstance(
                CommandOverrideTests.class.getClassLoader(),
                new Class<?>[] { ParseContext.class, PermissionContextOwner.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "permissions" -> permissionSet;
                    case "getPermissionContext" -> permissionContext;
                    case "toString" -> "TestParseContext(" + level + ")";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                }
        );
    }

    private static Pattern[] matcher(String pattern) {
        var parts = pattern.split(" ");
        var result = new Pattern[parts.length];
        for (int i = 0; i < parts.length; i++) {
            result[i] = Pattern.compile(parts[i]);
        }
        return result;
    }

    /**
     * Mirrors Geyser's org.geysermc.mcm.CommandRequirement: a Predicate&lt;CommandSourceStack&gt;
     * whose synthetic bridge method casts its argument to CommandSourceStack, paired with a
     * CommandBox.convertNodePermissionCheck conversion to a PermissionSetSupplier-safe check.
     */
    private record GeyserLikeCommandRequirement(java.util.function.BooleanSupplier allowed) implements Predicate<CommandSourceStack> {
        @Override
        public boolean test(CommandSourceStack source) {
            return this.allowed.getAsBoolean();
        }

        <T extends PermissionSetSupplier> GeyserLikeContextCheck<T> forContext() {
            return new GeyserLikeContextCheck<>(this.allowed);
        }
    }

    /**
     * Mirrors Geyser's org.geysermc.mcm.CommandRequirement$ContextCheck.
     */
    private record GeyserLikeContextCheck<T extends PermissionSetSupplier>(java.util.function.BooleanSupplier allowed) implements Predicate<T> {
        @Override
        public boolean test(T context) {
            if (context instanceof SuggestionContext) {
                return this.allowed.getAsBoolean();
            }
            return true;
        }
    }

    /**
     * Subclass of CommandBox to invoke its protected static methods directly in tests.
     */
    private static final class CommandBoxAccess extends CommandBox<ParseContext> {
        private CommandBoxAccess() {
            super(new CommandDispatcher<>());
        }

        static <T extends PermissionSetSupplier> Predicate<T> convert(Predicate<? extends PermissionSetSupplier> original) {
            return CommandBox.convertNodePermissionCheck(original);
        }

        static boolean canRun(CommandNode<? extends PermissionSetSupplier> node, PermissionSetSupplier context) {
            return CommandBox.canNodeRun(node, context);
        }
    }
}
