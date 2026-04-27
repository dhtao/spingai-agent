package cn.gupao.ai.controller;

import cn.gupao.ai.service.HybridSearchService;
import cn.gupao.ai.service.PdfParsingService;
import cn.gupao.ai.service.ProgressService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/ai")
public class RagController {
    private final VectorStore vectorStore;
    private final ChatClient chatClient;
    private final PdfParsingService pdfParsingService;
    private final HybridSearchService hybridSearchService;
    private final ProgressService progressService;

    private static List<Message> historyMessages = new ArrayList<>();
    private static final int MAXLENGTH = 10;

    public RagController(VectorStore vectorStore, 
                         ChatClient chatClient,
                         PdfParsingService pdfParsingService,
                         HybridSearchService hybridSearchService,
                         ProgressService progressService) {
        this.vectorStore = vectorStore;
        this.chatClient = chatClient;
        this.pdfParsingService = pdfParsingService;
        this.hybridSearchService = hybridSearchService;
        this.progressService = progressService;
    }

    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> generation(@RequestParam("prompt") String userInput, HttpServletResponse response) {
        response.setCharacterEncoding("UTF-8");

        Flux<String> res = chatClient.prompt()
                .messages(historyMessages)
                .user(userInput)
                .advisors(QuestionAnswerAdvisor
                        .builder(vectorStore)
                        .searchRequest(SearchRequest.builder().build())
                        .build()
                )
                .stream()
                .content();
        historyMessages.add(new UserMessage(userInput));
        if (historyMessages.size() > MAXLENGTH) {
            historyMessages = historyMessages.subList(historyMessages.size() - MAXLENGTH, historyMessages.size());
        }

        return res;
    }

