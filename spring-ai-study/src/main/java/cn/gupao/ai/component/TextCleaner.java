package cn.gupao.ai.component;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.Arrays;
import java.util.List;

/**
 * 文本数据清洗组件
 * 
 * 在文档切分前对文本进行清洗，去除不重要的字符和噪声数据
 * 提高文档切分的质量和RAG系统的检索准确性
 */
@Component
public class TextCleaner {

    // 不可见字符和乱码
    private static final Pattern INVISIBLE_CHARS_PATTERN = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F\\x80-\\x9F]");
    
    // 页眉页脚识别模式（页码、文档标题等）
    private static final Pattern HEADER_FOOTER_PATTERN = Pattern.compile(
        "^(?:第\\s*\\d+\\s*[页章节]|\\d+\\s*/\\s*\\d+|Page\\s+\\d+.*|第[一二三四五六七八九十]+[章节篇条]\\s*.*)$",
        Pattern.MULTILINE | Pattern.CASE_INSENSITIVE
    );
    
    // 页码模式（单独的数字行）
    private static final Pattern PAGE_NUMBER_PATTERN = Pattern.compile("^\\s*\\d+\\s*$", Pattern.MULTILINE);
    
    // 特殊符号和商标符号
    private static final Pattern SPECIAL_SYMBOLS_PATTERN = Pattern.compile("[©®™•·◦▪▫►▼▲←→↑↓⇑⇓⇐⇒⇔↔↕↨↻↺↼↽↾↿⇀⇁⇂⇃⇄⇅⇆⇇⇈⇉⇊⇋⇌⇍⇎⇏]");
    
    // 多余空白字符
    private static final Pattern MULTIPLE_SPACES_PATTERN = Pattern.compile("\\s+");
    private static final Pattern MULTIPLE_NEWLINES_PATTERN = Pattern.compile("\\n\\s*\\n+");
    
    // 无意义的短行（少于3个字符，且大部分为非文字字符）
    private static final Pattern MEANINGLESS_SHORT_LINE = Pattern.compile("^[^\\p{L}\\p{N}]{1,3}$", Pattern.MULTILINE);
    
    // URL和邮箱地址
    private static final Pattern URL_EMAIL_PATTERN = Pattern.compile(
        "\\b(?:https?://|ftp://|www\\.)[^\\s<>\"']+|\\b[\\w.%+-]+@[\\w.-]+\\.[A-Za-z]{2,}\\b",
        Pattern.CASE_INSENSITIVE
    );
    
    // 重复的标点符号
    private static final Pattern REPEATED_PUNCTUATION = Pattern.compile("([!?.,;:])\\1{2,}");
    
    // 孤立字母或数字（可能为OCR噪声）
    private static final Pattern ISOLATED_CHARACTERS = Pattern.compile("\\b[\\dA-Za-z]\\b(?!\\.)");
    
    // 中文标点规范化（将英文标点替换为中文标点）
    private static final Pattern ENGLISH_PUNCTUATION_IN_CHINESE = Pattern.compile("([\\u4e00-\\u9fa5])\\.\\s*([\\u4e00-\\u9fa5])");
    
    // 常见的OCR错误模式
    private static final List<Pattern> OCR_ERROR_PATTERNS = Arrays.asList(
        Pattern.compile("l{2,}"),  // 多个'l'可能是'II'的OCR错误
        Pattern.compile("O{2,}"),  // 多个'O'可能是'00'的OCR错误
        Pattern.compile("rn"),     // 'rn'可能是'm'的OCR错误
        Pattern.compile("cl"),     // 'cl'可能是'd'的OCR错误
        Pattern.compile("vv"),     // 'vv'可能是'w'的OCR错误
        Pattern.compile("\\bn\\s*i\\s*c\\s*e\\b", Pattern.CASE_INSENSITIVE)  // 'n i c e'可能是'nice'的OCR错误
    );
    
    // OCR错误替换映射
    private static final String[][] OCR_REPLACEMENTS = {
        {"l", "I"},     // 小写l替换为大写I
        {"O", "0"},     // 大写O替换为数字0
        {"rn", "m"},    // rn替换为m
        {"cl", "d"},    // cl替换为d
        {"vv", "w"},    // vv替换为w
        {" ", ""}       // 空格移除（用于'n i c e' -> 'nice'）
    };
    
    /**
     * 清洗文本数据，去除不重要的字符和噪声
     * 
     * @param text 原始文本
     * @return 清洗后的文本
     */
    public String cleanText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return text;
        }
        
        String cleaned = text;
        
        // 1. 移除不可见字符和乱码
        cleaned = INVISIBLE_CHARS_PATTERN.matcher(cleaned).replaceAll("");
        
        // 2. 修复常见编码问题（替换乱码字符）
        cleaned = cleaned.replaceAll("[\\ufffd�]", "");
        
        // 3. 移除URL和邮箱地址（可选，根据需求保留或移除）
        // cleaned = URL_EMAIL_PATTERN.matcher(cleaned).replaceAll("");
        
        // 4. 修正OCR错误
        cleaned = fixOCRErrors(cleaned);
        
        // 5. 移除特殊符号
        cleaned = SPECIAL_SYMBOLS_PATTERN.matcher(cleaned).replaceAll("");
        
        // 6. 移除页眉页脚和页码行
        cleaned = HEADER_FOOTER_PATTERN.matcher(cleaned).replaceAll("");
        cleaned = PAGE_NUMBER_PATTERN.matcher(cleaned).replaceAll("");
        
        // 7. 移除无意义的短行
        cleaned = MEANINGLESS_SHORT_LINE.matcher(cleaned).replaceAll("");
        
        // 8. 移除孤立字符（可能为噪声）
        cleaned = ISOLATED_CHARACTERS.matcher(cleaned).replaceAll("");
        
        // 9. 规范化标点符号
        cleaned = normalizePunctuation(cleaned);
        
        // 10. 移除重复的标点符号
        cleaned = REPEATED_PUNCTUATION.matcher(cleaned).replaceAll("$1$1");
        
        // 11. 规范化空白字符
        cleaned = normalizeWhitespace(cleaned);
        
        // 12. 移除多余的空行（保留最多一个空行作为段落分隔）
        cleaned = cleaned.replaceAll("\\n{3,}", "\n\n");
        
        return cleaned.trim();
    }
    
    /**
     * 修正常见的OCR识别错误
     */
    private String fixOCRErrors(String text) {
        String fixed = text;
        
        // 应用OCR错误模式替换
        for (String[] replacement : OCR_REPLACEMENTS) {
            fixed = fixed.replace(replacement[0], replacement[1]);
        }
        
        return fixed;
    }
    
    /**
     * 规范化标点符号
     */
    private String normalizePunctuation(String text) {
        String normalized = text;
        
        // 中文文本中的英文句点替换为中文句号
        normalized = ENGLISH_PUNCTUATION_IN_CHINESE.matcher(normalized).replaceAll("$1。$2");
        
        // 将多个连续的相同标点符号减少为一个
        normalized = normalized.replaceAll("([!?.,;:])\\1+", "$1");
        
        // 确保标点符号后紧跟空格（英文）
        normalized = normalized.replaceAll("([.,;:])([A-Za-z])", "$1 $2");
        
        return normalized;
    }
    
    /**
     * 规范化空白字符
     */
    private String normalizeWhitespace(String text) {
        String normalized = text;
        
        // 将多个连续空格替换为单个空格
        normalized = MULTIPLE_SPACES_PATTERN.matcher(normalized).replaceAll(" ");
        
        // 将连续多个换行缩减为最多两个换行（保留段落分隔）
        normalized = MULTIPLE_NEWLINES_PATTERN.matcher(normalized).replaceAll("\n\n");
        
        // 移除行首尾的空白字符
        normalized = normalized.replaceAll("^\\s+|\\s+$", "");
        normalized = normalized.replaceAll("(?m)^\\s+|\\s+$", "");
        
        return normalized;
    }
    
    /**
     * 高级清洗：移除文档特定的噪声（如页眉、页脚、目录等）
     * 
     * @param text 原始文本
     * @param fileName 文件名（用于识别文档类型）
     * @return 清洗后的文本
     */
    public String deepClean(String text, String fileName) {
        String cleaned = cleanText(text);
        
        // 基于文件名的特定清洗规则
        if (fileName != null) {
            String lowerName = fileName.toLowerCase();
            
            // PDF文档的特定清洗
            if (lowerName.endsWith(".pdf")) {
                cleaned = cleanPdfSpecificNoise(cleaned);
            }
            
            // Office文档的特定清洗
            else if (lowerName.matches(".*\\.(doc|docx|xls|xlsx|ppt|pptx)$")) {
                cleaned = cleanOfficeSpecificNoise(cleaned);
            }
        }
        
        return cleaned;
    }
    
    /**
     * 清洗PDF特定的噪声
     */
    private String cleanPdfSpecificNoise(String text) {
        String cleaned = text;
        
        // PDF常见的页眉页脚模式
        String[] pdfNoisePatterns = {
            "机密|保密|内部文件|草稿|草案|最终版",  // 文档状态标记
            "©\\s*\\d{4}",                          // 版权信息
            "报告编号.*|文件编号.*|编号.*",           // 编号信息
            "修订历史|修订记录|版本历史",             // 修订历史
            "第\\s*\\d+\\s*页\\s*共\\s*\\d+\\s*页",  // 页码格式
            "Printed\\s+by.*|打印时间.*",            // 打印信息
            "Author:\\s*.+|Created\\s+by.*",        // 作者信息
            "Confidential|Proprietary|Internal|Draft" // 英文文档状态
        };
        
        for (String pattern : pdfNoisePatterns) {
            cleaned = cleaned.replaceAll("(?mi)" + pattern, "");
        }
        
        return cleaned;
    }
    
    /**
     * 清洗Office文档特定的噪声
     */
    private String cleanOfficeSpecificNoise(String text) {
        String cleaned = text;
        
        // Office文档常见的元数据噪声
        String[] officeNoisePatterns = {
            "Microsoft\\s+Word.*|Microsoft\\s+Excel.*|Microsoft\\s+PowerPoint.*",
            "文件大小.*|创建时间.*|修改时间.*",
            "标题.*|主题.*|作者.*|公司.*",
            "[A-Za-z0-9]{8}-[A-Za-z0-9]{4}-[A-Za-z0-9]{4}-[A-Za-z0-9]{4}-[A-Za-z0-9]{12}", // GUID
            "\\[[A-Za-z0-9\\s]+\\]"  // 方括号内的文本（可能是样式标记）
        };
        
        for (String pattern : officeNoisePatterns) {
            cleaned = cleaned.replaceAll("(?mi)" + pattern, "");
        }
        
        return cleaned;
    }
    
    /**
     * 获取清洗统计信息（用于调试和监控）
     */
    public String getCleaningStats(String original, String cleaned) {
        if (original == null || cleaned == null) {
            return "清洗统计：无数据";
        }
        
        int originalLength = original.length();
        int cleanedLength = cleaned.length();
        int removedChars = originalLength - cleanedLength;
        double removalRate = originalLength > 0 ? (removedChars * 100.0 / originalLength) : 0;
        
        return String.format("清洗统计：原始长度=%d, 清洗后长度=%d, 移除字符=%d, 移除率=%.2f%%",
                originalLength, cleanedLength, removedChars, removalRate);
    }
}