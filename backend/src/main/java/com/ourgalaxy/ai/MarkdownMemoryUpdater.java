package com.ourgalaxy.ai;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MarkdownMemoryUpdater {

    private static final String MEMORY_HEADING = "## 动态记忆";
    private static final Pattern ENTRY_PATTERN = Pattern.compile("^- \\[(\\d{4}-\\d{2}-\\d{2})] (.*)$");

    private MarkdownMemoryUpdater() {
    }

    public static String normalizeEntry(String value) {
        if (value == null) return null;
        String normalized = value.replaceAll("\\s+", " ").trim();
        normalized = normalized.replaceFirst("^[-*]\\s+", "").trim();
        if (normalized.isBlank()) return null;
        if (normalized.length() > 240) {
            normalized = normalized.substring(0, 240).trim();
        }
        return normalized;
    }

    public static String append(
            String markdown,
            String rawEntry,
            LocalDate date,
            int maxEntries,
            int maxProfileChars
    ) {
        String entry = normalizeEntry(rawEntry);
        String source = markdown == null ? "" : markdown;
        if (entry == null || date == null || maxEntries <= 0) {
            return source;
        }

        int headingIndex = source.indexOf(MEMORY_HEADING);
        String before = headingIndex >= 0 ? source.substring(0, headingIndex).stripTrailing() : source.stripTrailing();
        int sectionStart = headingIndex >= 0 ? headingIndex + MEMORY_HEADING.length() : source.length();
        int nextHeading = source.indexOf("\n## ", sectionStart);
        String dynamicSection = nextHeading >= 0 ? source.substring(sectionStart, nextHeading) : source.substring(sectionStart);
        String suffix = nextHeading >= 0 ? "\n\n" + source.substring(nextHeading + 1).stripLeading() : "";

        List<MemoryEntry> entries = new ArrayList<>();
        for (String line : dynamicSection.split("\\R")) {
            Matcher matcher = ENTRY_PATTERN.matcher(line.trim());
            if (matcher.matches()) {
                entries.add(new MemoryEntry(LocalDate.parse(matcher.group(1)), matcher.group(2).trim()));
            }
        }

        String normalizedEntry = normalizeEntry(entry);
        boolean duplicate = entries.stream().anyMatch(existing -> existing.text().equals(normalizedEntry));
        if (duplicate) {
            return source;
        }

        entries.add(new MemoryEntry(date, normalizedEntry));
        if (entries.size() > maxEntries) {
            entries = new ArrayList<>(entries.subList(entries.size() - maxEntries, entries.size()));
        }

        StringBuilder result = new StringBuilder(before);
        if (!result.isEmpty()) result.append("\n\n");
        result.append(MEMORY_HEADING).append("\n\n");
        for (MemoryEntry memoryEntry : entries) {
            result.append("- [").append(memoryEntry.date()).append("] ").append(memoryEntry.text()).append('\n');
        }
        result.append(suffix);

        String updated = result.toString().stripTrailing() + "\n";
        return updated.length() <= maxProfileChars ? updated : source;
    }

    private record MemoryEntry(LocalDate date, String text) {
    }
}
