from pathlib import Path
import pandas as pd
import matplotlib.pyplot as plt

SCRIPT_DIR = Path(__file__).resolve().parent
TELEMETRY_CSV = SCRIPT_DIR.parent / "benchmarks" / "syncache_telemetry.csv"

df = pd.read_csv(TELEMETRY_CSV)

exact_no_rw = df[(df["route_taken"] == "EXACT_HIT") & (df["rewrite_ms"] == 0)]["total_ms"]
exact_all = df[df["route_taken"] == "EXACT_HIT"]["total_ms"]
synth_no_rw = df[(df["route_taken"] == "EDGE_SYNTH") & (df["rewrite_ms"] == 0)]["total_ms"]
synth_all = df[df["route_taken"] == "EDGE_SYNTH"]["total_ms"]
failover = df[df["route_taken"] == "ORACLE_FAILOVER"]["total_ms"]
miss = df[df["route_taken"] == "ORACLE_MISS"]["total_ms"]

labels = [
    f"EXACT_HIT\n(No Rewrite,\nn={len(exact_no_rw)})",
    f"EXACT_HIT\n(All,\nn={len(exact_all)})",
    f"EDGE_SYNTH\n(No Rewrite,\nn={len(synth_no_rw)})",
    f"EDGE_SYNTH\n(All,\nn={len(synth_all)})",
    f"ORACLE_\nFAILOVER\n(n={len(failover)})",
    f"ORACLE_\nMISS\n(n={len(miss)})",
]
means = [
    exact_no_rw.mean(),
    exact_all.mean(),
    synth_no_rw.mean(),
    synth_all.mean(),
    failover.mean(),
    miss.mean(),
]
colors = ["#1B5E20", "#43A047", "#0D47A1", "#1E88E5", "#EF6C00", "#C62828"]

plt.figure(figsize=(9.2, 4.6))
bars = plt.bar(labels, means, color=colors)
plt.ylabel("Mean End-to-End Latency (ms)")
plt.title("SynCache Micro-Benchmark: Mean Latency by Route (Pure Local vs. Overall, n=42)")
plt.xticks(fontsize=8.5)
for b in bars:
    plt.text(
        b.get_x() + b.get_width() / 2,
        b.get_height() + 70,
        f"{b.get_height():.0f} ms",
        ha="center",
        fontsize=9,
        fontweight="bold",
        )
plt.ylim(0, max(means) * 1.15)
plt.grid(axis="y", linestyle=":", alpha=0.45)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_1_route_latency.png", dpi=300)
plt.close()

print("Updated Fig 5.1 saved!")