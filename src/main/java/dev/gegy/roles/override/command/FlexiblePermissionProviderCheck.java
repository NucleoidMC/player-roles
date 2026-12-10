package dev.gegy.roles.override.command;

import java.util.function.Predicate;

public record FlexiblePermissionProviderCheck<T>(Predicate<T> test) implements Predicate<T> {
    @SuppressWarnings("unchecked")
    public <S> FlexiblePermissionProviderCheck<S> cast() {
        return (FlexiblePermissionProviderCheck<S>) this;
    }

    @Override
    public boolean test(T t) {
        return this.test.test(t);
    }
}