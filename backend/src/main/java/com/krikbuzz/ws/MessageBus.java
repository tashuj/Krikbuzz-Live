package com.krikbuzz.ws;

/** Fan-out transport between instances. In-memory for one node, Redis Pub/Sub for many. */
public interface MessageBus {
    void publish(String matchId, String json);
}
