package com.krikbuzz.ws;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * G1: every instance publishes to Redis and every instance (including the publisher) delivers what it
 * receives to its local sockets. Channel = krikbuzz:match:{matchId}. Pub/Sub is at-most-once, so the hub
 * also gap-fills from the database if a client ever sees a hole in seq.
 */
@Component
@ConditionalOnExpression("!'${app.redis-url:}'.isEmpty()")
public class RedisBus implements MessageBus {
    private static final Logger log = LoggerFactory.getLogger(RedisBus.class);
    private static final String PREFIX = "krikbuzz:match:";
    private final StringRedisTemplate redis;

    public RedisBus(StringRedisTemplate redis, RedisConnectionFactory cf, WsHub hub) {
        this.redis = redis;
        RedisMessageListenerContainer c = new RedisMessageListenerContainer();
        c.setConnectionFactory(cf);
        c.addMessageListener((Message m, byte[] pattern) -> {
            String channel = new String(m.getChannel());
            hub.deliver(channel.substring(PREFIX.length()), new String(m.getBody()));
        }, new PatternTopic(PREFIX + "*"));
        c.afterPropertiesSet();
        c.start();
        log.info("Redis pub/sub bus enabled");
    }

    @Override
    public void publish(String matchId, String json) { redis.convertAndSend(PREFIX + matchId, json); }
}
