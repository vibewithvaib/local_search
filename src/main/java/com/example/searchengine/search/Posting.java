package com.example.searchengine.search;

import java.util.Objects;

/**
 * Immutable posting-list entry: one document's occurrence of one term.
 *
 * <p>Posting lists are stored in {@link java.util.concurrent.CopyOnWriteArrayList}, so entries are
 * never mutated in place. Updating a document's term frequency means replacing its entry, which keeps
 * readers (searches) free of locking.</p>
 */
public final class Posting {

    private final Long documentId;
    private final int termFrequency;

    public Posting(Long documentId, int termFrequency) {
        this.documentId = Objects.requireNonNull(documentId, "documentId must not be null");
        this.termFrequency = termFrequency;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public int getTermFrequency() {
        return termFrequency;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Posting)) {
            return false;
        }
        return documentId.equals(((Posting) other).documentId);
    }

    @Override
    public int hashCode() {
        return documentId.hashCode();
    }

    @Override
    public String toString() {
        return "Posting{doc=" + documentId + ", tf=" + termFrequency + '}';
    }
}
