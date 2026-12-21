package com.krikbuzz.ws;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** Default bus: hands frames straight to this instance's WebSocket hub. */
@Component
@ConditionalOnExpression("'${app.redis-url:}'.isEmpty()")
public class LocalBus implements MessageBus {
    private final WsHub hub;

    public LocalBus(WsHub hub) { this.hub = hub; }

    @Override
    public void publish(String matchId, String json) { hub.deliver(matchId, json); }
}
