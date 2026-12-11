package com.example.searchengine.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "documents")
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_name", nullable = false, unique = true)
    private String fileName;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(name = "word_count", nullable = false)
    private Integer wordCount;

    @Column(name = "indexed_at", nullable = false)
    private LocalDateTime indexedAt;

    /** Batch that published this document. Metadata and index entries share one batch id. */
    @Column(name = "batch_id", length = 64)
    private String batchId;

    public Document() {
    }

    public Document(String fileName, String filePath, Long fileSize, Integer wordCount, LocalDateTime indexedAt) {
        this.fileName = fileName;
        this.filePath = filePath;
        this.fileSize = fileSize;
        this.wordCount = wordCount;
        this.indexedAt = indexedAt;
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

    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(String batchId) {
        this.batchId = batchId;
    }

    public void setIndexedAt(LocalDateTime indexedAt) {
        this.indexedAt = indexedAt;
    }
}
