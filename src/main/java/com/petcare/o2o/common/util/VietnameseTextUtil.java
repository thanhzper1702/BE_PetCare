package com.petcare.o2o.common.util;

import java.text.Normalizer;
import java.util.Locale;

public final class VietnameseTextUtil {

    private VietnameseTextUtil() {}

    /**
     * Converts Vietnamese text (including đ/Đ and combining diacritical marks) to lowercase ASCII
     * for accent-insensitive search across both PostgreSQL and H2.
     */
    public static String normalizeForSearch(String input) {
        if (input == null || input.isBlank()) {
            return "";
        }
        String decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
            .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
            .replace('đ', 'd')
            .replace('Đ', 'd');
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    public static boolean matchesAccentInsensitive(String haystack, String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isBlank()) {
            return true;
        }
        if (haystack == null || haystack.isBlank()) {
            return false;
        }
        String normalizedHaystack = normalizeForSearch(haystack);
        if (normalizedHaystack.contains(normalizedQuery)) {
            return true;
        }
        String[] tokens = normalizedQuery.split(" ");
        if (tokens.length <= 1) {
            return false;
        }
        for (String token : tokens) {
            if (!token.isBlank() && !normalizedHaystack.contains(token)) {
                return false;
            }
        }
        return true;
    }
}
