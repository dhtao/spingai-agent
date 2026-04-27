package cn.gupao.ai.service;

import cn.gupao.ai.component.LuceneBm25Service;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class HybridSearchService {

    private final VectorStore vectorStore;
    private final LuceneBm25Service luceneBm25Service;

    public HybridSearchService(VectorStore vectorStore, LuceneBm25Service luceneBm25Service) {
        this.vectorStore = vectorStore;
        this.luceneBm25Service = luceneBm25Service;
    }

    /**
     * 混合检索：向量检索 + BM25检索，使用RRF（Reciprocal Rank Fusion）融合
     * @param query 查询文本
     * @param topK 每种检索方式返回的 topK 数量
     * @param fusionTopK 融合后返回的总数量
     * @return 融合排序后的文档列表
     */
    public List<Document> hybridSearch(String query, int topK, int fusionTopK) {
        // 1. 向量检索
        List<Document> vectorResults = vectorStore.similaritySearch(
                SearchRequest.builder().query(query).topK(topK).build()
        );

        // 2. BM25检索
        List<Document> bm25Results;
        try {
            bm25Results = luceneBm25Service.search(query, topK);
        } catch (IOException e) {
            throw new RuntimeException("BM25检索失败", e);
        }

        // 3. RRF融合
        return reciprocalRankFusion(Arrays.asList(vectorResults, bm25Results), fusionTopK);
    }

    /**
     * 加权混合检索：可以为不同检索方法设置权重
     * @param query 查询文本
     * @param vectorWeight 向量检索权重
     * @param bm25Weight BM25检索权重
     * @param topK 每种检索方式返回的 topK 数量
     * @param fusionTopK 融合后返回的总数量
     * @return 融合排序后的文档列表
     */
    public List<Document> weightedHybridSearch(String query, 
                                               double vectorWeight, 
                                               double bm25Weight, 
                                               int topK, 
                                               int fusionTopK) {
        List<Document> vectorResults = vectorStore.similaritySearch(
                SearchRequest.builder().query(query).topK(topK).build()
        );
        
        List<Document> bm25Results;
        try {
            bm25Results = luceneBm25Service.search(query, topK);
        } catch (IOException e) {
            throw new RuntimeException("BM25检索失败", e);
        }

        // 应用权重
        List<List<Document>> weightedResults = new ArrayList<>();
        weightedResults.add(vectorResults);
        weightedResults.add(bm25Results);

        return weightedReciprocalRankFusion(weightedResults, 
                Arrays.asList(vectorWeight, bm25Weight), fusionTopK);
    }

    /**
     * RRF融合算法
     * @param resultsList 多个检索结果的列表
     * @param k 返回的文档数量
     * @return 融合排序后的文档列表
     */
    private List<Document> reciprocalRankFusion(List<List<Document>> resultsList, int k) {
        Map<String, Double> scoreMap = new HashMap<>();
        int rankListSize = resultsList.size();

        for (List<Document> results : resultsList) {
            for (int rank = 0; rank < results.size(); rank++) {
                Document doc = results.get(rank);
                String docId = doc.getId();
                double rrfScore = 1.0 / (60 + rank + 1); // RRF公式：1/(60 + rank)
                scoreMap.put(docId, scoreMap.getOrDefault(docId, 0.0) + rrfScore);
            }
        }

        // 按分数降序排序
        List<Map.Entry<String, Double>> sortedEntries = scoreMap.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .collect(Collectors.toList());

        // 映射回文档对象
        List<Document> fusedDocs = new ArrayList<>();
        Map<String, Document> allDocs = new HashMap<>();
        resultsList.forEach(results -> results.forEach(doc -> allDocs.putIfAbsent(doc.getId(), doc)));

        for (Map.Entry<String, Double> entry : sortedEntries) {
            if (fusedDocs.size() >= k) break;
            Document doc = allDocs.get(entry.getKey());
            if (doc != null) {
                fusedDocs.add(doc);
            }
        }

        return fusedDocs;
    }

    /**
     * 加权RRF融合算法
     * @param resultsList 多个检索结果的列表
     * @param weights 对应每个检索结果的权重
     * @param k 返回的文档数量
     * @return 融合排序后的文档列表
     */
    private List<Document> weightedReciprocalRankFusion(List<List<Document>> resultsList, 
                                                        List<Double> weights, 
                                                        int k) {
        if (resultsList.size() != weights.size()) {
            throw new IllegalArgumentException("resultsList and weights must have same size");
        }

        Map<String, Double> scoreMap = new HashMap<>();

        for (int i = 0; i < resultsList.size(); i++) {
            List<Document> results = resultsList.get(i);
            double weight = weights.get(i);

            for (int rank = 0; rank < results.size(); rank++) {
                Document doc = results.get(rank);
                String docId = doc.getId();
                double rrfScore = weight * (1.0 / (60 + rank + 1));
                scoreMap.put(docId, scoreMap.getOrDefault(docId, 0.0) + rrfScore);
            }
        }

        // 按分数降序排序
        List<Map.Entry<String, Double>> sortedEntries = scoreMap.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .collect(Collectors.toList());

        // 映射回文档对象
        List<Document> fusedDocs = new ArrayList<>();
        Map<String, Document> allDocs = new HashMap<>();
        resultsList.forEach(results -> results.forEach(doc -> allDocs.putIfAbsent(doc.getId(), doc)));

        for (Map.Entry<String, Double> entry : sortedEntries) {
            if (fusedDocs.size() >= k) break;
            Document doc = allDocs.get(entry.getKey());
            if (doc != null) {
                fusedDocs.add(doc);
            }
        }

        return fusedDocs;
    }

    /**
     * 简单的BM25检索（直接使用Lucene BM25）
     */
    public List<Document> bm25Search(String query, int topK) {
        try {
            return luceneBm25Service.search(query, topK);
        } catch (IOException e) {
            throw new RuntimeException("BM25检索失败", e);
        }
    }

    /**
     * 简单的向量检索
     */
    public List<Document> vectorSearch(String query, int topK) {
        return vectorStore.similaritySearch(
                SearchRequest.builder().query(query).topK(topK).build()
        );
    }
}