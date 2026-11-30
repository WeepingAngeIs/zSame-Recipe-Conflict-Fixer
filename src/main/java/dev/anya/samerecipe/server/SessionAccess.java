package dev.anya.samerecipe.server;

import org.jetbrains.annotations.Nullable;

/** Implemented on the menu object only; deliberately has no serialization method. */
public interface SessionAccess {
    @Nullable MenuSession samerecipe$session();
    void samerecipe$session(@Nullable MenuSession session);
}