    @GetMapping("/select")
    public List<Document> search(@RequestParam(value = "query", defaultValue = "SpringAIAlibaba") String query,
                                 @RequestParam(value = "topK", defaultValue = "5") int topK) {
        return vectorStore.similaritySearch(SearchRequest.builder().query(query)
                .topK(topK).build());
    }

    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> uploadDocument(@RequestBody Map<String, String> request) {
        String content = request.get("content");
        String fileName = request.get("fileName");
        if (content == null || content.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "内容不能为空"));
        }
        try {
            // 使用 PdfParsingService 处理文本（支持分块和BM25同步）
            List<String> docIds = pdfParsingService.parseAndStoreText(content, fileName);
            return ResponseEntity.ok(Map.of("success", true, "message", "文档上传成功", "ids", docIds));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "上传失败: " + e.getMessage()));
        }
    }

    @PostMapping(value = "/uploadPdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadPdf(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "文件不能为空"));
        }
        try {
            List<String> docIds = pdfParsingService.parseAndStorePdf(file);
            return ResponseEntity.ok(Map.of("success", true, "message", "PDF上传成功", "ids", docIds, "fileName", file.getOriginalFilename()));
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "PDF解析失败: " + e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "上传失败: " + e.getMessage()));
        }
    }

    @GetMapping("/hybrid")
    public ResponseEntity<Map<String, Object>> hybridSearch(
            @RequestParam(value = "query", defaultValue = "SpringAIAlibaba") String query,
            @RequestParam(value = "topK", defaultValue = "5") int topK,
            @RequestParam(value = "fusionTopK", defaultValue = "10") int fusionTopK,
            @RequestParam(value = "vectorWeight", defaultValue = "1.0") double vectorWeight,
            @RequestParam(value = "bm25Weight", defaultValue = "1.0") double bm25Weight) {
        
        try {
            List<Document> results = hybridSearchService.weightedHybridSearch(
                    query, vectorWeight, bm25Weight, topK, fusionTopK);
            
            // 转换为简单格式返回
            List<Map<String, Object>> simplifiedResults = results.stream()
                    .map(doc -> Map.of(
                            "id", doc.getId(),
                            "content", doc.getText(),
                            "metadata", doc.getMetadata(),
                            "score", 0.0 // 如果需要可以计算分数
                    ))
                    .toList();
            
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "query", query,
                    "results", simplifiedResults,
                    "count", results.size()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "混合检索失败: " + e.getMessage()));
        }
    }

    @GetMapping("/hybridSimple")
    public List<Document> hybridSearchSimple(
            @RequestParam(value = "query", defaultValue = "SpringAIAlibaba") String query,
            @RequestParam(value = "topK", defaultValue = "5") int topK,
            @RequestParam(value = "fusionTopK", defaultValue = "10") int fusionTopK) {
        return hybridSearchService.hybridSearch(query, topK, fusionTopK);
    }

    @PostMapping("/syncBm25")
    public ResponseEntity<Map<String, Object>> syncBm25() {
        try {
            pdfParsingService.syncExistingToBm25();
            return ResponseEntity.ok(Map.of("success", true, "message", "BM25索引同步完成"));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "同步失败: " + e.getMessage()));
        }
    }

    @GetMapping("/history")
    public List<String> getHistory() {
        // 返回最近的用户消息内容
        return historyMessages.stream()
                .filter(msg -> msg instanceof UserMessage)
                .map(Message::getText)
                .toList();
    }

    @PostMapping("/clear")
    public ResponseEntity<Map<String, Object>> clearHistory() {
        historyMessages.clear();
        return ResponseEntity.ok(Map.of("success", true, "message", "聊天历史已清除"));
    }

    @GetMapping("/count")
    public ResponseEntity<Map<String, Object>> getDocumentCount() {
        // 通过一个空查询来获取总文档数（注意：这不是最高效的方法，仅用于演示）
        List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder().query("").topK(1000).build());
        return ResponseEntity.ok(Map.of("count", docs.size()));
    }

    /**
     * 异步上传PDF文件（支持进度跟踪）
     */
    @PostMapping(value = "/uploadPdfAsync", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadPdfAsync(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", "文件不能为空"));
        }
        
        try {
            // 创建任务
            String taskId = progressService.createTask(file.getOriginalFilename());
            
            // 异步启动PDF处理
            pdfParsingService.parseAndStorePdfAsync(file, taskId);
            
            return ResponseEntity.ok(Map.of(
                    "success", true, 
                    "message", "PDF上传任务已开始处理", 
                    "taskId", taskId,
                    "fileName", file.getOriginalFilename()
            ));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", "任务创建失败: " + e.getMessage()));
        }
    }

    /**
     * 查询任务进度
     */
    @GetMapping("/task/progress/{taskId}")
    public ResponseEntity<Map<String, Object>> getTaskProgress(@PathVariable String taskId) {
        ProgressService.TaskProgress progress = progressService.getTaskProgress(taskId);
        
        if (progress == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("success", false, "message", "任务不存在"));
        }

        return ResponseEntity.ok(Map.ofEntries(
                Map.entry("success", true),
                Map.entry("taskId", progress.getTaskId()),
                Map.entry("fileName", progress.getFileName()),
                Map.entry("status", progress.getStatus().name()),
                Map.entry("progress", progress.getProgressPercentage()),
                Map.entry("message", progress.getMessage()),
                Map.entry("totalPages", progress.getTotalPages()),
                Map.entry("processedPages", progress.getProcessedPages()),
                Map.entry("totalChunks", progress.getTotalChunks()),
                Map.entry("processedChunks", progress.getProcessedChunks()),
                Map.entry("startTime", progress.getStartTime()),
                Map.entry("duration", progress.getDuration()),
                Map.entry("overallProgress", progress.getOverallProgress())
        ));
    }

    /**
     * 清理旧任务（管理接口）
     */
    @PostMapping("/task/cleanup")
    public ResponseEntity<Map<String, Object>> cleanupTasks() {
        progressService.cleanupOldTasks();
        return ResponseEntity.ok(Map.of("success", true, "message", "旧任务清理完成"));
    }

    /**
     * PDF解析诊断接口（用于排查乱码问题）
     */
    @GetMapping("/diagnose/pdf/{taskId}")
    public ResponseEntity<Map<String, Object>> diagnosePdfProcessing(@PathVariable String taskId) {
        ProgressService.TaskProgress progress = progressService.getTaskProgress(taskId);
        if (progress == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("success", false, "message", "任务不存在"));
        }
        
        // 获取向量存储中该任务相关的文档
        List<Document> docs = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query("")
                        .topK(100)
                        .filterExpression("source == '" + progress.getFileName() + "'")
                        .build()
        );
        
        // 分析文档内容
        List<Map<String, Object>> docAnalysis = docs.stream()
                .map(doc -> {
                    String content = doc.getText();
                    int totalChars = content.length();
                    int chineseChars = (int) content.chars()
                            .filter(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN)
                            .count();
                    int garbageChars = (int) content.chars()
                            .filter(ch -> ch == '�' || ch < 32 && ch != '\n' && ch != '\r' && ch != '\t')
                            .count();
                    
                    return Map.of(
                            "id", doc.getId(),
                            "content_preview", totalChars > 200 ? content.substring(0, 200) + "..." : content,
                            "metadata", doc.getMetadata(),
                            "length", totalChars,
                            "chinese_char_count", chineseChars,
                            "garbage_char_count", garbageChars,
                            "chinese_ratio", totalChars > 0 ? (double) chineseChars / totalChars : 0,
                            "garbage_ratio", totalChars > 0 ? (double) garbageChars / totalChars : 0
                    );
                })
                .toList();
        
        // 总体统计
        Map<String, Object> stats = Map.of(
                "total_documents", docAnalysis.size(),
                "avg_chinese_ratio", docAnalysis.stream()
                        .mapToDouble(d -> (double) d.get("chinese_ratio"))
                        .average()
                        .orElse(0),
                "avg_garbage_ratio", docAnalysis.stream()
                        .mapToDouble(d -> (double) d.get("garbage_ratio"))
                        .average()
                        .orElse(0),
                "total_chinese_chars", docAnalysis.stream()
                        .mapToInt(d -> (int) d.get("chinese_char_count"))
                        .sum(),
                "total_garbage_chars", docAnalysis.stream()
                        .mapToInt(d -> (int) d.get("garbage_char_count"))
                        .sum()
        );
        
        return ResponseEntity.ok(Map.of(
                "success", true,
                "task", Map.of(
                        "taskId", progress.getTaskId(),
                        "fileName", progress.getFileName(),
                        "status", progress.getStatus().name(),
                        "message", progress.getMessage(),
                        "totalPages", progress.getTotalPages(),
                        "totalChunks", progress.getTotalChunks()
                ),
                "documents", docAnalysis,
                "statistics", stats,
                "diagnosis", analyzeDiagnosis(docAnalysis, stats)
        ));
    }
    
    private String analyzeDiagnosis(List<Map<String, Object>> docs, Map<String, Object> stats) {
        double avgGarbageRatio = (double) stats.get("avg_garbage_ratio");
        double avgChineseRatio = (double) stats.get("avg_chinese_ratio");
        
        if (avgGarbageRatio > 0.1) {
            return "⚠️ 高乱码率检测 (" + String.format("%.1f%%", avgGarbageRatio * 100) + 
                   ")。建议：1) 检查PDF是否为扫描件，2) 尝试OCR版本，3) 确认PDF编码格式";
        } else if (avgChineseRatio < 0.01 && docs.size() > 0) {
            return "⚠️ 中文内容极少 (" + String.format("%.1f%%", avgChineseRatio * 100) + 
                   ")。可能原因：1) PDF提取失败，2) 文档非中文，3) 编码转换问题";
        } else if (avgChineseRatio > 0.1 && avgGarbageRatio < 0.05) {
            return "✅ 文本提取良好。中文比例：" + String.format("%.1f%%", avgChineseRatio * 100) + 
                   "，乱码率：" + String.format("%.1f%%", avgGarbageRatio * 100);
        } else {
            return "📊 文本质量中等。建议进一步优化PDF解析参数";
        }
    }
}
