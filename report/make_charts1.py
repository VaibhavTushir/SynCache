from pathlib import Path
import pandas as pd
import matplotlib.pyplot as plt

SCRIPT_DIR = Path(__file__).resolve().parent
TELEMETRY_CSV = SCRIPT_DIR.parent / "benchmarks" / "syncache_telemetry.csv"

df = pd.read_csv(TELEMETRY_CSV)
df["query_num"] = range(1, len(df) + 1)

# ---------------------------------------------------------
# Figure 5.3: Cosine Similarity vs. Routing Decision (n=42)
# ---------------------------------------------------------
plt.figure(figsize=(8.5, 4.5))
colors = {
    "EXACT_HIT": "#2E7D32",
    "EDGE_SYNTH": "#1565C0",
    "ORACLE_FAILOVER": "#EF6C00",
    "ORACLE_MISS": "#C62828",
}
markers = {
    "EXACT_HIT": "o",
    "EDGE_SYNTH": "s",
    "ORACLE_FAILOVER": "^",
    "ORACLE_MISS": "x",
}

for route in ["EXACT_HIT", "EDGE_SYNTH", "ORACLE_FAILOVER", "ORACLE_MISS"]:
    sub = df[df["route_taken"] == route]
    plt.scatter(
        sub["query_num"],
        sub["max_cosine_sim"],
        c=colors[route],
        marker=markers[route],
        s=65,
        label=f"{route} (n={len(sub)})",
        zorder=3,
    )

plt.axhline(0.96, color="#2E7D32", linestyle="--", linewidth=1.2, label="Direct Hit Threshold (0.96)")
plt.axhline(0.75, color="#EF6C00", linestyle="--", linewidth=1.2, label="Near-Miss Floor (0.75)")
plt.axhspan(0.75, 0.96, color="#FFF3E0", alpha=0.45, zorder=1)
plt.xlabel("Sequential Query Index (Q01 - Q42)")
plt.ylabel("Max Cosine Similarity (Top-4 RRF)")
plt.title("SynCache 3-Tier Routing Cascade: Cosine Similarity vs. Route Taken")
plt.ylim(-0.05, 1.08)
plt.legend(loc="lower left", fontsize=8, ncol=2)
plt.grid(axis="y", linestyle=":", alpha=0.5)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_3_cosine_vs_route.png", dpi=300)
plt.close()

# ---------------------------------------------------------
# Figure 5.4: Post-Seeding Route Breakdown (n=32, Q11-Q42)
# ---------------------------------------------------------
post = df.iloc[10:]
counts = post["route_taken"].value_counts().reindex(
    ["EXACT_HIT", "EDGE_SYNTH", "ORACLE_FAILOVER", "ORACLE_MISS"], fill_value=0
)

plt.figure(figsize=(7.2, 4.2))
bars = plt.bar(
    counts.index,
    counts.values,
    color=["#2E7D32", "#1565C0", "#EF6C00", "#C62828"],
)
plt.ylabel("Number of Queries (Post-Seeding, n=32)")
plt.title("Post-Seeding Route Distribution (31.25% Local $0 Offload | 0% False Positives)")
for b in bars:
    pct = (b.get_height() / len(post)) * 100
    plt.text(
        b.get_x() + b.get_width() / 2,
        b.get_height() + 0.35,
        f"{int(b.get_height())} ({pct:.1f}%)",
        ha="center",
        fontsize=9,
    )
plt.ylim(0, max(counts.values) + 3.5)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_4_post_seed_breakdown.png", dpi=300)
plt.close()

# ---------------------------------------------------------
# Figure 5.5: Preliminary Baseline Comparison (SynCache vs. GPTCache)
# ---------------------------------------------------------
fig, (ax1, ax2) = plt.subplots(1, 2, figsize=(10.5, 4.3))

# Panel A: False Positive Rate among Cache Hits (%)
fp_labels = ["GPTCache\nExp 1 (n=1000)", "GPTCache\nExp 2 (n=1160)", "SynCache\nMicro-Bench (n=42)"]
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
exact_no_rw = df[(df["route_taken"] == "EXACT_HIT") & (df["rewrite_ms"] == 0)]["total_ms"].mean()
synth_no_rw = df[(df["route_taken"] == "EDGE_SYNTH") & (df["rewrite_ms"] == 0)]["total_ms"].mean()

lat_labels = [
    "GPTCache\nExp 1 Hit",
    "GPTCache\nExp 2 Hit",
    "SynCache\nEXACT_HIT",
    "SynCache\nEDGE_SYNTH",
]
lat_vals = [200.0, 170.0, exact_no_rw, synth_no_rw]
bars2 = ax2.bar(lat_labels, lat_vals, color=["#78909C", "#546E7A", "#2E7D32", "#1565C0"])
ax2.set_ylabel("Mean Hit Latency (ms)")
ax2.set_title("B. Local Hit Latency Comparison")
ax2.set_ylim(0, 360)
for b in bars2:
    ax2.text(
        b.get_x() + b.get_width() / 2,
        b.get_height() + 7,
        f"{b.get_height():.0f} ms",
        ha="center",
        fontsize=9,
        fontweight="bold",
    )

fig.suptitle("Preliminary Comparison: Published GPTCache Baselines vs. SynCache Micro-Benchmark", fontsize=11)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_5_gptcache_comparison.png", dpi=300)
plt.close()

print("All 3 extra charts saved!")