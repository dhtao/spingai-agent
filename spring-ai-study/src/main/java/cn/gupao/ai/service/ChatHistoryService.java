package cn.gupao.ai.service;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 聊天历史管理服务
 * 支持多轮对话上下文管理，基于内存存储
 */
@Service
public class ChatHistoryService {
    
    /**
     * 聊天消息记录
     */
    public static class ChatMessage {
        private final String role; // "user", "assistant", "system"
        private final String content;
        private final LocalDateTime timestamp;
        
        public ChatMessage(String role, String content) {
            this.role = role;
            this.content = content;
            this.timestamp = LocalDateTime.now();
        }
        
        public ChatMessage(String role, String content, LocalDateTime timestamp) {
            this.role = role;
            this.content = content;
            this.timestamp = timestamp;
        }
        
        public String getRole() {
            return role;
        }
        
        public String getContent() {
            return content;
        }
        
        public LocalDateTime getTimestamp() {
            return timestamp;
        }
        
        public Message toSpringMessage() {
            switch (role) {
                case "user":
                    return new UserMessage(content);
                case "assistant":
                    return new AssistantMessage(content);
                case "system":
                    return new SystemMessage(content);
                default:
                    return new UserMessage(content);
            }
        }
        
        @Override
        public String toString() {
            return "ChatMessage{" +
                    "role='" + role + '\'' +
                    ", content='" + (content.length() > 50 ? content.substring(0, 50) + "..." : content) + '\'' +
                    ", timestamp=" + timestamp +
                    '}';
        }
    }
    
    /**
     * 聊天会话
     */
    public static class ChatSession {
        private final String sessionId;
        private final LocalDateTime createdAt;
        private List<ChatMessage> messages;
        private int maxMessages = 20; // 默认最大消息数
        
        public ChatSession(String sessionId) {
            this.sessionId = sessionId;
            this.createdAt = LocalDateTime.now();
            this.messages = new ArrayList<>();
        }
        
        public ChatSession(String sessionId, int maxMessages) {
            this(sessionId);
            this.maxMessages = maxMessages;
        }
        
        public String getSessionId() {
            return sessionId;
        }
        
        public LocalDateTime getCreatedAt() {
            return createdAt;
        }
        
        public List<ChatMessage> getMessages() {
            return new ArrayList<>(messages);
        }
        
        /**
         * 添加消息并自动截断历史
         */
        public void addMessage(ChatMessage message) {
            messages.add(message);
            trimHistory();
        }
        
        /**
         * 添加用户消息
         */
        public void addUserMessage(String content) {
            addMessage(new ChatMessage("user", content));
        }
        
        /**
         * 添加助手消息
         */
        public void addAssistantMessage(String content) {
            addMessage(new ChatMessage("assistant", content));
        }
        
        /**
         * 添加系统消息
         */
        public void addSystemMessage(String content) {
            addMessage(new ChatMessage("system", content));
        }
        
        /**
         * 获取最后N条消息
         */
        public List<ChatMessage> getLastMessages(int n) {
            if (n <= 0 || messages.isEmpty()) {
                return Collections.emptyList();
            }
            int start = Math.max(0, messages.size() - n);
            return new ArrayList<>(messages.subList(start, messages.size()));
        }
        
        /**
         * 获取Spring AI格式的消息列表
         */
        public List<Message> getSpringMessages() {
            List<Message> springMessages = new ArrayList<>();
            for (ChatMessage msg : messages) {
                springMessages.add(msg.toSpringMessage());
            }
            return springMessages;
        }
        
        /**
         * 获取最后N条Spring AI格式的消息
         */
        public List<Message> getLastSpringMessages(int n) {
            List<ChatMessage> lastMessages = getLastMessages(n);
            List<Message> springMessages = new ArrayList<>();
            for (ChatMessage msg : lastMessages) {
                springMessages.add(msg.toSpringMessage());
            }
            return springMessages;
        }
        
        /**
         * 获取上下文消息（用于AI模型输入）
         * 返回最后N条消息，确保以用户消息结束
         */
        public List<Message> getContextMessages(int maxContextMessages) {
            List<ChatMessage> lastMessages = getLastMessages(maxContextMessages);
            
            // 如果最后一条消息不是用户消息，我们需要调整以找到合适的上下文
            // 通常我们希望上下文以用户消息结束
            if (!lastMessages.isEmpty() && !"user".equals(lastMessages.get(lastMessages.size() - 1).getRole())) {
                // 向前找最近的一条用户消息
                for (int i = lastMessages.size() - 2; i >= 0; i--) {
                    if ("user".equals(lastMessages.get(i).getRole())) {
                        // 截取到这条用户消息
                        lastMessages = lastMessages.subList(0, i + 1);
                        break;
                    }
                }
                // 如果没找到用户消息，返回空列表
                if (lastMessages.isEmpty() || !"user".equals(lastMessages.get(lastMessages.size() - 1).getRole())) {
                    return Collections.emptyList();
                }
            }
            
            return toSpringMessages(lastMessages);
        }
        
        private List<Message> toSpringMessages(List<ChatMessage> chatMessages) {
            List<Message> springMessages = new ArrayList<>();
            for (ChatMessage msg : chatMessages) {
                springMessages.add(msg.toSpringMessage());
            }
            return springMessages;
        }
        
        /**
         * 截断历史消息，保留最多maxMessages条
         */
        private void trimHistory() {
            if (messages.size() > maxMessages) {
                // 保留最新的消息
                int removeCount = messages.size() - maxMessages;
                messages = new ArrayList<>(messages.subList(removeCount, messages.size()));
            }
        }
        
        /**
         * 清除会话历史
         */
        public void clear() {
            messages.clear();
        }
        
