package com.gateflow.balance;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static org.assertj.core.api.Assertions.assertThat;

class RoundRobinTest {

    @Test
    void givesEachConcurrentCallerOneUniqueTurnInEachCycle() {
        var picker = new RoundRobin<>(List.of("a", "b", "c", "d"));
        var counts = IntStream.range(0, 8192).parallel().mapToObj(ignored -> picker.candidates().getFirst())
                .collect(groupingBy(identity(), counting()));
        assertThat(counts).containsEntry("a", 2048L).containsEntry("b", 2048L)
                .containsEntry("c", 2048L).containsEntry("d", 2048L);
    }

    @Test
    void keepsAlternatesDistinctAndOrdered() {
        var picker = new RoundRobin<>(List.of("a", "b", "c"));
        assertThat(picker.candidates()).containsExactly("a", "b", "c");
        assertThat(picker.candidates()).containsExactly("b", "c", "a");
        assertThat(picker.candidates()).containsExactly("c", "a", "b");
        assertThat(picker.candidates()).containsExactly("a", "b", "c");
    }
}
