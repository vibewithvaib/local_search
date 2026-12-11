package com.example.searchengine.batch;

/**
 * Lifecycle state shared by an indexing batch and each file inside it.
 */
public enum IndexingStatus {
    PROCESSING,
    INDEXED,
    FAILED;

    public boolean isTerminal() {
        return this != PROCESSING;
    }
}
