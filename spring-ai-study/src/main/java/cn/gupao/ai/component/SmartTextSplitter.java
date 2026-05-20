package cn.gupao.ai.component;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TextSplitter;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能文档分块器
 * 
 * 实现更智能的文档分块策略，包括：
 * 1. 基于段落的分块（双换行符）
 * 2. 基于标题的分块（检测Markdown标题和中文标题）
 * 3. 基于语义的分块（按句子边界）
 * 4. 最大token限制（估计）
 * 5. 重叠窗口保留上下文
 * 
 * 内部使用 TokenTextSplitter 作为后备，确保块大小符合token限制。
 */
@Component
public class SmartTextSplitter {

    // 内部token分块器，用于最终的分块大小控制
    private final TokenTextSplitter tokenSplitter;
    
    // 分块参数（与token分块器保持一致）
    private final int maxTokensPerChunk;
    private final int chunkOverlap;
    private final int minChunkSize;
    private final int maxChunkSize;
    private final boolean keepSeparator;
    
    // 估计每个中文字符约等于2个token（粗略估计）
    private static final int TOKENS_PER_CHINESE_CHAR = 2;
    private static final int TOKENS_PER_ENGLISH_CHAR = 1;
    
    // 正则表达式模式
    private static final Pattern PARAGRAPH_PATTERN = Pattern.compile("\\n\\s*\\n");
    private static final Pattern SENTENCE_PATTERN = Pattern.compile("[。！？.!?]+\\s*");
    private static final Pattern TITLE_PATTERN = Pattern.compile("^(#+\\s+.+|第[一二三四五六七八九十]+[章节篇条].+)$", Pattern.MULTILINE);
    private static final Pattern MARKDOWN_HEADER_PATTERN = Pattern.compile("^#{1,6}\\s+.+$", Pattern.MULTILINE);
    private static final Pattern CHINESE_HEADER_PATTERN = Pattern.compile("^第[一二三四五六七八九十]+[章节篇条].+$", Pattern.MULTILINE);
    
    /**
     * 默认构造函数，使用合理的默认值
     */
    public SmartTextSplitter() {
        this(500, 100, 10, 10000, true);
    }
    
    /**
     * 完整参数构造函数
     * @param maxTokensPerChunk 每个分块的最大token数
     * @param chunkOverlap 分块之间的重叠token数
     * @param minChunkSize 最小分块字符数
     * @param maxChunkSize 最大分块字符数
     * @param keepSeparator 是否保留分隔符
     */
    public SmartTextSplitter(int maxTokensPerChunk, int chunkOverlap, 
                             int minChunkSize, int maxChunkSize, boolean keepSeparator) {
        this.maxTokensPerChunk = maxTokensPerChunk;
        this.chunkOverlap = chunkOverlap;
        this.minChunkSize = minChunkSize;
        this.maxChunkSize = maxChunkSize;
        this.keepSeparator = keepSeparator;
        
        // 初始化内部token分块器（参数保持一致）
        this.tokenSplitter = new TokenTextSplitter(maxTokensPerChunk, chunkOverlap, 
                                                   minChunkSize, maxChunkSize, keepSeparator);
    }
    
    public List<Document> apply(List<Document> documents) {
        List<Document> allChunks = new ArrayList<>();
        for (Document doc : documents) {
            // 首先进行智能分块
            List<Document> smartChunks = splitDocument(doc);
            
            // 对每个智能块，如果仍然太大，使用token分块器进一步分割
            for (Document smartChunk : smartChunks) {
                if (estimateTokenCount(smartChunk.getText()) <= maxTokensPerChunk) {
                    // 块大小合适，直接添加
                    allChunks.add(smartChunk);
                } else {
                    // 块太大，使用token分块器进一步分割
                    List<Document> tokenChunks = tokenSplitter.apply(List.of(smartChunk));
                    allChunks.addAll(tokenChunks);
                }
            }
        }
        return allChunks;
    }
    
    /**
     * 分割单个文档（智能分块）
     */
    private List<Document> splitDocument(Document document) {
        String text = document.getText();
        List<String> segments = new ArrayList<>();
        
        // 1. 首先尝试按标题分割
        List<String> titleSegments = splitByTitles(text);
        if (titleSegments.size() > 1) {
            // 如果成功按标题分割，进一步处理每个标题段
            for (String segment : titleSegments) {
                segments.addAll(refineSegments(segment));
            }
        } else {
            // 2. 如果没有标题，按段落分割
            segments.addAll(splitByParagraphs(text));
        }
        
        // 3. 将分段转换为文档块
        List<Document> chunks = new ArrayList<>();
        for (String segment : segments) {
            // 如果分段仍然太长，按句子分割
            if (estimateTokenCount(segment) > maxTokensPerChunk) {
                List<String> sentenceSegments = splitBySentences(segment);
                processSegments(sentenceSegments, document.getMetadata(), chunks);
            } else {
                // 如果分段大小合适，直接创建文档块
                if (segment.length() >= minChunkSize) {
                    Document chunk = new Document(segment, document.getMetadata());
                    chunks.add(chunk);
                }
            }
        }
        
        // 4. 应用滑动窗口确保块大小不超过限制
        List<Document> finalChunks = applySlidingWindow(chunks);
        
        return finalChunks;
    }
    