        /**
         * 获取消息数量
         */
        public int size() {
            return messages.size();
        }
        
        /**
         * 检查是否为空
         */
        public boolean isEmpty() {
            return messages.isEmpty();
        }
        
        /**
         * 设置最大消息数
         */
        public void setMaxMessages(int maxMessages) {
            this.maxMessages = maxMessages;
            trimHistory();
        }
    }
    
    // 内存存储：会话ID -> 会话对象
    private final Map<String, ChatSession> sessions = new ConcurrentHashMap<>();
    private final String DEFAULT_SESSION_ID = "default";
    private int defaultMaxMessages = 20; // 默认最大消息数
    
    public ChatHistoryService() {
        // 初始化默认会话
        sessions.put(DEFAULT_SESSION_ID, new ChatSession(DEFAULT_SESSION_ID, defaultMaxMessages));
    }
    
    /**
     * 获取默认会话
     */
    public ChatSession getDefaultSession() {
        return getSession(DEFAULT_SESSION_ID);
    }
    
    /**
     * 获取指定会话，如果不存在则创建
     */
    public ChatSession getSession(String sessionId) {
        return sessions.computeIfAbsent(sessionId, 
                id -> new ChatSession(id, defaultMaxMessages));
    }
    
    /**
     * 创建新会话
     */
    public ChatSession createSession(String sessionId) {
        ChatSession session = new ChatSession(sessionId, defaultMaxMessages);
        sessions.put(sessionId, session);
        return session;
    }
    
    /**
     * 获取或创建会话
     */
    public ChatSession getOrCreateSession(String sessionId) {
        return getSession(sessionId);
    }
    
    /**
     * 删除会话
     */
    public void removeSession(String sessionId) {
        sessions.remove(sessionId);
    }
    
    /**
     * 获取所有会话ID
     */
    public Set<String> getAllSessionIds() {
        return new HashSet<>(sessions.keySet());
    }
    
    /**
     * 添加消息到默认会话
     */
    public void addMessageToDefault(String role, String content) {
        getDefaultSession().addMessage(new ChatMessage(role, content));
    }
    
    /**
     * 添加用户消息到默认会话
     */
    public void addUserMessageToDefault(String content) {
        getDefaultSession().addUserMessage(content);
    }
    
    /**
     * 添加助手消息到默认会话
     */
    public void addAssistantMessageToDefault(String content) {
        getDefaultSession().addAssistantMessage(content);
    }
    
    /**
     * 添加消息到指定会话
     */
    public void addMessageToSession(String sessionId, String role, String content) {
        getSession(sessionId).addMessage(new ChatMessage(role, content));
    }
    
    /**
     * 获取默认会话的消息列表
     */
    public List<ChatMessage> getDefaultMessages() {
        return getDefaultSession().getMessages();
    }
    
    /**
     * 获取默认会话的Spring AI格式消息
     */
    public List<Message> getDefaultSpringMessages() {
        return getDefaultSession().getSpringMessages();
    }
    
    /**
     * 获取默认会话的上下文消息（用于AI模型输入）
     */
    public List<Message> getDefaultContextMessages(int maxContextMessages) {
        return getDefaultSession().getContextMessages(maxContextMessages);
    }
    
    /**
     * 获取默认会话的上下文消息（使用默认的最大消息数）
     */
    public List<Message> getDefaultContextMessages() {
        return getDefaultContextMessages(defaultMaxMessages);
    }
    
    /**
     * 获取指定会话的上下文消息
     */
    public List<Message> getSessionContextMessages(String sessionId, int maxContextMessages) {
        ChatSession session = getSession(sessionId);
        return session.getContextMessages(maxContextMessages);
    }
    
    /**
     * 获取指定会话的历史消息（简化格式，用于前端显示）
     */
    public List<Map<String, Object>> getSessionHistoryForDisplay(String sessionId) {
        ChatSession session = getSession(sessionId);
        List<Map<String, Object>> history = new ArrayList<>();
        
        for (ChatMessage msg : session.getMessages()) {
            Map<String, Object> item = new HashMap<>();
            item.put("role", msg.getRole());
            item.put("content", msg.getContent());
            item.put("timestamp", msg.getTimestamp().toString());
            history.add(item);
        }
        
        return history;
    }
    
    /**
     * 获取默认会话的历史消息（简化格式）
     */
    public List<Map<String, Object>> getDefaultHistoryForDisplay() {
        return getSessionHistoryForDisplay(DEFAULT_SESSION_ID);
    }
    
    /**
     * 获取默认会话的简化历史（仅用户消息，兼容旧API）
     */
    public List<String> getDefaultUserMessages() {
        List<String> userMessages = new ArrayList<>();
        for (ChatMessage msg : getDefaultMessages()) {
            if ("user".equals(msg.getRole())) {
                userMessages.add(msg.getContent());
            }
        }
        return userMessages;
    }
    
    /**
     * 清除默认会话历史
     */
    public void clearDefaultSession() {
        getDefaultSession().clear();
    }
    
    /**
     * 清除指定会话历史
     */
    public void clearSession(String sessionId) {
        ChatSession session = sessions.get(sessionId);
        if (session != null) {
            session.clear();
        }
    }
    
    /**
     * 获取默认会话的消息数量
     */
    public int getDefaultSessionSize() {
        return getDefaultSession().size();
    }
    
    /**
     * 设置默认最大消息数
     */
    public void setDefaultMaxMessages(int maxMessages) {
        this.defaultMaxMessages = maxMessages;
        getDefaultSession().setMaxMessages(maxMessages);
    }
    
    /**
     * 设置会话的最大消息数
     */
    public void setSessionMaxMessages(String sessionId, int maxMessages) {
        ChatSession session = getSession(sessionId);
        session.setMaxMessages(maxMessages);
    }
}