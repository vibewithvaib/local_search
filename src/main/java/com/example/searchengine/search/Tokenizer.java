package com.example.searchengine.search;

import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class Tokenizer {

    private static final Set<String> STOP_WORDS = Set.of(
            "a", "an", "and", "are", "as", "at", "be", "been", "being", "by",
            "for", "from", "has", "have", "in", "is", "it", "its", "of", "on",
            "or", "that", "the", "this", "to", "was", "were", "with"
    );

    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-z0-9\\s]");

    /**
     * Converts input raw text into a list of normalized tokens.
     * Lowercases text, removes punctuation, splits by whitespace, and filters out stop words.
     */
    public List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }

        String normalized = text.toLowerCase(Locale.ROOT);
        normalized = NON_ALPHANUMERIC.matcher(normalized).replaceAll(" ");

        String[] rawTokens = normalized.split("\\s+");

        return Arrays.stream(rawTokens)
                .filter(token -> !token.isBlank())
                .filter(token -> !STOP_WORDS.contains(token))
                .collect(Collectors.toList());
    }

    public Set<String> getStopWords() {
        return Collections.unmodifiableSet(STOP_WORDS);
    }
}
