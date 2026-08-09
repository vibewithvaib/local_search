package com.example.searchengine.dto;

public class IndexingResponse {
    private String message;
    private int documentsIndexed;
    private int totalWordCount;
    private long timeTakenMs;
    private int threadPoolSize;

    public IndexingResponse() {
    }

    public IndexingResponse(String message, int documentsIndexed, int totalWordCount, long timeTakenMs, int threadPoolSize) {
        this.message = message;
        this.documentsIndexed = documentsIndexed;
        this.totalWordCount = totalWordCount;
        this.timeTakenMs = timeTakenMs;
        this.threadPoolSize = threadPoolSize;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public int getDocumentsIndexed() {
        return documentsIndexed;
    }

    public void setDocumentsIndexed(int documentsIndexed) {
        this.documentsIndexed = documentsIndexed;
    }

    public int getTotalWordCount() {
        return totalWordCount;
    }

    public void setTotalWordCount(int totalWordCount) {
        this.totalWordCount = totalWordCount;
    }

    public long getTimeTakenMs() {
        return timeTakenMs;
    }

    public void setTimeTakenMs(long timeTakenMs) {
        this.timeTakenMs = timeTakenMs;
    }

    public int getThreadPoolSize() {
        return threadPoolSize;
    }

    public void setThreadPoolSize(int threadPoolSize) {
        this.threadPoolSize = threadPoolSize;
    }
}
