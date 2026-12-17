# SynCache

**An Adaptive Generative Caching & LLM Cascading Gateway**

SynCache sits in front of commercial cloud LLMs (Google Gemini) to reduce API costs and tail latency. It combines a shared Redis Stack atomic proposition cache, hybrid retrieval (HNSW dense vectors + BM25 sparse search fused via Reciprocal Rank Fusion), and a local edge LLM (Ollama `qwen2.5:3b-instruct`) to resolve exact hits, multi-turn follow-ups, and multi-hop queries locally whenever cached knowledge is sufficient.

---

## Prerequisites & API Key Setup

> **Important:** Before running SynCache, create a `.env` file from `.example.env` and add your Google Gemini API key:
>
> ```bash
> cp .example.env .env
> ```
>
> Edit `.env` so it matches the format in [`.example.env`](.example.env):
> ```env
> GEMINI_API_KEY="your gemini api key"
> ```

### Requirements
- **Java 21**
- **Docker & Docker Compose** (NVIDIA GPU recommended for local Ollama inference; configured in [`docker-compose.yml`](docker-compose.yml))
- **Google Gemini API Key**

---

## How It Works

### Synchronous Read Path (`SynCacheOrchestrator`)
1. **Sliding-Window Session History** (`SessionHistoryService`): Fetches the last 3 conversation turns from Redis (`session:history:<sessionId>`).
2. **De-Anaphorization** (`AnaphoraRewriterService`): A 0 ms regex gatekeeper checks for pronouns/demonstratives. Only when needed does the local edge model (`qwen2.5:3b-instruct`, `temp=0.1`) rewrite the prompt into a standalone search query.
3. **Embedding & Hybrid Search** (`OllamaEmbeddingClient`, `HybridSearchService`): Embeds the standalone query using `nomic-embed-text` (768-dim) and runs HNSW KNN-10 + BM25 OR-search against Redis Stack, fused via Reciprocal Rank Fusion (`k=60`, `TOP_K=4`).
4. **3-Tier Routing Cascade**:
   - **`EXACT_HIT`** (`maxCosineSim > 0.96`): Directly serves the cached response (0 LLM calls).
   - **Ambiguous / Multi-Fact Zone** (`0.75 <= maxCosineSim <= 0.96`): Runs the 1-token `SemanticEntropyRouter` (`temp=0.0`, `num_predict=1`) to score factual sufficiency from `1–9`:
     - **Score `>= 8` → `EDGE_SYNTH`**: Local `EdgeSynthesizerService` stitches the retrieved propositions into a tailored answer.
     - **Score `< 8` → `ORACLE_FAILOVER`**: Escalates safely to the cloud Gemini Oracle.
   - **`ORACLE_MISS`** (`maxCosineSim < 0.75`): Routes directly to the cloud Gemini Oracle.

### Asynchronous Write Path (`AsyncLibrarianWorker`)
- On any Oracle route (`ORACLE_MISS` or `ORACLE_FAILOVER`), the standalone query and Oracle answer are pushed to Redis (`queue:librarian`).
- A Java 21 Virtual Thread worker consumes tasks asynchronously, distills the response into **1–4 self-contained atomic JSON propositions**, and applies **3-tier semantic deduplication**:
  - `cos >= 0.98`: Skips insertion and increments `lfu_count`.
  - `0.95 <= cos < 0.98`: Merges new factual details into the existing entry via the Librarian LLM and increments `lfu_count`.
  - `cos < 0.95`: Inserts a new `cache:*` JSON document into Redis Stack.

---

## Tech Stack & Models

| Component | Technology / Model |
| :--- | :--- |
| **Gateway Runtime** | Java 21, Spring Boot 4.1.2 |
| **Storage & Hybrid Search** | Redis Stack (RediSearch HNSW + BM25, RedisJSON, Lists/Queues) via Jedis 5.1.0 |
| **Local Edge LLM** | Ollama — `qwen2.5:3b-instruct` (Rewriter, Evaluator, Synthesizer, Librarian) |
| **Local Embedder** | Ollama — `nomic-embed-text` (768-dim) |
| **Cloud Oracle** | Google Gemini — `gemini-3.5-flash-lite` (swappable in [`src/main/resources/application.properties`](src/main/resources/application.properties)) |

