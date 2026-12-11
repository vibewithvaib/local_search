package com.example.searchengine.dto;

import com.example.searchengine.entity.Document;

import java.time.LocalDateTime;

public class DocumentResponse {
    private Long id;
    private String fileName;
    private String filePath;
    private Long fileSize;
    private Integer wordCount;
    private LocalDateTime indexedAt;
    private String batchId;

    public DocumentResponse() {
    }

    public DocumentResponse(Document doc) {
        this.id = doc.getId();
        this.fileName = doc.getFileName();
        this.filePath = doc.getFilePath();
        this.fileSize = doc.getFileSize();
        this.wordCount = doc.getWordCount();
        this.indexedAt = doc.getIndexedAt();
        this.batchId = doc.getBatchId();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public void setFileSize(Long fileSize) {
        this.fileSize = fileSize;
    }

    public Integer getWordCount() {
        return wordCount;
    }

    public void setWordCount(Integer wordCount) {
        this.wordCount = wordCount;
    }

    public LocalDateTime getIndexedAt() {
        return indexedAt;
    }

    public void setIndexedAt(LocalDateTime indexedAt) {
        this.indexedAt = indexedAt;
    }

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }
}
