package cn.gupao.ai.service;

import cn.gupao.ai.component.LuceneBm25Service;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.ai.document.Document;
import cn.gupao.ai.component.SmartTextSplitter;
import cn.gupao.ai.component.TextCleaner;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Set;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Service
public class PdfParsingService {

    private final VectorStore vectorStore;
    private final LuceneBm25Service luceneBm25Service;
    private final ProgressService progressService;
    private final SmartTextSplitter textSplitter;
    private final TextCleaner textCleaner;

    public PdfParsingService(VectorStore vectorStore, LuceneBm25Service luceneBm25Service, ProgressService progressService, SmartTextSplitter textSplitter, TextCleaner textCleaner) {
        this.vectorStore = vectorStore;
        this.luceneBm25Service = luceneBm25Service;
        this.progressService = progressService;
        this.textSplitter = textSplitter;
        this.textCleaner = textCleaner;
    }

    /**
     * 分批添加文档到向量存储（DashScope embedding API 限制每批最多10条）
     */
    private void addToVectorStoreInBatches(List<Document> documents) {
        int batchSize = 10;
        
        for (int i = 0; i < documents.size(); i += batchSize) {
            int end = Math.min(i + batchSize, documents.size());
            List<Document> batch = documents.subList(i, end);
            vectorStore.add(batch);
            
            // 可选：添加短暂延迟，避免请求过快
            if (end < documents.size()) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("批次添加被中断", e);
                }
            }
        }
    }

    /**
     * 分批添加文档到BM25索引（避免单批过大）
     */
    private void indexToBm25InBatches(List<Document> documents) throws IOException {
        int batchSize = 10;
        for (int i = 0; i < documents.size(); i += batchSize) {
            int end = Math.min(i + batchSize, documents.size());
            List<Document> batch = documents.subList(i, end);
            luceneBm25Service.indexDocuments(batch);
        }
    }

    /**
     * 解析PDF文件并存储到向量数据库和BM25索引
     */
    public List<String> parseAndStorePdf(MultipartFile file) throws IOException {
        // 保存临时文件
        Path tempFile = Files.createTempFile("uploaded-pdf-", ".pdf");
        Files.copy(file.getInputStream(), tempFile, StandardCopyOption.REPLACE_EXISTING);

        try {
            // 使用PDFBox解析PDF（Tika暂时禁用）
            List<Document> documents = parsePdfWithPdfBox(tempFile, file.getOriginalFilename());
            
            // 对文档进行分块（如果页面内容过长）
            List<Document> splitDocuments = textSplitter.apply(documents);
            
            // 添加元数据
            for (Document doc : splitDocuments) {
                Map<String, Object> metadata = doc.getMetadata();
                metadata.put("source", file.getOriginalFilename());
                metadata.put("fileType", "pdf");
                metadata.put("uploadTime", System.currentTimeMillis());
            }
            
            // 存储到向量数据库
            addToVectorStoreInBatches(splitDocuments);
            // 存储到BM25索引
            indexToBm25InBatches(splitDocuments);
            
            // 返回文档ID列表
            return splitDocuments.stream()
                    .map(Document::getId)
                    .toList();
        } finally {
            // 清理临时文件
            Files.deleteIfExists(tempFile);
        }
    }

    /**
     * 异步解析PDF文件并存储（支持进度跟踪）
     * 返回任务ID，前端可通过任务ID查询进度
     */
    @Async
    public CompletableFuture<String> parseAndStorePdfAsync(MultipartFile file, String taskId) {
        try {
            progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.PROCESSING, "开始解析PDF");
            
            // 保存临时文件
            Path tempFile = Files.createTempFile("uploaded-pdf-", ".pdf");
            Files.copy(file.getInputStream(), tempFile, StandardCopyOption.REPLACE_EXISTING);

            try {
                // 使用PDFBox解析PDF（带进度跟踪）
                List<Document> documents = parsePdfWithPdfBoxWithProgress(tempFile, file.getOriginalFilename(), taskId);
                
                // 对文档进行分块（如果页面内容过长）
                progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.PROCESSING, "正在分块处理文本");
                List<Document> splitDocuments = textSplitter.apply(documents);
                
                // 更新分块进度
                progressService.updateChunkProgress(taskId, splitDocuments.size(), 0);
                
                // 添加元数据
                for (Document doc : splitDocuments) {
                    Map<String, Object> metadata = doc.getMetadata();
                    metadata.put("source", file.getOriginalFilename());
                    metadata.put("fileType", "pdf");
                    metadata.put("uploadTime", System.currentTimeMillis());
                }
                
                // 存储到向量数据库（分批处理，带进度）
                progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.PROCESSING, "正在存储到向量数据库");
                addToVectorStoreInBatchesWithProgress(splitDocuments, taskId);
                
                // 存储到BM25索引（分批处理，带进度）
                progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.PROCESSING, "正在构建BM25索引");
                indexToBm25InBatchesWithProgress(splitDocuments, taskId);
                
                // 返回文档ID列表（通过任务进度获取）
                List<String> docIds = splitDocuments.stream()
                        .map(Document::getId)
                        .toList();
                
                progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.COMPLETED, 
                        String.format("PDF处理完成，共%d个文档块", docIds.size()));
                
                return CompletableFuture.completedFuture(taskId);
            } finally {
                // 清理临时文件
                Files.deleteIfExists(tempFile);
            }
        } catch (Exception e) {
            progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.FAILED, 
                    "PDF处理失败: " + e.getMessage());
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * 使用PDFBox解析PDF文件，每页作为一个文档
     */
    private List<Document> parsePdfWithPdfBox(Path pdfFile, String fileName) throws IOException {
        List<Document> documents = new ArrayList<>();
        try (PDDocument document = PDDocument.load(pdfFile.toFile(), MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true); // 按位置排序，可能改善文本提取
            
            // 优化文本提取设置（针对中文PDF）
            stripper.setLineSeparator("\n");
            stripper.setPageEnd("\n--- 下一页 ---\n");
            stripper.setShouldSeparateByBeads(true);
            
            int pageCount = document.getNumberOfPages();
            
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                
                // 清理和规范化文本
                if (pageText != null) {
                    // 使用文本清洗组件进行深度清洗
                    pageText = textCleaner.cleanText(pageText);
                    
                    // 尝试修复常见编码问题（GB2312/GBK -> UTF-8转义）
                    if (pageText.contains("�") || pageText.matches(".*[\\x80-\\xFF].*")) {
                        try {
                            // 尝试多种编码转换
                            String gbkText = new String(pageText.getBytes("ISO-8859-1"), "GBK");
                            // 如果转换后乱码减少，使用转换后的文本
                            if (gbkText.chars().filter(ch -> ch == '�').count() < pageText.chars().filter(ch -> ch == '�').count()) {
                                pageText = gbkText;
                                // 对转换后的文本再次清洗
                                pageText = textCleaner.cleanText(pageText);
                            }
                        } catch (Exception e) {
                            // 编码转换失败，保持原样
                            System.out.println("编码转换失败: " + e.getMessage());
                        }
                    }
                    
                    if (!pageText.isEmpty()) {
                        // 记录详细日志
                        System.out.println("PDF解析诊断 - 文件: " + fileName + 
                                         ", 页码: " + page + 
                                         ", 字符数: " + pageText.length() + 
                                         ", 前100字符: " + 
                                         (pageText.length() > 100 ? pageText.substring(0, 100).replaceAll("[\\n\\r]", " ") : pageText));
                        
                        // 检查文本内容是否包含可见中文字符
                        int chineseCharCount = (int) pageText.chars()
                                .filter(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN)
                                .count();
                        
                        if (chineseCharCount == 0 && pageText.length() > 50) {
                            System.out.println("警告：页面 " + page + " 可能未正确提取中文字符");
                        }
                        
                        Document doc = new Document(pageText, Map.of(
                                "source", fileName,
                                "fileType", "pdf",
                                "page", page,
                                "totalPages", pageCount,
                                "chars", pageText.length(),
                                "hasChinese", chineseCharCount > 0
                        ));
                        documents.add(doc);
                    } else {
                        System.out.println("PDF提取警告 - 文件名: " + fileName + ", 页码: " + page + ", 清理后内容为空");
                    }
                } else {
                    System.out.println("PDF提取警告 - 文件名: " + fileName + ", 页码: " + page + ", 原始内容为null");
                }
            }
        }
        return documents;
    }

    /**
     * 使用PDFBox解析PDF文件（带进度跟踪）
     */
    private List<Document> parsePdfWithPdfBoxWithProgress(Path pdfFile, String fileName, String taskId) throws IOException {
        List<Document> documents = new ArrayList<>();
        try (PDDocument document = PDDocument.load(pdfFile.toFile(), MemoryUsageSetting.setupTempFileOnly())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            
            // 优化文本提取设置（针对中文PDF）
            stripper.setLineSeparator("\n");
            stripper.setPageEnd("\n--- 下一页 ---\n");
            stripper.setShouldSeparateByBeads(true);
            
            int pageCount = document.getNumberOfPages();
            
            // 更新总页数
            progressService.updatePageProgress(taskId, pageCount, 0);
            
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                
                // 清理和规范化文本
                if (pageText != null) {
                    // 使用文本清洗组件进行深度清洗
                    pageText = textCleaner.cleanText(pageText);
                    
                    // 尝试修复常见编码问题（GB2312/GBK -> UTF-8转义）
                    if (pageText.contains("�") || pageText.matches(".*[\\x80-\\xFF].*")) {
                        try {
                            String gbkText = new String(pageText.getBytes("ISO-8859-1"), "GBK");
                            if (gbkText.chars().filter(ch -> ch == '�').count() < pageText.chars().filter(ch -> ch == '�').count()) {
                                pageText = gbkText;
                                // 对转换后的文本再次清洗
                                pageText = textCleaner.cleanText(pageText);
                            }
                        } catch (Exception e) {
                            // 编码转换失败，保持原样
                        }
                    }
                    
                    if (!pageText.isEmpty()) {
                        // 检查文本内容是否包含可见中文字符
                        int chineseCharCount = (int) pageText.chars()
                                .filter(ch -> Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN)
                                .count();
                        
                        Document doc = new Document(pageText, Map.of(
                                "source", fileName,
                                "fileType", "pdf",
                                "page", page,
                                "totalPages", pageCount,
                                "chars", pageText.length(),
                                "hasChinese", chineseCharCount > 0
                        ));
                        documents.add(doc);
                        
                        // 输出诊断信息（前3页和每5页）
                        if (page <= 3 || page % 5 == 0) {
                            String preview = pageText.length() > 100 ? pageText.substring(0, 100).replaceAll("[\\n\\r]", " ") : pageText;
                            System.out.println("PDF解析进度 - 文件: " + fileName + 
                                             ", 页码: " + page + "/" + pageCount + 
                                             ", 字符: " + pageText.length() +
                                             ", 中文: " + chineseCharCount + 
                                             ", 预览: " + preview);
                        }
                    }
                }
                
                // 更新页面处理进度
                progressService.updatePageProgress(taskId, pageCount, page);
                progressService.updateTaskStatus(taskId, ProgressService.TaskStatus.PROCESSING, 
                        String.format("正在解析PDF页面 %d/%d (共%d字符)", page, pageCount, 
                                pageText != null ? pageText.length() : 0));
                
                // 每处理5页短暂休息，避免CPU占用过高
                if (page % 5 == 0) {
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("PDF解析被中断", e);
                    }
                }
            }
        }
        return documents;
    }

    /**
     * 分批添加文档到向量存储（带进度跟踪）
     */
    private void addToVectorStoreInBatchesWithProgress(List<Document> documents, String taskId) {
        int batchSize = 10;
        int processedChunks = 0;
        
        for (int i = 0; i < documents.size(); i += batchSize) {
            int end = Math.min(i + batchSize, documents.size());
            List<Document> batch = documents.subList(i, end);
            vectorStore.add(batch);
            
            processedChunks += batch.size();
            progressService.updateChunkProgress(taskId, documents.size(), processedChunks);
            
            // 可选：添加短暂延迟，避免请求过快
            if (end < documents.size()) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("批次添加被中断", e);
                }
            }
        }
    }

    /**
     * 分批添加文档到BM25索引（带进度跟踪）
     */
    private void indexToBm25InBatchesWithProgress(List<Document> documents, String taskId) throws IOException {
        int batchSize = 10;
        int processedChunks = 0;
        
        for (int i = 0; i < documents.size(); i += batchSize) {
            int end = Math.min(i + batchSize, documents.size());
            List<Document> batch = documents.subList(i, end);
            luceneBm25Service.indexDocuments(batch);
            
            processedChunks += batch.size();
            progressService.updateChunkProgress(taskId, documents.size(), processedChunks);
        }
    }

    /**
     * 使用Tika解析PDF文件（更强大的解析，支持多种编码和格式）
     * 暂未使用，依赖已禁用
     */
    private List<Document> parsePdfWithTika(Path pdfFile, String fileName) throws IOException {
        List<Document> documents = new ArrayList<>();
        try (InputStream inputStream = Files.newInputStream(pdfFile)) {
            AutoDetectParser parser = new AutoDetectParser();
            BodyContentHandler handler = new BodyContentHandler(209715200); // 限制最大200MB字符数
            Metadata metadata = new Metadata();
            ParseContext context = new ParseContext();
            
            parser.parse(inputStream, handler, metadata, context);
            String fullText = handler.toString();
            
            if (fullText != null && !fullText.trim().isEmpty()) {
                // Tika通常提取整个文档，按页面分割可能不直接
                // 简单地将整个文本作为一个文档（后续会分块）
                System.out.println("Tika提取调试 - 文件名: " + fileName + ", 文本长度: " + fullText.length());
                String preview = fullText.length() > 200 ? fullText.substring(0, 200) + "..." : fullText;
                System.out.println("预览: " + preview);
                
                Document doc = new Document(fullText, Map.of(
                        "source", fileName,
                        "fileType", "pdf",
                        "page", -1, // Tika不提供分页信息
                        "totalPages", -1
                ));
                documents.add(doc);
            } else {
                System.out.println("Tika提取调试 - 文件名: " + fileName + ", 内容为空");
            }
        } catch (Exception e) {
            throw new IOException("Tika解析PDF失败: " + e.getMessage(), e);
        }
        return documents;
    }

    /**
     * 解析文本内容并存储到向量数据库和BM25索引（支持长文本分块）
     */
    public List<String> parseAndStoreText(String content, String fileName) {
        // 创建文档前进行数据清洗
        content = textCleaner.cleanText(content);
        Document document = new Document(content, Map.of(
                "source", fileName != null ? fileName : "manual_input",
                "fileType", "text",
                "uploadTime", System.currentTimeMillis()
        ));
        
        // 分块
        List<Document> splitDocuments = textSplitter.apply(List.of(document));
        
        // 存储到向量数据库
        addToVectorStoreInBatches(splitDocuments);
        // 存储到BM25索引
        try {
            indexToBm25InBatches(splitDocuments);
        } catch (IOException e) {
            throw new RuntimeException("BM25索引失败", e);
        }
        
        return splitDocuments.stream()
                .map(Document::getId)
                .toList();
    }
    
    /**
     * 将现有向量存储中的文档同步到BM25索引
     * 注意：此方法可能会消耗大量资源，建议在初始化时调用
     */
    public void syncExistingToBm25() {
        // 获取向量存储中的所有文档（这里使用一个空查询获取全部文档，可能效率不高）
        List<Document> allDocs = vectorStore.similaritySearch(
                org.springframework.ai.vectorstore.SearchRequest.builder()
                        .query("")
                        .topK(10000) // 假设文档数量不超过10000
                        .build()
        );
        
        if (!allDocs.isEmpty()) {
            try {
                // 清除BM25现有索引
                luceneBm25Service.clearAll();
                // 添加新文档
                indexToBm25InBatches(allDocs);
            } catch (IOException e) {
                throw new RuntimeException("BM25同步失败", e);
            }
        }
    }

    /**
     * 通用文档解析入口点，支持多种格式（PDF、Word、Excel、PPT、文本等）
     * 目前支持：pdf, txt, text, md, csv, json, xml, html, htm, 
     * doc, docx, xls, xlsx, ppt, pptx, odt, rtf
     * 其他格式将抛出异常
     */
    public List<String> parseAndStoreDocument(MultipartFile file) throws IOException {
        String fileName = file.getOriginalFilename();
        String extension = getFileExtension(fileName).toLowerCase();
        
        // 检查支持的文件格式
        Set<String> supportedFormats = Set.of("pdf", "txt", "text", "md", "csv", "json", "xml", "html", "htm", 
                "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "rtf");
        if (!supportedFormats.contains(extension)) {
            throw new IOException("不支持的文件格式: " + extension + "。当前支持: " + String.join(", ", supportedFormats));
        }
        
        // 保存临时文件
        Path tempFile = Files.createTempFile("uploaded-doc-", "." + extension);
        Files.copy(file.getInputStream(), tempFile, StandardCopyOption.REPLACE_EXISTING);

        try {
            List<Document> documents;
            
            // 根据文件类型选择不同的解析器
            if (extension.equals("pdf")) {
                // PDF使用PDFBox（支持分页和进度跟踪）
                documents = parsePdfWithPdfBox(tempFile, fileName);
            } else if (Set.of("txt", "text", "md", "csv", "json", "xml", "html", "htm").contains(extension)) {
                // 纯文本文件直接读取内容
                String content = Files.readString(tempFile, java.nio.charset.StandardCharsets.UTF_8);
                // 数据清洗
                content = textCleaner.cleanText(content);
                Document document = new Document(content, Map.of(
                        "source", fileName,
                        "fileType", extension,
                        "uploadTime", System.currentTimeMillis()
                ));
                documents = List.of(document);
            } else {
                // Office文档和其他格式使用Tika解析
                documents = parseDocumentWithTika(tempFile, fileName);
            }
            
            // 对文档进行分块（如果内容过长）
            List<Document> splitDocuments = textSplitter.apply(documents);
            
            // 添加元数据
            for (Document doc : splitDocuments) {
                Map<String, Object> metadata = doc.getMetadata();
                metadata.put("source", fileName);
                metadata.put("fileType", extension);
                metadata.put("uploadTime", System.currentTimeMillis());
            }
            
            // 存储到向量数据库
            addToVectorStoreInBatches(splitDocuments);
            // 存储到BM25索引
            indexToBm25InBatches(splitDocuments);
            
            // 返回文档ID列表
            return splitDocuments.stream()
                    .map(Document::getId)
                    .toList();
        } finally {
            // 清理临时文件
            Files.deleteIfExists(tempFile);
        }
    }

    /**
     * 使用Tika解析任意文档格式（Word、Excel、PPT、文本等）
     */
    private List<Document> parseDocumentWithTika(Path documentFile, String fileName) throws IOException {
        List<Document> documents = new ArrayList<>();
        try (InputStream inputStream = Files.newInputStream(documentFile)) {
            AutoDetectParser parser = new AutoDetectParser();
            BodyContentHandler handler = new BodyContentHandler(209715200); // 限制最大200MB字符数
            Metadata metadata = new Metadata();
            ParseContext context = new ParseContext();
            
            parser.parse(inputStream, handler, metadata, context);
            String fullText = handler.toString();
            
            if (fullText != null && !fullText.trim().isEmpty()) {
                // 数据清洗
                fullText = textCleaner.cleanText(fullText);
                
                // Tika提取整个文档文本（清洗后）
                System.out.println("Tika文档提取 - 文件名: " + fileName + ", 清洗后文本长度: " + fullText.length());
                String preview = fullText.length() > 200 ? fullText.substring(0, 200) + "..." : fullText;
                System.out.println("预览: " + preview);
                
                Document doc = new Document(fullText, Map.of(
                        "source", fileName,
                        "fileType", getFileExtension(fileName).toLowerCase(),
                        "page", -1, // Tika不提供分页信息
                        "totalPages", -1
                ));
                documents.add(doc);
            } else {
                System.out.println("Tika文档提取 - 文件名: " + fileName + ", 内容为空");
            }
        } catch (Exception e) {
            throw new IOException("Tika解析文档失败: " + e.getMessage(), e);
        }
        return documents;
    }

    /**
     * 获取文件扩展名（不带点）
     */
    private String getFileExtension(String fileName) {
        if (fileName == null || !fileName.contains(".")) {
            return "txt";
        }
        return fileName.substring(fileName.lastIndexOf(".") + 1);
    }

    
}