---

## Quick Start

1. **Configure your API key** (see [Prerequisites & API Key Setup](#prerequisites--api-key-setup)):
   ```bash
   cp .example.env .env
   # Add your GEMINI_API_KEY to .env
   ```

2. **Start Redis Stack and Ollama**:
   ```bash
   docker compose up -d
   ```
   The `ollama-init` service automatically pulls `nomic-embed-text` and `qwen2.5:3b-instruct`. Redis Stack exposes port `6379` (and RedisInsight UI on `8001`).

3. **Run the SynCache gateway**:
   ```bash
   ./gradlew bootRun
   ```

---

## API Endpoints

- **`POST /api/v1/query`** — Send a query through the SynCache gateway:
  ```bash
  curl -X POST http://localhost:8080/api/v1/query \
    -H "Content-Type: application/json" \
    -d '{"sessionId": "demo-1", "prompt": "Who created Git and when was it released?"}'
  ```
- **`GET /api/v1/history/{sessionId}`** — Retrieve the full persisted conversation history for a session.

---

## Benchmarking & Telemetry

- **Automatic Telemetry**: Every `POST /api/v1/query` request appends per-stage latencies (`history_ms`, `rewrite_ms`, `embed_ms`, `search_ms`, `route_ms`, `synth_ms`, `oracle_ms`, `total_ms`), `route_taken`, `max_cosine_sim`, and `router_score` to [`benchmarks/syncache_telemetry.csv`](benchmarks/syncache_telemetry.csv).
- **Controlled Micro-Benchmark**: Run the 42-query functional benchmark suite (Cold Seed, Exact Hits, Paraphrase/Sub-Fact, Multi-Turn Anaphora, Multi-Hop Stitching, and Adversarial Traps):
  ```bash
  ./benchmarks/run_benchmark.sh
  ```
- **Preliminary Results** (from the 42-query micro-benchmark in [`report/Project Report1.pdf`](report/Project%20Report1.pdf)):
  - **`EXACT_HIT`**: `17.0 ms` mean without rewrite (`159.0 ms` overall)
  - **`EDGE_SYNTH`**: `299.5 ms` mean without rewrite (`497.7 ms` overall)
  - **Post-Seed Local Offload**: `31.25%` resolved locally at `$0` cloud API cost
  - **Safety**: `0%` false positives (`8/8` adversarial near-miss traps intercepted)

---

## Project Structure

```text
SynCache/
├── src/                    # Spring Boot application source & tests
├── benchmarks/             # Benchmark runner, response logs, and telemetry CSVs
├── report/                 # Minor project report PDF, chart scripts, and figures
├── docker-compose.yml      # Ollama + Redis Stack containers
├── build.gradle            # Gradle build configuration (Java 21, Spring Boot, Jedis)
└── .example.env            # Template for GEMINI_API_KEY
```

---

## Roadmap / Future Scope

- **Privacy-Preserving Tiered Caching**: Client-side PII scrubbing and local PII vault before global cache insertion.
- **Retrieval & Router Calibration**: Expanding `TOP_K` (e.g., 6–7 with per-fact cosine filtering) to reduce `ORACLE_FAILOVER` false negatives on paraphrases and multi-hop queries.
- **Refined Anaphora Gatekeeper**: Distinguishing cross-turn anaphora from intra-sentence pronouns to avoid unnecessary rewrites.
- **Temporal Freshness & Eviction**: Temporal query classification, TTL policies, and active LFU eviction.
- **Large-Scale Benchmarking**: Full-scale evaluation on Stanford CoQA, MultiHop-RAG, FRAMES, and RAGTruth, plus head-to-head GPTCache comparisons.
