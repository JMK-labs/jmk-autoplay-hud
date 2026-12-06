package com.ev6.cpwl;

/** the queue token of the real owner class (a static read there too) */
public final class LeafiaProjectionOwner {
    public static Object token;

    private LeafiaProjectionOwner() { }

    public static Object queueToken() { return token; }
}
