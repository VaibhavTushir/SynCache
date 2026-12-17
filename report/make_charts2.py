from pathlib import Path
import numpy as np
import pandas as pd
import matplotlib.pyplot as plt

SCRIPT_DIR = Path(__file__).resolve().parent
TELEMETRY_CSV = SCRIPT_DIR.parent / "benchmarks" / "syncache_telemetry.csv"

df = pd.read_csv(TELEMETRY_CSV)
df["query_num"] = range(1, len(df) + 1)

colors = {
    "EXACT_HIT": "#2E7D32",
    "EDGE_SYNTH": "#1565C0",
    "ORACLE_FAILOVER": "#EF6C00",
    "ORACLE_MISS": "#C62828",
}
routes = ["EXACT_HIT", "EDGE_SYNTH", "ORACLE_FAILOVER", "ORACLE_MISS"]

# ---------------------------------------------------------
# Figure 5.6: Bucket-Wise Route Breakdown (100% Stacked Bar)
# ---------------------------------------------------------
buckets = (
    ["1. Cold Seed\n(n=10)"] * 10
    + ["2. Exact\n(n=6)"] * 6
    + ["3. Paraphrase\n(n=8)"] * 8
    + ["4. Anaphora\n(n=6)"] * 6
    + ["5. Multi-Hop\n(n=4)"] * 4
    + ["6. Adv. Traps\n(n=8)"] * 8
)
df["bucket"] = buckets

ct = pd.crosstab(df["bucket"], df["route_taken"]).reindex(columns=routes, fill_value=0)
ct_pct = ct.div(ct.sum(axis=1), axis=0) * 100

ax = ct_pct.plot(
    kind="bar",
    stacked=True,
    figsize=(9.0, 4.6),
    color=[colors[r] for r in routes],
    edgecolor="white",
    linewidth=0.7,
)
plt.ylabel("Route Share (%)")
plt.xlabel("")
plt.title("SynCache Route Distribution by Functional Test Bucket")
plt.xticks(rotation=0, fontsize=8.5)
plt.ylim(0, 108)
plt.legend(title="Route Taken", loc="upper center", bbox_to_anchor=(0.5, -0.14), ncol=4, fontsize=8.5)

for c in ax.containers:
    labels = [f"{v.get_height():.0f}%" if v.get_height() >= 10 else "" for v in c]
    ax.bar_label(c, labels=labels, label_type="center", color="white", fontsize=8, fontweight="bold")

plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_6_bucket_breakdown.png", dpi=300, bbox_inches="tight")
plt.close()

# ---------------------------------------------------------
# Figure 5.7: Analytical Cost & Latency Scaling Curve (0% -> 90%)
# ---------------------------------------------------------
local_mean = df[df["route_taken"].isin(["EXACT_HIT", "EDGE_SYNTH"])]["total_ms"].mean()
oracle_mean = df[df["route_taken"].isin(["ORACLE_MISS", "ORACLE_FAILOVER"])]["total_ms"].mean()

hit_rates = np.linspace(0, 0.90, 100)
cloud_cost_pct = (1.0 - hit_rates) * 100.0
expected_latency = hit_rates * local_mean + (1.0 - hit_rates) * oracle_mean

fig, ax1 = plt.subplots(figsize=(8.2, 4.5))
ax2 = ax1.twinx()

l1, = ax1.plot(hit_rates * 100, cloud_cost_pct, color="#C62828", linewidth=2.2, label="Expected Cloud API Cost (%)")
l2, = ax2.plot(hit_rates * 100, expected_latency, color="#1565C0", linewidth=2.2, linestyle="--", label="Expected Mean Latency (ms)")

obs_rate = 31.25
ax1.axvline(obs_rate, color="#2E7D32", linestyle=":", linewidth=1.8)
ax1.text(obs_rate + 1.5, 82, f"Observed Post-Seed\nOffload ({obs_rate}%)", color="#2E7D32", fontsize=8.5, fontweight="bold")

ax1.set_xlabel("Combined Local Resolution Rate: EXACT_HIT + EDGE_SYNTH (%)")
ax1.set_ylabel("Expected Cloud API Cost (% of Baseline)", color="#C62828")
ax2.set_ylabel("Expected End-to-End Latency (ms)", color="#1565C0")
ax1.set_ylim(0, 105)
ax2.set_ylim(0, oracle_mean * 1.1)
ax1.grid(axis="both", linestyle=":", alpha=0.45)

lines = [l1, l2]
ax1.legend(lines, [l.get_label() for l in lines], loc="lower left", fontsize=8.5)
plt.title("Analytical Cost & Latency Scaling Projection (Section 3.7 Model)")
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_7_scaling_curve.png", dpi=300)
plt.close()

# ---------------------------------------------------------
# Figure 5.8: Log-Scale Latency Timeline Across Q01 - Q42
# ---------------------------------------------------------
plt.figure(figsize=(9.0, 4.5))
plt.plot(df["query_num"], df["total_ms"], color="#B0BEC5", linewidth=0.9, zorder=1)

for route in routes:
    sub = df[df["route_taken"] == route]
    plt.scatter(
        sub["query_num"],
        sub["total_ms"],
        c=colors[route],
        s=55,
        label=route,
        zorder=3,
    )

plt.yscale("log")
plt.axhline(370, color="#1565C0", linestyle="--", linewidth=1.1, label="Theoretical Edge TTFT Target (370 ms)")
plt.xlabel("Sequential Query Index (Q01 - Q42)")
plt.ylabel("Total End-to-End Latency (ms, Log Scale)")
plt.title("End-to-End Latency Timeline: Local Stability vs. Cloud Tail Spikes")
plt.legend(loc="lower right", fontsize=8, ncol=2)
plt.grid(axis="y", which="both", linestyle=":", alpha=0.45)
plt.tight_layout()
plt.savefig(SCRIPT_DIR / "fig5_8_latency_timeline.png", dpi=300)
plt.close()

print("All 3 final charts saved!")