    /**
     * 按标题分割文本
     */
    private List<String> splitByTitles(String text) {
        List<String> segments = new ArrayList<>();
        Matcher matcher = TITLE_PATTERN.matcher(text);
        
        int lastEnd = 0;
        String currentSegment = "";
        
        while (matcher.find()) {
            int titleStart = matcher.start();
            if (titleStart > lastEnd) {
                // 添加标题前的文本（如果有）
                String beforeTitle = text.substring(lastEnd, titleStart).trim();
                if (!beforeTitle.isEmpty()) {
                    if (currentSegment.isEmpty()) {
                        currentSegment = beforeTitle;
                    } else {
                        currentSegment += "\n\n" + beforeTitle;
                    }
                }
                
                // 保存当前段（如果非空）
                if (!currentSegment.isEmpty()) {
                    segments.add(currentSegment);
                    currentSegment = "";
                }
            }
            
            // 从标题开始新段
            String title = matcher.group();
            currentSegment = title + "\n";
            
            lastEnd = matcher.end();
        }
        
        // 添加最后一段
        if (lastEnd < text.length()) {
            String remaining = text.substring(lastEnd).trim();
            if (!remaining.isEmpty()) {
                if (currentSegment.isEmpty()) {
                    currentSegment = remaining;
                } else {
                    currentSegment += "\n\n" + remaining;
                }
            }
        }
        
        if (!currentSegment.isEmpty()) {
            segments.add(currentSegment);
        }
        
        // 如果没有找到标题，返回整个文本作为单个段
        if (segments.isEmpty()) {
            segments.add(text);
        }
        
        return segments;
    }
    
    /**
     * 按段落分割文本
     */
    private List<String> splitByParagraphs(String text) {
        List<String> paragraphs = new ArrayList<>();
        String[] parts = PARAGRAPH_PATTERN.split(text);
        
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }
        
        // 如果没有找到段落分隔符，按句子分割
        if (paragraphs.size() <= 1) {
            return splitBySentences(text);
        }
        
