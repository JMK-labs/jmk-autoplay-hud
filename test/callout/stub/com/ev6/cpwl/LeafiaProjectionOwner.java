package com.ev6.cpwl;


public final class LeafiaProjectionOwner {
    public static Object token;

    private LeafiaProjectionOwner() { }

    public static Object queueToken() { return token; }
}
