from pathlib import Path
import pandas as pd
import matplotlib.pyplot as plt

SCRIPT_DIR = Path(__file__).resolve().parent
TELEMETRY_CSV = SCRIPT_DIR.parent / "benchmarks" / "syncache_telemetry.csv"

df = pd.read_csv(TELEMETRY_CSV)

# ---------------------------------------------------------
# Figure 5.1: Mean End-to-End Latency by Route (All 42 Queries)
# ---------------------------------------------------------
order = ["EXACT_HIT", "EDGE_SYNTH", "ORACLE_FAILOVER", "ORACLE_MISS"]
stats = df.groupby("route_taken")["total_ms"].agg(["mean", "count"]).reindex(order)

labels = [f"{r}\n(n={int(stats.loc[r, 'count'])})" for r in order]
means = stats["mean"].values

plt.figure(figsize=(7.5, 4.4))
bars = plt.bar(labels, means, color=["#2E7D32", "#1565C0", "#EF6C00", "#C62828"])
plt.ylabel("Mean End-to-End Latency (ms)")
plt.title("SynCache Micro-Benchmark: Overall Mean Latency by Route (n=42)")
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
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_1_route_latency.png", dpi=300)
plt.close()

# ---------------------------------------------------------
# Figure 5.5: SynCache vs. GPTCache (Explicitly Labeled)
# ---------------------------------------------------------
fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(11.2, 4.5))

# Panel A: False Positive Rate among Cache Hits (%)
fp_labels = ["GPTCache\nExp 1 (n=1000)", "GPTCache\nExp 2 (n=1160)", "SynCache\nAll Hits (n=10)"]
fp_rates = [39 / 876 * 100, 21 / 570 * 100, 0.0]
bars1 = ax1.bar(fp_labels, fp_rates, color=["#78909C", "#546E7A", "#2E7D32"])
ax1.set_ylabel("False Positive Rate Among Hits (%)")
ax1.set_title("A. Cache Hit Safety (Lower is Better)")
ax1.set_ylim(0, 6.0)
for b in bars1:
    ax1.text(
        b.get_x() + b.get_width() / 2,
        b.get_height() + 0.15,
        f"{b.get_height():.2f}%",
        ha="center",
        fontsize=9,
        fontweight="bold",
        )

# Panel B: Hit Latency Comparison (ms)
exact_all = df[df["route_taken"] == "EXACT_HIT"]["total_ms"].mean()
exact_no_rw = df[(df["route_taken"] == "EXACT_HIT") & (df["rewrite_ms"] == 0)]["total_ms"].mean()
synth_no_rw = df[(df["route_taken"] == "EDGE_SYNTH") & (df["rewrite_ms"] == 0)]["total_ms"].mean()

lat_labels = [
    "GPTCache\nExp 1",
    "GPTCache\nExp 2",
    "SynCache\nEXACT\n(No Rewrite)",
    "SynCache\nEXACT\n(All, n=7)",
    "SynCache\nEDGE_SYNTH\n(No Rewrite)",
]
lat_vals = [200.0, 170.0, exact_no_rw, exact_all, synth_no_rw]
bars2 = ax2.bar(lat_labels, lat_vals, color=["#78909C", "#546E7A", "#1B5E20", "#43A047", "#1565C0"])
ax2.set_ylabel("Mean Hit Latency (ms)")
ax2.set_title("B. Local Hit Latency Comparison")
ax2.set_ylim(0, 360)
ax2.tick_params(axis="x", labelsize=8)
for b in bars2:
    ax2.text(
        b.get_x() + b.get_width() / 2,
        b.get_height() + 7,
        f"{b.get_height():.0f} ms",
        ha="center",
        fontsize=8.5,
        fontweight="bold",
        )

fig.suptitle("Preliminary Comparison: Published GPTCache Baselines vs. SynCache Micro-Benchmark", fontsize=11)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_5_gptcache_comparison.png", dpi=300)
plt.close()

print("Consistent Fig 5.1 and Fig 5.5 saved!")