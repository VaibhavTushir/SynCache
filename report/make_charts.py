from pathlib import Path
import pandas as pd
import matplotlib.pyplot as plt

SCRIPT_DIR = Path(__file__).resolve().parent
TELEMETRY_CSV = SCRIPT_DIR.parent / "benchmarks" / "syncache_telemetry.csv"

df = pd.read_csv(TELEMETRY_CSV)

# Figure 5.1: Mean Total Latency by Route
order = ["EXACT_HIT", "EDGE_SYNTH", "ORACLE_FAILOVER", "ORACLE_MISS"]
means = df.groupby("route_taken")["total_ms"].mean().reindex(order)

plt.figure(figsize=(7, 4.2))
bars = plt.bar(means.index, means.values, color=["#2E7D32", "#1565C0", "#EF6C00", "#C62828"])
plt.ylabel("Mean End-to-End Latency (ms)")
plt.title("SynCache Preliminary Micro-Benchmark: Mean Latency by Route (n=42)")
for b in bars:
    plt.text(b.get_x() + b.get_width()/2, b.get_height() + 60, f"{b.get_height():.0f} ms", ha="center", fontsize=9)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_1_route_latency.png", dpi=300)
plt.close()

# Figure 5.2: Local Stage-Wise Mean Latency (ms)
stages = ["embed_ms", "search_ms", "route_ms", "synth_ms", "rewrite_ms"]
labels = ["Embed\n(nomic)", "Hybrid Search\n(Redis)", "1-Token Router\n(Qwen-3B)", "Edge Synth\n(Qwen-3B)", "Anaphora Rewrite\n(Qwen-3B)"]
stage_means = [df[df[s] > 0][s].mean() if (df[s] > 0).any() else 0 for s in stages]

plt.figure(figsize=(7.5, 4.2))
bars = plt.bar(labels, stage_means, color="#37474F")
plt.ylabel("Mean Active Stage Latency (ms)")
plt.title("Local Edge Pipeline: Mean Latency per Active Stage")
for b in bars:
    plt.text(b.get_x() + b.get_width()/2, b.get_height() + 5, f"{b.get_height():.1f} ms", ha="center", fontsize=9)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_2_local_stages.png", dpi=300)
plt.close()
print("Charts saved!")