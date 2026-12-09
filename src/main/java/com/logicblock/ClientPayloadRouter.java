package com.logicblock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * A side safe way to run a client only payload handler.
 *
 * Registering a payload is common code, because the dedicated server has to know the type exists in
 * order to send it. But the handler itself opens screens, and naming a client class from a common
 * lambda makes the server load that class during registration and abort mod loading outright. So the
 * handler here only mentions this class, and the real work is looked up at runtime from a table the
 * client fills in during its own setup.
 */
public final class ClientPayloadRouter {
    private static final Map<Class<?>, BiConsumer<Object, IPayloadContext>> HANDLERS =
            new ConcurrentHashMap<>();

    private ClientPayloadRouter() {
    }

    /** Called from client setup only, which is what keeps the lambda's classes off the server. */
    public static <T> void bind(Class<T> type, BiConsumer<T, IPayloadContext> handler) {
        HANDLERS.put(type, (payload, context) -> handler.accept(type.cast(payload), context));
    }

    /** Runs the bound handler on the game thread, if this side has one. */
    public static void route(Object payload, IPayloadContext context) {
        BiConsumer<Object, IPayloadContext> handler = HANDLERS.get(payload.getClass());
        if (handler == null) {
            return;
        }
        context.enqueueWork(() -> handler.accept(payload, context));
    }

    /** Test hook: how many client handlers are registered right now. */
    public static int boundCount() {
        return HANDLERS.size();
    }
}
