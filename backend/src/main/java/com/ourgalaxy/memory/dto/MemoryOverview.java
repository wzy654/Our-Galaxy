package com.ourgalaxy.memory.dto;

import java.time.LocalDate;
import java.util.List;

public record MemoryOverview(long count, List<Highlight> onThisDay) {
    public record Highlight(Long id, String title, LocalDate eventDate) {
    }
}
