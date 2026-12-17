#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE_URL="http://localhost:8080/api/v1/query"
LOG_FILE="$SCRIPT_DIR/benchmark_responses.log"
: > "$LOG_FILE"

run_q() {
  local id="$1"
  local bucket="$2"
  local session="$3"
  local prompt="$4"
  local wait_sec="${5:-0}"

  echo "[$id | $bucket] ($session) -> $prompt"
  local resp
  resp=$(curl -s -X POST "$BASE_URL" \
    -H "Content-Type: application/json" \
    -d "{\"sessionId\": \"$session\", \"prompt\": \"$prompt\"}")

  echo "  RESP: $resp"
  echo "[$id][$bucket][$session] Q: $prompt | A: $resp" >> "$LOG_FILE"

  if [ "$wait_sec" -gt 0 ]; then
    sleep "$wait_sec"
  fi
}

echo "=== BUCKET 1: COLD SEEDING (10 Queries -> Expected: ORACLE_MISS + Async Librarian) ==="
run_q "Q01" "SEED" "s-seed" "Who created the Git version control system and in what year was it first released?" 5
run_q "Q02" "SEED" "s-seed" "Who invented the World Wide Web and in what year did he propose it?" 5
run_q "Q03" "SEED" "s-seed" "What is the default port number for Redis and what language is Redis written in?" 5
run_q "Q04" "SEED" "s-seed" "Who developed the Python programming language and in what year was it first released?" 5
run_q "Q05" "SEED" "s-seed" "What is the boiling point of water at standard atmospheric pressure in Celsius and Fahrenheit?" 5
run_q "Q06" "SEED" "s-seed" "Which planet is the largest in our solar system and how many Earths could fit inside it roughly?" 5
run_q "Q07" "SEED" "s-seed" "Who wrote the novel 1984 and in what year was it published?" 5
run_q "Q08" "SEED" "s-seed" "What does HTTP stand for and what is the default port for HTTPS?" 5
run_q "Q09" "SEED" "s-seed" "Who formulated the three laws of motion and in which book were they published?" 5
run_q "Q10" "SEED" "s-seed" "What is the capital city of Japan and what is its official currency?" 5

echo "=== BUCKET 2: EXACT HITS (6 Queries -> Expected: EXACT_HIT, 0 LLM calls) ==="
run_q "Q11" "EXACT" "s-exact" "Who created the Git version control system and in what year was it first released?" 1
run_q "Q12" "EXACT" "s-exact" "What is the default port number for Redis and what language is Redis written in?" 1
run_q "Q13" "EXACT" "s-exact" "Who developed the Python programming language and in what year was it first released?" 1
run_q "Q14" "EXACT" "s-exact" "Who wrote the novel 1984 and in what year was it published?" 1
run_q "Q15" "EXACT" "s-exact" "What does HTTP stand for and what is the default port for HTTPS?" 1
run_q "Q16" "EXACT" "s-exact" "What is the capital city of Japan and what is its official currency?" 1

echo "=== BUCKET 3: PARAPHRASE & SUB-FACT SYNTHESIS (8 Queries -> Expected: EDGE_SYNTH) ==="
run_q "Q17" "SYNTH" "s-synth" "In what year was Git originally released?" 1
run_q "Q18" "SYNTH" "s-synth" "Can you tell me who invented the web and when?" 1
run_q "Q19" "SYNTH" "s-synth" "Which programming language is Redis implemented in?" 1
run_q "Q20" "SYNTH" "s-synth" "Who is the creator of Python?" 1
run_q "Q21" "SYNTH" "s-synth" "At what Celsius temperature does water boil at sea level?" 1
run_q "Q22" "SYNTH" "s-synth" "Which author published 1984?" 1
run_q "Q23" "SYNTH" "s-synth" "Which port does HTTPS use by default?" 1
run_q "Q24" "SYNTH" "s-synth" "What currency is used in Japan?" 1

echo "=== BUCKET 4: MULTI-TURN ANAPHORA RESOLUTION (6 Queries -> Exercises Rewriter) ==="
# Session A: Git
run_q "Q25" "ANAPHORA-SETUP" "s-conv-1" "Who created the Git version control system and in what year was it first released?" 1
run_q "Q26" "ANAPHORA-HIT"   "s-conv-1" "What year did he first release it?" 1
run_q "Q27" "ANAPHORA-MISS"  "s-conv-1" "Which operating system kernel did he create before it?" 5

# Session B: WWW
run_q "Q28" "ANAPHORA-SETUP" "s-conv-2" "Who invented the World Wide Web and in what year did he propose it?" 1
run_q "Q29" "ANAPHORA-MISS"  "s-conv-2" "Where was he working when he proposed it?" 5
run_q "Q30" "ANAPHORA-HIT"   "s-conv-2" "In what year did he propose it?" 1

echo "=== BUCKET 5: MULTI-HOP / COMPOUND STITCHING (4 Queries -> Expected: EDGE_SYNTH) ==="
run_q "Q31" "MULTIHOP" "s-hop" "Who created Git and who created Python?" 1
run_q "Q32" "MULTIHOP" "s-hop" "What is the default port for Redis and what is the default port for HTTPS?" 1
run_q "Q33" "MULTIHOP" "s-hop" "Who invented the World Wide Web and who wrote the novel 1984?" 1
run_q "Q34" "MULTIHOP" "s-hop" "What is the capital of Japan and what is the largest planet in our solar system?" 1

echo "=== BUCKET 6: ADVERSARIAL NEAR-MISS TRAPS (8 Queries -> Expected: ORACLE_FAILOVER) ==="
run_q "Q35" "TRAP" "s-trap" "What is the default port number for PostgreSQL and what language is it written in?" 5
run_q "Q36" "TRAP" "s-trap" "In what year was Python 3.0 released and what major breaking change did it introduce?" 5
run_q "Q37" "TRAP" "s-trap" "What is the freezing point of water in Celsius and Kelvin?" 5
run_q "Q38" "TRAP" "s-trap" "Who wrote the novel Animal Farm and in what year was it published?" 5
run_q "Q39" "TRAP" "s-trap" "What is the default port for SSH and what does SSH stand for?" 5
run_q "Q40" "TRAP" "s-trap" "What is the capital city of South Korea and what is its official currency?" 5
run_q "Q41" "TRAP" "s-trap" "Who formulated the theory of general relativity and in what year was it published?" 5
run_q "Q42" "TRAP" "s-trap" "Which planet is the smallest in our solar system and how long is its year?" 5

echo "=== BENCHMARK COMPLETE ==="
echo "Telemetry saved to: $SCRIPT_DIR/syncache_telemetry.csv"
echo "Responses saved to: $LOG_FILE"