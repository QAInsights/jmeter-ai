package org.qainsights.jmeter.ai.chaos;

import java.util.List;

/** Faults the user can pick without writing YAML. */
public enum ChaosPreset {
    DELAY("Network delay", "ms", 300, 60_000, 500),
    LOSS("Packet loss", "%", 10, 100, 50),
    CPU("CPU load", "%", 80, 100, 100),
    POD_FAILURE("Pod failure", "", 0, 0, 0),
    POD_KILL("Pod kill", "", 0, 0, 0),
    YAML("Your own YAML file", "", 0, 0, 0);

    private final String label;
    private final String unit;
    private final int defaultAmount;
    private final int maxAmount;
    private final int searchTo;

    ChaosPreset(String label, String unit, int defaultAmount, int maxAmount, int searchTo) {
        this.label = label;
        this.unit = unit;
        this.defaultAmount = defaultAmount;
        this.maxAmount = maxAmount;
        this.searchTo = searchTo;
    }

    public String unit() {
        return unit;
    }

    public int defaultAmount() {
        return defaultAmount;
    }

    public int maxAmount() {
        return maxAmount;
    }

    /** Highest level of a search for the breaking point, unless the user picks one. */
    int searchTo() {
        return searchTo;
    }

    public ChaosLevels.Range searchRange() {
        return ChaosLevels.Range.spread(this, 0, 0, 0);
    }

    public boolean hasAmount() {
        return maxAmount > 0;
    }

    public ChaosFault fault(int amount, List<String> containers) {
        return switch (this) {
            case DELAY -> new ChaosFault.NetworkDelay(amount);
            case LOSS -> new ChaosFault.PacketLoss(amount);
            case CPU -> new ChaosFault.CpuStress(1, amount, containers);
            case POD_FAILURE -> new ChaosFault.PodFailure();
            case POD_KILL -> new ChaosFault.PodKill();
            case YAML -> throw new IllegalStateException("The fault comes from the file");
        };
    }

    @Override
    public String toString() {
        return label;
    }
}
