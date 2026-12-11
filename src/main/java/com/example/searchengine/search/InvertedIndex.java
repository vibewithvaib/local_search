package com.example.searchengine.search;

import com.example.searchengine.batch.PublishedDocument;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Application-scoped in-memory inverted index.
 *
 * <p>Structure: {@code term -> CopyOnWriteArrayList<Posting>}, where a {@link Posting} holds the
 * document id and that document's term frequency. Posting lists are copy-on-write so searches can
 * iterate them without locking while publication replaces or appends entries.</p>
 *
 * <p>Writes happen in one place: {@link #publishDocuments(Collection)} and
 * {@link #removeDocument(Long)}. Both take a single publication lock, so a batch becomes visible as
 * one step and a document is never half-present. Reads never take that lock.</p>
 */
@Component
public class InvertedIndex {

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<Posting>> index = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, DocumentStats> documents = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> fileNameToDocumentId = new ConcurrentHashMap<>();

    /** Serialises publication. Readers never acquire it. */
    private final Object publicationLock = new Object();

    /** Bumped on every publication, so derived caches (document vector norms) can detect staleness. */
    private volatile long version = 0L;

    /**
     * Publishes a batch's documents: replaces any earlier postings for the same document id or the same
     * file name, then registers the document statistics. All-or-nothing with respect to readers.
     */
    public void publishDocuments(Collection<PublishedDocument> documentsToPublish) {
        synchronized (publicationLock) {
            for (PublishedDocument document : documentsToPublish) {
                Long previousId = fileNameToDocumentId.put(document.getFileName(), document.getDocumentId());
                if (previousId != null && !previousId.equals(document.getDocumentId())) {
                    removeDocumentLocked(previousId);
                }
                // Replacing an existing document: drop its old postings before adding the new ones.
                removeDocumentLocked(document.getDocumentId());

                Set<String> terms = ConcurrentHashMap.newKeySet();
                for (Map.Entry<String, Integer> entry : document.getTermFrequencies().entrySet()) {
                    String term = entry.getKey();
                    index.computeIfAbsent(term, key -> new CopyOnWriteArrayList<>())
                            .add(new Posting(document.getDocumentId(), entry.getValue()));
                    terms.add(term);
                }
                documents.put(document.getDocumentId(), new DocumentStats(
                        document.getFileName(),
                        document.getWordCount(),
                        document.getBatchId(),
                        document.getTermFrequencies(),
                        terms
                ));
            }
            version++;
        }
    }

    /** Removes one document from the index and cleans up every posting that references it. */
    public void removeDocument(Long documentId) {
        synchronized (publicationLock) {
            if (removeDocumentLocked(documentId)) {
                version++;
            }
        }
    }

    private boolean removeDocumentLocked(Long documentId) {
        DocumentStats stats = documents.remove(documentId);
        if (stats == null) {
            return false;
        }
        fileNameToDocumentId.remove(stats.getFileName(), documentId);
        for (String term : stats.getTerms()) {
            CopyOnWriteArrayList<Posting> postings = index.get(term);
            if (postings == null) {
                continue;
            }
            postings.remove(new Posting(documentId, 0));
            if (postings.isEmpty()) {
                index.remove(term, postings);
            }
        }
        return true;
    }

    /**
     * Returns the posting list for a term. The returned list is a live copy-on-write snapshot view:
     * safe to iterate concurrently with publication, never to be modified by callers.
     */
    public CopyOnWriteArrayList<Posting> getPostingList(String term) {
        CopyOnWriteArrayList<Posting> postings = index.get(term);
        return postings != null ? postings : new CopyOnWriteArrayList<>();
    }

    public int getDocumentFrequency(String term) {
        CopyOnWriteArrayList<Posting> postings = index.get(term);
        return postings != null ? postings.size() : 0;
    }

    public int getTotalDocuments() {
        return documents.size();
    }

    public int getDocumentWordCount(Long documentId) {
        DocumentStats stats = documents.get(documentId);
        return stats != null ? stats.getWordCount() : 0;
    }

    public String getFileName(Long documentId) {
        DocumentStats stats = documents.get(documentId);
        return stats != null ? stats.getFileName() : null;
    }

    public String getBatchId(Long documentId) {
        DocumentStats stats = documents.get(documentId);
        return stats != null ? stats.getBatchId() : null;
    }

    /** Immutable term-frequency map of a published document, or an empty map. */
    public Map<String, Integer> getTermFrequencies(Long documentId) {
        DocumentStats stats = documents.get(documentId);
        return stats != null ? stats.getTermFrequencies() : Collections.emptyMap();
    }

    public Set<Long> getAllDocumentIds() {
        return Collections.unmodifiableSet(documents.keySet());
    }

    public long getVersion() {
        return version;
    }

    /** Immutable per-document statistics held by the index. */
    private static final class DocumentStats {

        private final String fileName;
        private final int wordCount;
        private final String batchId;
        private final Map<String, Integer> termFrequencies;
        private final Set<String> terms;

        private DocumentStats(String fileName,
                              int wordCount,
                              String batchId,
                              Map<String, Integer> termFrequencies,
                              Set<String> terms) {
            this.fileName = fileName;
            this.wordCount = wordCount;
            this.batchId = batchId;
            this.termFrequencies = termFrequencies;
            this.terms = terms;
        }

        private String getFileName() {
            return fileName;
        }

        private int getWordCount() {
            return wordCount;
        }

        private String getBatchId() {
            return batchId;
        }

        private Map<String, Integer> getTermFrequencies() {
            return termFrequencies;
        }

        private Set<String> getTerms() {
            return terms;
        }
    }
}
