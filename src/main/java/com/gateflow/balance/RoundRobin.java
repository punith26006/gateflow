package com.gateflow.balance;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class RoundRobin<T> {

    private final List<T> nodes;
    private final AtomicInteger cursor = new AtomicInteger();

    public RoundRobin(List<T> nodes) {
        if (nodes.isEmpty()) {
            throw new IllegalArgumentException("Round robin requires an upstream");
        }
        this.nodes = List.copyOf(nodes);
    }

    public List<T> candidates() {
        int start = cursor.getAndUpdate(index -> (index + 1) % nodes.size());
        var ordered = new ArrayList<T>(nodes.size());
        for (int offset = 0; offset < nodes.size(); offset++) {
            ordered.add(nodes.get((start + offset) % nodes.size()));
        }
        return ordered;
    }
}
