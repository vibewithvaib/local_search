package com.example.searchengine.dto;

import java.util.List;

public class BenchmarkResponse {
    private int totalDocuments;
    private List<BenchmarkResult> results;

    public BenchmarkResponse() {
    }

    public BenchmarkResponse(int totalDocuments, List<BenchmarkResult> results) {
        this.totalDocuments = totalDocuments;
        this.results = results;
    }

    public int getTotalDocuments() {
        return totalDocuments;
    }

    public void setTotalDocuments(int totalDocuments) {
        this.totalDocuments = totalDocuments;
    }

    public List<BenchmarkResult> getResults() {
        return results;
    }

    public void setResults(List<BenchmarkResult> results) {
        this.results = results;
    }

    public static class BenchmarkResult {
        private int threads;
        private long timeTakenMs;
        private double documentsPerSecond;

        public BenchmarkResult() {
        }

        public BenchmarkResult(int threads, long timeTakenMs, double documentsPerSecond) {
            this.threads = threads;
            this.timeTakenMs = timeTakenMs;
            this.documentsPerSecond = documentsPerSecond;
        }

        public int getThreads() {
            return threads;
        }

        public void setThreads(int threads) {
            this.threads = threads;
        }

        public long getTimeTakenMs() {
            return timeTakenMs;
        }

        public void setTimeTakenMs(long timeTakenMs) {
            this.timeTakenMs = timeTakenMs;
        }

        public double getDocumentsPerSecond() {
            return documentsPerSecond;
        }

        public void setDocumentsPerSecond(double documentsPerSecond) {
            this.documentsPerSecond = documentsPerSecond;
        }
    }
}
