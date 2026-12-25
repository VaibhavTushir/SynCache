package org.vaibhav.syncache.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.vaibhav.syncache.config.SynCacheProperties;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class TelemetryLogger {

    private static final Logger log = LoggerFactory.getLogger(TelemetryLogger.class);
    private static final String HEADER =
            "timestamp,session_id,route_taken,max_cosine_sim,router_score," +
                    "history_ms,rewrite_ms,embed_ms,search_ms,route_ms,synth_ms,oracle_ms,total_ms," +
                    "raw_prompt,standalone_query";

    private final ReentrantLock fileLock = new ReentrantLock();
    private final SynCacheProperties properties;

    public TelemetryLogger(SynCacheProperties properties) {
        this.properties = properties;
    }

    public void record(
            String sessionId,
            String rawPrompt,
            String standaloneQuery,
            String routeTaken,
            double maxCosineSimilarity,
            int routerScore,
            Map<String, Long> stepMs,
            long totalMs
    ) {
        if (!properties.getTelemetry().isEnabled()) {
            return;
        }
        Path csvPath = Path.of(properties.getTelemetry().getCsvPath());
        fileLock.lock();
        try {
            if (csvPath.getParent() != null) {
                Files.createDirectories(csvPath.getParent());
            }
            boolean needsHeader = !Files.exists(csvPath) || Files.size(csvPath) == 0;
            try (BufferedWriter writer = Files.newBufferedWriter(
                    csvPath,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            )) {
                if (needsHeader) {
                    writer.write(HEADER);
                    writer.newLine();
                }

                String row = String.join(",",
                        csvEscape(Instant.now().toString()),
                        csvEscape(sessionId),
                        csvEscape(routeTaken),
                        String.format(Locale.US, "%.4f", maxCosineSimilarity),
                        String.valueOf(routerScore),
                        String.valueOf(stepMs.getOrDefault("history", 0L)),
                        String.valueOf(stepMs.getOrDefault("rewrite", 0L)),
                        String.valueOf(stepMs.getOrDefault("embed", 0L)),
                        String.valueOf(stepMs.getOrDefault("search", 0L)),
                        String.valueOf(stepMs.getOrDefault("route", 0L)),
                        String.valueOf(stepMs.getOrDefault("synth", 0L)),
                        String.valueOf(stepMs.getOrDefault("oracle", 0L)),
                        String.valueOf(totalMs),
                        csvEscape(rawPrompt),
                        csvEscape(standaloneQuery)
                );
                writer.write(row);
                writer.newLine();
            }
        } catch (IOException e) {
            log.error("[TELEMETRY] Failed to write telemetry CSV: {}", e.getMessage(), e);
        } finally {
            fileLock.unlock();
        }
    }

    private String csvEscape(String val) {
        if (val == null) return "\"\"";
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }
}