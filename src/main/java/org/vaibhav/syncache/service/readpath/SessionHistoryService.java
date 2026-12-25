package org.vaibhav.syncache.service.readpath;

import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.SynCacheProperties;
import org.vaibhav.syncache.model.ChatTurn;
import redis.clients.jedis.JedisPooled;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

@Service
public class SessionHistoryService {

    private static final String HISTORY_PREFIX = "session:history:";

    private final JedisPooled jedis;
    private final JsonMapper jsonMapper;
    private final SynCacheProperties properties;

    public SessionHistoryService(JedisPooled jedis, JsonMapper jsonMapper, SynCacheProperties properties) {
        this.jedis = jedis;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    // Non-destructive sliding window for LLM prompts (Rewriter, Router, Synthesizer, Oracle)
    public List<String> getRecentContext(String sessionId) {
        return getRecentTurns(sessionId, properties.getHistory().getWindowSize()).stream()
                .map(ChatTurn::toPromptLine)
                .toList();
    }

    public List<ChatTurn> getRecentTurns(String sessionId, int windowSize) {
        if (sessionId == null || sessionId.isBlank()) {
            return List.of();
        }
        List<String> raw = jedis.lrange(HISTORY_PREFIX + sessionId, -windowSize, -1);
        return deserialize(raw);
    }

    // Full persistent history for later lookups, UI replay, or CoQA debugging
    public List<ChatTurn> getFullHistory(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return List.of();
        }
        List<String> raw = jedis.lrange(HISTORY_PREFIX + sessionId, 0, -1);
        return deserialize(raw);
    }

    public void appendTurn(String sessionId, ChatTurn turn) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        String json = jsonMapper.writeValueAsString(turn);
        jedis.rpush(HISTORY_PREFIX + sessionId, json);
    }

    private List<ChatTurn> deserialize(List<String> rawEntries) {
        if (rawEntries == null || rawEntries.isEmpty()) {
            return List.of();
        }
        return rawEntries.stream()
                .map(json -> jsonMapper.readValue(json, ChatTurn.class))
                .toList();
    }
}