package com.example.searchengine.service;

import com.example.searchengine.batch.PublishedDocument;
import com.example.searchengine.batch.StagedDocument;
import com.example.searchengine.entity.Document;
import com.example.searchengine.repository.DocumentRepository;
import com.example.searchengine.search.InvertedIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Publishes one fully staged batch: document metadata rows and inverted-index entries together.
 *
 * <p>Nothing here runs until every file in the batch has been staged successfully, so a failed batch
 * leaves no rows and no postings behind. The database write and the index write happen in one
 * transaction; if the index write fails, the index is cleaned up and the transaction rolls back.</p>
 *
 * <p>Publication is serialised and the transaction commits before the next publication starts. Without
 * that, two batches indexing the same file name at the same time could both miss the existing row and
 * collide on the unique file name constraint. Only publication is serialised: indexing itself runs
 * fully in parallel.</p>
 */
@Service
public class BatchPublisher {

    private static final Logger logger = LoggerFactory.getLogger(BatchPublisher.class);

    private final DocumentRepository documentRepository;
    private final InvertedIndex invertedIndex;
    private final TransactionTemplate transactionTemplate;

    /** Held across write and commit, so the next publication sees the previous one's rows. */
    private final Object publicationMonitor = new Object();

    public BatchPublisher(DocumentRepository documentRepository,
                          InvertedIndex invertedIndex,
                          PlatformTransactionManager transactionManager) {
        this.documentRepository = documentRepository;
        this.invertedIndex = invertedIndex;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public List<PublishedDocument> publish(String batchId, Collection<StagedDocument> stagedDocuments) {
        synchronized (publicationMonitor) {
            List<PublishedDocument> published = transactionTemplate.execute(status -> writeBatch(batchId, stagedDocuments));
            return published != null ? published : List.of();
        }
    }

    private List<PublishedDocument> writeBatch(String batchId, Collection<StagedDocument> stagedDocuments) {
        Map<String, StagedDocument> byFileName = new HashMap<>();
        List<Document> toSave = new ArrayList<>(stagedDocuments.size());

        for (StagedDocument staged : stagedDocuments) {
            byFileName.put(staged.getFileName(), staged);
            Document document = documentRepository.findByFileName(staged.getFileName()).orElseGet(Document::new);
            document.setFileName(staged.getFileName());
            document.setFilePath(staged.getFilePath());
            document.setFileSize(staged.getFileSize());
            document.setWordCount(staged.getWordCount());
            document.setIndexedAt(LocalDateTime.now());
            document.setBatchId(batchId);
            toSave.add(document);
        }

        List<Document> saved = documentRepository.saveAllAndFlush(toSave);

        List<PublishedDocument> published = new ArrayList<>(saved.size());
        for (Document document : saved) {
            StagedDocument staged = byFileName.get(document.getFileName());
            published.add(new PublishedDocument(
                    document.getId(),
                    batchId,
                    document.getFileName(),
                    document.getWordCount(),
                    staged.getTermFrequencies()
            ));
        }

        try {
            invertedIndex.publishDocuments(published);
        } catch (RuntimeException e) {
            for (PublishedDocument document : published) {
                invertedIndex.removeDocument(document.getDocumentId());
            }
            logger.error("Index publication failed for batch {}; database transaction will roll back", batchId, e);
            throw e;
        }
        return published;
    }
}
