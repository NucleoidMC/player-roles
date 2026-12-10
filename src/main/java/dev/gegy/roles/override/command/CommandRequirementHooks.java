package dev.gegy.roles.override.command;

import com.google.common.collect.HashMultimap;
import com.google.common.collect.Multimap;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import dev.gegy.roles.PlayerRoles;
import dev.gegy.roles.mixin.command.CommandBoxAccessor;
import dev.gegy.roles.mixin.command.CommandNodeAccessor;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class CommandRequirementHooks<S> {
    private static final int MAX_CHAIN_LENGTH = 16;

    private final RequirementOverride<S> override;

    private CommandRequirementHooks(RequirementOverride<S> override) {
        this.override = override;
    }

    public static <S> CommandRequirementHooks<S> tryCreate(RequirementOverride<S> override) throws ReflectiveOperationException {
        return new CommandRequirementHooks<>(override);
    }

    @SuppressWarnings("unchecked")
    public void applyTo(CommandDispatcher<S> dispatcher) throws ReflectiveOperationException {
        var nodes = dispatcher.getRoot().getChildren();

        Multimap<CommandNode<S>, Predicate<S>> overrides = HashMultimap.create();
        BiConsumer<CommandNode<S>, Predicate<S>> override = overrides::put;

        for (var node : nodes) {
            this.collectRecursive(new CommandNode[] { node }, override);
        }

        for (var node : overrides.keySet()) {
            var requirements = overrides.get(node);
            var requirement = this.anyRequirement(requirements.toArray(new Predicate[0]));
            ((CommandNodeAccessor<?>) node).playerRoles$setRequirement(requirement);
        }
    }

    private void collectRecursive(CommandNode<S>[] nodes, BiConsumer<CommandNode<S>, Predicate<S>> override) {
        if (nodes.length >= MAX_CHAIN_LENGTH) {
            var chain = new StringBuilder();
            for (var node : nodes) {
                chain.append(node.getName()).append(" ");
            }

            PlayerRoles.LOGGER.warn("Aborting hooking long command chain with {} nodes: {}", MAX_CHAIN_LENGTH, chain.toString());

            return;
        }

        var tail = nodes[nodes.length - 1];
        var children = tail.getChildren();

        var requirement = this.createRequirementFor(nodes);
        override.accept(tail, requirement);

        var redirect = tail.getRedirect();
        if (redirect != null && children.isEmpty() && this.canRedirectTo(nodes, redirect)) {
            var redirectNodes = Arrays.copyOf(nodes, nodes.length);
            redirectNodes[redirectNodes.length - 1] = redirect;

            var redirectRequirement = this.createRequirementFor(redirectNodes);

            // set our override on the redirect, and set the redirect override on us
            override.accept(tail, redirectRequirement);
            override.accept(redirect, requirement);

            // from here, we instead process from the redirect
            children = redirect.getChildren();
        }

        for (var child : children) {
            if (this.isChildRecursive(nodes, child)) {
                continue;
            }

            var childNodes = Arrays.copyOf(nodes, nodes.length + 1);
            childNodes[childNodes.length - 1] = child;
            this.collectRecursive(childNodes, override);
        }
    }

    private boolean canRedirectTo(CommandNode<S>[] nodes, CommandNode<S> node) {
        // we don't want to redirect back to every other command
        if (node instanceof RootCommandNode) {
            return false;
        }

        // we don't want to redirect back to ourself
        return !this.isChildRecursive(nodes, node);
    }

    private boolean isChildRecursive(CommandNode<S>[] nodes, CommandNode<S> child) {
        for (var node : nodes) {
            if (node == child) {
                return true;
            }
        }
        return false;
    }

    private Predicate<S> createRequirementFor(CommandNode<S>[] nodes) {
        var chainRequirements = this.requirementForChain(nodes);
        return this.override.apply(nodes, chainRequirements);
    }

    @SuppressWarnings("unchecked")
    private Predicate<S> requirementForChain(CommandNode<S>[] nodes) {
        var requirementTree = new Predicate[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            var node = nodes[i];
            requirementTree[i] = node.getRequirement();
        }

        return this.allRequirements(requirementTree);
    }

    private Predicate<S> anyRequirement(Predicate<S>[] requirements) {
        if (requirements.length == 0) {
            return new FlexiblePermissionProviderCheck<>(_ -> false);
        } else if (requirements.length == 1) {
            try {
                CommandBoxAccessor.callConvertNodePermissionCheck(requirements[0]);
                return requirements[0];
            } catch (Throwable _) {
                return new FlexiblePermissionProviderCheck<>(requirements[0]);
            }
        }

        return new FlexiblePermissionProviderCheck<>(s -> {
            for (var requirement : requirements) {
                if (requirement.test(s)) {
                    return true;
                }
            }
            return false;
        });
    }

    private Predicate<S> allRequirements(Predicate<S>[] requirements) {
        if (requirements.length == 0) {
            return new FlexiblePermissionProviderCheck<>(_ -> true);
        } else if (requirements.length == 1) {
            try {
                CommandBoxAccessor.callConvertNodePermissionCheck(requirements[0]);
                return requirements[0];
            } catch (Throwable _) {
                return new FlexiblePermissionProviderCheck<>(requirements[0]);
            }
        }

        return new FlexiblePermissionProviderCheck<>(s -> {
            for (var requirement : requirements) {
                if (!requirement.test(s)) {
                    return false;
                }
            }
            return true;
        });
    }

    public interface RequirementOverride<S> {
        Predicate<S> apply(CommandNode<S>[] nodes, Predicate<S> parent);
    }
}
