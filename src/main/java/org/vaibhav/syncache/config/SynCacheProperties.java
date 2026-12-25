package org.vaibhav.syncache.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "syncache")
public class SynCacheProperties {

    private Search search = new Search();
    private Routing routing = new Routing();
    private History history = new History();
    private Librarian librarian = new Librarian();
    private Cache cache = new Cache();
    private Telemetry telemetry = new Telemetry();

    public Search getSearch() {
        return search;
    }

    public void setSearch(Search search) {
        this.search = search;
    }

    public Routing getRouting() {
        return routing;
    }

    public void setRouting(Routing routing) {
        this.routing = routing;
    }

    public History getHistory() {
        return history;
    }

    public void setHistory(History history) {
        this.history = history;
    }

    public Librarian getLibrarian() {
        return librarian;
    }

    public void setLibrarian(Librarian librarian) {
        this.librarian = librarian;
    }

    public Cache getCache() {
        return cache;
    }

    public void setCache(Cache cache) {
        this.cache = cache;
    }

    public Telemetry getTelemetry() {
        return telemetry;
    }

    public void setTelemetry(Telemetry telemetry) {
        this.telemetry = telemetry;
    }

    public static class Search {
        private int topK = 4;
        private int candidatePool = 10;
        private int rrfK = 60;

        public int getTopK() {
            return topK;
        }

        public void setTopK(int topK) {
            this.topK = topK;
        }

        public int getCandidatePool() {
            return candidatePool;
        }

        public void setCandidatePool(int candidatePool) {
            this.candidatePool = candidatePool;
        }

        public int getRrfK() {
            return rrfK;
        }

        public void setRrfK(int rrfK) {
            this.rrfK = rrfK;
        }
    }

    public static class Routing {
        private double directHitThreshold = 0.96;
        private double nearMissThreshold = 0.75;
        private int sufficiencyPassScore = 8;
        private int maxTokens = 1;

        public double getDirectHitThreshold() {
            return directHitThreshold;
        }

        public void setDirectHitThreshold(double directHitThreshold) {
            this.directHitThreshold = directHitThreshold;
        }

        public double getNearMissThreshold() {
            return nearMissThreshold;
        }

        public void setNearMissThreshold(double nearMissThreshold) {
            this.nearMissThreshold = nearMissThreshold;
        }

        public int getSufficiencyPassScore() {
            return sufficiencyPassScore;
        }

        public void setSufficiencyPassScore(int sufficiencyPassScore) {
            this.sufficiencyPassScore = sufficiencyPassScore;
        }

        public int getMaxTokens() {
            return maxTokens;
        }

        public void setMaxTokens(int maxTokens) {
            this.maxTokens = maxTokens;
        }
    }

    public static class History {
        private int windowSize = 3;

        public int getWindowSize() {
            return windowSize;
        }

        public void setWindowSize(int windowSize) {
            this.windowSize = windowSize;
        }
    }

    public static class Librarian {
        private double exactDedupThreshold = 0.98;
        private double mergeThreshold = 0.95;

        public double getExactDedupThreshold() {
            return exactDedupThreshold;
        }

        public void setExactDedupThreshold(double exactDedupThreshold) {
            this.exactDedupThreshold = exactDedupThreshold;
        }

        public double getMergeThreshold() {
            return mergeThreshold;
        }

        public void setMergeThreshold(double mergeThreshold) {
            this.mergeThreshold = mergeThreshold;
        }
    }

    public static class Cache {
        private long maxEntries = 10000;

        public long getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(long maxEntries) {
            this.maxEntries = maxEntries;
        }
    }

    public static class Telemetry {
        private String csvPath = "benchmarks/syncache_telemetry.csv";
        private boolean enabled = true;

        public String getCsvPath() {
            return csvPath;
        }

        public void setCsvPath(String csvPath) {
            this.csvPath = csvPath;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