        return paragraphs;
    }
    
    /**
     * 按句子分割文本
     */
    private List<String> splitBySentences(String text) {
        List<String> sentences = new ArrayList<>();
        String[] parts = SENTENCE_PATTERN.split(text);
        
        // 保留分隔符（如果需要）
        if (keepSeparator) {
            Matcher matcher = SENTENCE_PATTERN.matcher(text);
            int lastEnd = 0;
            
            while (matcher.find()) {
                int sentenceEnd = matcher.end();
                String sentence = text.substring(lastEnd, sentenceEnd).trim();
                if (!sentence.isEmpty()) {
                    sentences.add(sentence);
                }
                lastEnd = sentenceEnd;
            }
            
            // 添加最后一句（如果有）
            if (lastEnd < text.length()) {
                String lastSentence = text.substring(lastEnd).trim();
                if (!lastSentence.isEmpty()) {
                    sentences.add(lastSentence);
                }
            }
        } else {
            for (String part : parts) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    sentences.add(trimmed);
                }
            }
        }
        
        return sentences;
    }
    
    /**
     * 优化分段，确保大小合适
     */
    private List<String> refineSegments(String segment) {
        List<String> refined = new ArrayList<>();
        int tokenCount = estimateTokenCount(segment);
        
        if (tokenCount <= maxTokensPerChunk) {
            refined.add(segment);
            return refined;
        }
        
        // 如果太大，尝试按段落分割
        List<String> paragraphs = splitByParagraphs(segment);
        for (String paragraph : paragraphs) {
            int paraTokenCount = estimateTokenCount(paragraph);
            if (paraTokenCount <= maxTokensPerChunk) {
                refined.add(paragraph);
            } else {
                // 如果段落仍然太大，按句子分割
                List<String> sentences = splitBySentences(paragraph);
                refined.addAll(mergeSentences(sentences));
            }
        }
        
        return refined;
    }
    
    /**
     * 合并句子直到达到合适的大小
     */
    private List<String> mergeSentences(List<String> sentences) {
        List<String> merged = new ArrayList<>();
        StringBuilder currentChunk = new StringBuilder();
        int currentTokens = 0;
        
        for (String sentence : sentences) {
            int sentenceTokens = estimateTokenCount(sentence);
            
            if (currentTokens + sentenceTokens <= maxTokensPerChunk) {
                // 添加到当前块
                if (currentChunk.length() > 0) {
                    currentChunk.append(" ");
                }
                currentChunk.append(sentence);
                currentTokens += sentenceTokens;
            } else {
                // 保存当前块并开始新块
                if (currentChunk.length() > 0) {
                    merged.add(currentChunk.toString());
                }
                currentChunk = new StringBuilder(sentence);
                currentTokens = sentenceTokens;
            }
        }
        
        // 添加最后一个块
        if (currentChunk.length() > 0) {
            merged.add(currentChunk.toString());
        }
        
        return merged;
    }
    
    /**
     * 处理分段并添加到文档块列表
     */
    private void processSegments(List<String> segments, 
                                java.util.Map<String, Object> metadata, 
                                List<Document> chunks) {
        for (String segment : segments) {
            if (segment.length() >= minChunkSize && segment.length() <= maxChunkSize) {
                Document chunk = new Document(segment, metadata);
                chunks.add(chunk);
            }
        }
    }
    
    /**
     * 应用滑动窗口确保块大小不超过限制
     */
    private List<Document> applySlidingWindow(List<Document> chunks) {
        List<Document> windowedChunks = new ArrayList<>();
        
        for (Document chunk : chunks) {
            String text = chunk.getText();
            int tokenCount = estimateTokenCount(text);
            
            if (tokenCount <= maxTokensPerChunk) {
                windowedChunks.add(chunk);
            } else {
                // 文本太长，使用滑动窗口分割
                List<String> windows = createSlidingWindows(text, tokenCount);
                for (String window : windows) {
                    Document windowChunk = new Document(window, chunk.getMetadata());
                    windowedChunks.add(windowChunk);
                }
            }
        }
        
        return windowedChunks;
    }
    
    /**
     * 创建滑动窗口
     */
    private List<String> createSlidingWindows(String text, int totalTokens) {
        List<String> windows = new ArrayList<>();
        int estimatedCharsPerToken = 2; // 粗略估计
        
        int windowSizeChars = maxTokensPerChunk * estimatedCharsPerToken;
        int overlapChars = chunkOverlap * estimatedCharsPerToken;
        int stepSize = Math.max(1, windowSizeChars - overlapChars);
        
        for (int start = 0; start < text.length(); start += stepSize) {
            int end = Math.min(start + windowSizeChars, text.length());
            String window = text.substring(start, end);
            
            // 确保窗口以句子边界结束（如果可能）
            if (end < text.length()) {
                int lastSentenceEnd = findLastSentenceBoundary(window);
                if (lastSentenceEnd > windowSizeChars / 2) {
                    window = window.substring(0, lastSentenceEnd);
                    start -= (windowSizeChars - lastSentenceEnd); // 调整步长
                }
            }
            
            if (window.length() >= minChunkSize) {
                windows.add(window);
            }
            
            if (end == text.length()) {
                break;
            }
        }
        
        return windows;
    }
    
    /**
     * 查找最后一个句子边界
     */
    private int findLastSentenceBoundary(String text) {
        Matcher matcher = SENTENCE_PATTERN.matcher(text);
        int lastBoundary = -1;
        
        while (matcher.find()) {
            lastBoundary = matcher.end();
        }
        
        return lastBoundary != -1 ? lastBoundary : text.length();
    }
    
    /**
     * 估计文本的token数量（粗略估计）
     */
    private int estimateTokenCount(String text) {
        // 简单估计：中文字符每个约2个token，英文字符每个约1个token
        int chineseChars = 0;
        int englishChars = 0;
        
        for (char c : text.toCharArray()) {
            if (isChineseCharacter(c)) {
                chineseChars++;
            } else if (Character.isLetterOrDigit(c) || Character.isWhitespace(c) || c == '.' || c == ',' || c == ';' || c == ':' || c == '!' || c == '?') {
                englishChars++;
            }
        }
        
        return chineseChars * TOKENS_PER_CHINESE_CHAR + englishChars * TOKENS_PER_ENGLISH_CHAR;
    }
    
    /**
     * 判断字符是否为中文字符
     */
    private boolean isChineseCharacter(char c) {
        Character.UnicodeScript script = Character.UnicodeScript.of(c);
        return script == Character.UnicodeScript.HAN;
    }
}