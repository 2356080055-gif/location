package com.example.location.location;

import java.util.List;

public class RfFingerprint {
    private final List<String> cellTowers;
    private final List<String> wifiBssids;

    public RfFingerprint(List<String> cellTowers, List<String> wifiBssids) {
        this.cellTowers = cellTowers;
        this.wifiBssids = wifiBssids;
    }

    public List<String> getCellTowers() {
        return cellTowers;
    }

    public List<String> getWifiBssids() {
        return wifiBssids;
    }
}
