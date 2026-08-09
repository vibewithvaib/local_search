package com.example.searchengine.service;

import com.example.searchengine.dto.DocumentResponse;
import com.example.searchengine.entity.Document;
import com.example.searchengine.exception.ResourceNotFoundException;
import com.example.searchengine.repository.DocumentRepository;
import com.example.searchengine.search.InvertedIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentService.class);

    private final DocumentRepository documentRepository;
    private final InvertedIndex invertedIndex;

    public DocumentService(DocumentRepository documentRepository, InvertedIndex invertedIndex) {
        this.documentRepository = documentRepository;
        this.invertedIndex = invertedIndex;
    }

    /**
     * Retrieves document metadata by ID.
     */
    public DocumentResponse getDocumentById(Long id) {
        Document doc = documentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found with ID: " + id));
        return new DocumentResponse(doc);
    }

    /**
     * Deletes document metadata from MySQL database and removes it from the search index.
     */
    @Transactional
    public void deleteDocument(Long id) {
        Document doc = documentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Document not found with ID: " + id));

        // Delete from database
        documentRepository.delete(doc);

        // Remove from thread-safe inverted index
        invertedIndex.removeDocument(id);

        logger.info("Successfully deleted document ID: {} ({}) from database and search index", id, doc.getFileName());
    }
}
