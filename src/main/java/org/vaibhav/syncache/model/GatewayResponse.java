package org.vaibhav.syncache.model;

public record GatewayResponse(
        String answer,
        String routeTaken,      // "EXACT_HIT", "EDGE_SYNTH", "ORACLE_MISS", "ORACLE_FAILOVER"
        int routerScore,        // 1-9 (or -1 if router was bypassed)
        long embedMs,
        long redisMs,
        long routeMs,
        long synthMs,
        long totalMs
) {}