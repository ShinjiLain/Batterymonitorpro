package com.bh.monitor;

/** Pulse layouts ordered from compact to detailed. */
enum PulseHudMode {
    NANO("Nano", "FPS saja", 206),
    STRIP("Strip", "Ringkas horizontal", 246),
    CARD("Card", "CPU dan baterai", 218),
    GRAPH("Graph", "Grafik tren", 254),
    STUDIO("Studio", "Detail lengkap", 280),
    FOCUS("Focus", "FPS besar", 202),
    DIAL("Dial", "Dial FPS layar", 224),
    TIMELINE("Timeline", "Grafik lebar", 300),
    POWER("Power", "Daya dan suhu", 236),
    GRID("Grid", "Metrik dua kolom", 260);

    final String label;
    final String description;
    final int widthDp;

    PulseHudMode(String label, String description, int widthDp) {
        this.label = label;
        this.description = description;
        this.widthDp = widthDp;
    }

    static PulseHudMode fromIndex(int index) {
        PulseHudMode[] modes = values();
        return index >= 0 && index < modes.length ? modes[index] : GRAPH;
    }

    static PulseHudMode restore(boolean hasMode, int index, boolean hasExpanded, boolean expanded) {
        if (hasMode) return fromIndex(index);
        if (hasExpanded) return expanded ? STUDIO : NANO;
        return GRAPH;
    }

    PulseHudMode next(boolean reverse) {
        PulseHudMode[] modes = values();
        int step = reverse ? modes.length - 1 : 1;
        return modes[(ordinal() + step) % modes.length];
    }
}
