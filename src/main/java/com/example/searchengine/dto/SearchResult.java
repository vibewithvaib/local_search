package com.example.searchengine.dto;

public class SearchResult implements Comparable<SearchResult> {
    private Long documentId;
    private String documentName;
    private double score;

    public SearchResult() {
    }

    public SearchResult(Long documentId, String documentName, double score) {
        this.documentId = documentId;
        this.documentName = documentName;
        this.score = score;
    }

    public Long getDocumentId() {
        return documentId;
    }

    public void setDocumentId(Long documentId) {
        this.documentId = documentId;
    }

    public String getDocumentName() {
        return documentName;
    }

    public void setDocumentName(String documentName) {
        this.documentName = documentName;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    @Override
    public int compareTo(SearchResult o) {
        // Descending by score, then by file name so equal scores rank deterministically.
        int byScore = Double.compare(o.score, this.score);
        if (byScore != 0) {
            return byScore;
        }
        String left = this.documentName != null ? this.documentName : "";
        String right = o.documentName != null ? o.documentName : "";
        return left.compareTo(right);
    }
}
