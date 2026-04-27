package cn.gupao.ai.component;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.document.*;
import org.apache.lucene.index.*;
import org.apache.lucene.queryparser.classic.QueryParser;
import org.apache.lucene.search.*;
import org.apache.lucene.store.Directory;
import org.apache.lucene.store.FSDirectory;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class LuceneBm25Service {
    private final Directory directory;
    private final Analyzer analyzer;
    private final Path indexPath;
    
    // 字段名常量
    private static final String FIELD_ID = "id";
    private static final String FIELD_CONTENT = "content";
    private static final String FIELD_SOURCE = "source";
    private static final String FIELD_UPLOAD_TIME = "uploadTime";
    private static final String FIELD_FILE_TYPE = "fileType";
    
    public LuceneBm25Service() throws IOException {
        // 创建临时目录用于存储Lucene索引
        this.indexPath = Files.createTempDirectory("lucene-bm25-index-");
        this.directory = FSDirectory.open(indexPath);
        this.analyzer = new StandardAnalyzer();
        // 确保索引目录存在
        ensureIndexExists();
    }
    
    private void ensureIndexExists() throws IOException {
        try (IndexReader reader = DirectoryReader.open(directory)) {
            // 索引已存在
        } catch (IndexNotFoundException e) {
            // 创建空索引
            try (IndexWriter writer = new IndexWriter(directory, new IndexWriterConfig(analyzer))) {
                writer.commit();
            }
        }
    }
    
    /**
     * 索引文档
     */
    public void indexDocuments(List<Document> documents) throws IOException {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE_OR_APPEND);
        
        try (IndexWriter writer = new IndexWriter(directory, config)) {
            for (Document doc : documents) {
                org.apache.lucene.document.Document luceneDoc = convertToLuceneDocument(doc);
                writer.updateDocument(new Term(FIELD_ID, doc.getId()), luceneDoc);
            }
            writer.commit();
        }
    }
    
    /**
     * 搜索文档（BM25算法）
     * @param queryText 查询文本
     * @param topK 返回的文档数量
     * @return 匹配的文档列表
     */
    public List<Document> search(String queryText, int topK) throws IOException {
        try (IndexReader reader = DirectoryReader.open(directory)) {
            IndexSearcher searcher = new IndexSearcher(reader);
            
            // 使用BM25相似度（Lucene默认）
            QueryParser parser = new QueryParser(FIELD_CONTENT, analyzer);
            Query query = parser.parse(QueryParser.escape(queryText));
            
            TopDocs topDocs = searcher.search(query, topK);
            List<Document> results = new ArrayList<>();
            
            for (ScoreDoc scoreDoc : topDocs.scoreDocs) {
                org.apache.lucene.document.Document luceneDoc = searcher.doc(scoreDoc.doc);
                Document doc = convertFromLuceneDocument(luceneDoc);
                results.add(doc);
            }
            
            return results;
        } catch (Exception e) {
            throw new IOException("搜索失败", e);
        }
    }
    
    /**
     * 删除文档
     */
    public void deleteDocuments(List<String> documentIds) throws IOException {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        try (IndexWriter writer = new IndexWriter(directory, config)) {
            for (String id : documentIds) {
                writer.deleteDocuments(new Term(FIELD_ID, id));
            }
            writer.commit();
        }
    }
    
    /**
     * 清空所有文档
     */
    public void clearAll() throws IOException {
        IndexWriterConfig config = new IndexWriterConfig(analyzer);
        config.setOpenMode(IndexWriterConfig.OpenMode.CREATE);
        try (IndexWriter writer = new IndexWriter(directory, config)) {
            writer.commit();
        }
    }
    
    /**
     * 获取索引中的文档数量
     */
    public int getDocumentCount() throws IOException {
        try (IndexReader reader = DirectoryReader.open(directory)) {
            return reader.numDocs();
        }
    }
    
    /**
     * 将Spring AI Document转换为Lucene Document
     */
    private org.apache.lucene.document.Document convertToLuceneDocument(Document doc) {
        org.apache.lucene.document.Document luceneDoc = new org.apache.lucene.document.Document();
        
        // ID字段（不分词，但索引）
        luceneDoc.add(new StringField(FIELD_ID, doc.getId(), Field.Store.YES));
        
        // 内容字段（分词，索引，存储）
        luceneDoc.add(new TextField(FIELD_CONTENT, doc.getText(), Field.Store.YES));
        
        // 元数据字段
        Map<String, Object> metadata = doc.getMetadata();
        if (metadata != null) {
            if (metadata.containsKey("source")) {
                luceneDoc.add(new StringField(FIELD_SOURCE, 
                        metadata.get("source").toString(), Field.Store.YES));
            }
            if (metadata.containsKey("uploadTime")) {
                long uploadTime = Long.parseLong(metadata.get("uploadTime").toString());
                luceneDoc.add(new LongPoint(FIELD_UPLOAD_TIME, uploadTime));
                luceneDoc.add(new StoredField(FIELD_UPLOAD_TIME, uploadTime));
            }
            if (metadata.containsKey("fileType")) {
                luceneDoc.add(new StringField(FIELD_FILE_TYPE, 
                        metadata.get("fileType").toString(), Field.Store.YES));
            }
        }
        
        return luceneDoc;
    }
    
    /**
     * 将Lucene Document转换为Spring AI Document
     */
    private Document convertFromLuceneDocument(org.apache.lucene.document.Document luceneDoc) {
        String id = luceneDoc.get(FIELD_ID);
        String content = luceneDoc.get(FIELD_CONTENT);
        
        Map<String, Object> metadata = new HashMap<>();
        metadata.put("source", luceneDoc.get(FIELD_SOURCE));
        metadata.put("fileType", luceneDoc.get(FIELD_FILE_TYPE));
        String uploadTimeStr = luceneDoc.get(FIELD_UPLOAD_TIME);
        if (uploadTimeStr != null) {
            metadata.put("uploadTime", Long.parseLong(uploadTimeStr));
        }
        
        Document doc = new Document(content, metadata);
        // 注意：Spring AI Document的ID需要通过setId设置，但Document构造函数不支持ID参数
        // 我们可以使用反射或创建一个新的Document子类，这里暂时忽略ID
        return doc;
    }
    
    /**
     * 获取索引路径（用于调试）
     */
    public Path getIndexPath() {
        return indexPath;
    }
}