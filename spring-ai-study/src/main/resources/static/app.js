// API 基础 URL
const API_BASE = window.location.origin + '/ai';
let isStreaming = false;
let currentStreamController = null;
let selectedPdfFile = null;
let selectedOfficeFile = null;
let currentTaskId = null;
let progressInterval = null;

// 用户认证
let currentUser = null;

// 添加全局调试标志
console.log('App.js loaded successfully - version v5 (with auth)');

// DOM 元素
const docCountEl = document.getElementById('docCount');
const clearHistoryBtn = document.getElementById('clearHistoryBtn');
const docContentEl = document.getElementById('docContent');
const fileInputEl = document.getElementById('fileInput');
const fileNameEl = document.getElementById('fileName');
const uploadBtn = document.getElementById('uploadBtn');
const uploadPdfBtn = document.getElementById('uploadPdfBtn');
const uploadResultEl = document.getElementById('uploadResult');
const searchQueryEl = document.getElementById('searchQuery');
const searchTopKEl = document.getElementById('searchTopK');
const searchBtn = document.getElementById('searchBtn');
const searchResultsEl = document.getElementById('searchResults');
const historyListEl = document.getElementById('historyList');
const chatMessagesEl = document.getElementById('chatMessages');
const userInputEl = document.getElementById('userInput');
const sendBtn = document.getElementById('sendBtn');
const streamStatusEl = document.getElementById('streamStatus');
const apiStatusEl = document.querySelector('#apiStatus .status-indicator');

// 用户认证相关元素
const userActionsEl = document.getElementById('userActions');
const userLoggedInEl = document.getElementById('userLoggedIn');
const currentUserEl = document.getElementById('currentUser');
const welcomeTextEl = document.getElementById('welcomeText');
const userMenuBtn = document.getElementById('userMenuBtn');
const userDropdown = document.getElementById('userDropdown');
const profileLink = document.getElementById('profileLink');
const logoutLink = document.getElementById('logoutLink');

// 初始化
document.addEventListener('DOMContentLoaded', function() {
    console.log('DOMContentLoaded: App initialization started');
    console.log('API_BASE:', API_BASE);
    
    loadUserInfo(); // 加载用户信息
    loadDocumentCount();
    loadChatHistory();
    checkApiStatus();
    
    // 设置事件监听器
    clearHistoryBtn.addEventListener('click', clearHistory);
    uploadBtn.addEventListener('click', uploadDocument);
    document.getElementById('uploadPdfBtn').addEventListener('click', uploadPdfDocumentAsync);
    fileInputEl.addEventListener('change', handleFileSelect);
    searchBtn.addEventListener('click', performSearch);
    sendBtn.addEventListener('click', sendMessage);
    userInputEl.addEventListener('keydown', function(e) {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            sendMessage();
        }
    });
    
    // 添加示例搜索提示
    searchQueryEl.placeholder = "例如: SpringAIAlibaba, RAG, 向量数据库";
    
    // 每隔30秒更新文档计数
    setInterval(loadDocumentCount, 30000);
    
    console.log('DOMContentLoaded: App initialization completed');
});

// 检查 API 状态
async function checkApiStatus() {
    try {
        const response = await fetch(`${API_BASE}/select?query=test&topK=1`);
        if (response.ok) {
            apiStatusEl.textContent = "正常";
            apiStatusEl.className = "status-indicator healthy";
        } else {
            throw new Error('API 响应异常');
        }
    } catch (error) {
        apiStatusEl.textContent = "异常";
        apiStatusEl.className = "status-indicator error";
    }
}

// 加载文档数量
async function loadDocumentCount() {
    try {
        const response = await fetch(`${API_BASE}/count`);
        if (response.ok) {
            const data = await response.json();
            docCountEl.textContent = `知识库文档: ${data.count} 条`;
        }
    } catch (error) {
        docCountEl.textContent = '加载失败';
        console.error('加载文档数量失败:', error);
    }
}

// 加载聊天历史
async function loadChatHistory() {
    try {
        // 首先尝试新的完整历史端点
        const response = await fetch(`${API_BASE}/history/full`);
        if (response.ok) {
            const data = await response.json();
            if (data.success && data.history) {
                updateHistoryListFull(data.history);
                return;
            }
        }
        // 如果新端点失败，回退到旧端点
        console.log('完整历史端点不可用，使用旧端点');
        await loadChatHistoryLegacy();
    } catch (error) {
        console.error('加载完整聊天历史失败:', error);
        // 回退到旧端点
        await loadChatHistoryLegacy();
    }
}

// 加载旧版聊天历史（仅用户消息）
async function loadChatHistoryLegacy() {
    try {
        const response = await fetch(`${API_BASE}/history`);
        if (response.ok) {
            const history = await response.json();
            updateHistoryListLegacy(history);
        }
    } catch (error) {
        console.error('加载旧版聊天历史失败:', error);
    }
}

// 更新历史列表（旧版，仅用户消息）
function updateHistoryListLegacy(history) {
    historyListEl.innerHTML = '';
    
    if (history.length === 0) {
        historyListEl.innerHTML = '<p class="empty">暂无历史记录</p>';
        return;
    }
    
    // 只显示最近10条
    const recentHistory = history.slice(-10).reverse();
    
    recentHistory.forEach(text => {
        const item = document.createElement('div');
        item.className = 'history-item';
        item.textContent = text.length > 50 ? text.substring(0, 50) + '...' : text;
        item.title = text;
        item.addEventListener('click', () => {
            userInputEl.value = text;
            userInputEl.focus();
        });
        historyListEl.appendChild(item);
    });
}

// 更新历史列表（完整版，包含所有角色）
function updateHistoryListFull(history) {
    historyListEl.innerHTML = '';
    
    if (history.length === 0) {
        historyListEl.innerHTML = '<p class="empty">暂无历史记录</p>';
        return;
    }
    
    // 只显示最近10条消息
    const recentHistory = history.slice(-10).reverse();
    
    recentHistory.forEach(msg => {
        const item = document.createElement('div');
        item.className = `history-item history-role-${msg.role}`;
        
        // 创建图标
        const icon = msg.role === 'user' ? 'fas fa-user' : 
                     msg.role === 'assistant' ? 'fas fa-robot' : 
                     'fas fa-cog';
        
        // 格式化时间
        const timestamp = msg.timestamp ? new Date(msg.timestamp).toLocaleTimeString([], {hour: '2-digit', minute:'2-digit'}) : '';
        
        // 截取内容预览
        const content = msg.content || '';
        const preview = content.length > 40 ? content.substring(0, 40) + '...' : content;
        
        item.innerHTML = `
            <div class="history-item-header">
                <i class="${icon}"></i>
                <span class="history-role">${msg.role === 'user' ? '您' : (msg.role === 'assistant' ? 'AI' : '系统')}</span>
                ${timestamp ? `<span class="history-time">${timestamp}</span>` : ''}
            </div>
            <div class="history-content">${escapeHtml(preview)}</div>
        `;
        
        item.title = `${msg.role === 'user' ? '您' : (msg.role === 'assistant' ? 'AI' : '系统')}: ${content}`;
        item.addEventListener('click', () => {
            // 如果是用户消息，填充到输入框
            if (msg.role === 'user') {
                userInputEl.value = content;
                userInputEl.focus();
            }
        });
        
        historyListEl.appendChild(item);
    });
}

// 清除历史
async function clearHistory() {
    if (!confirm('确定要清除聊天历史吗？')) return;
    
    try {
        const response = await protectedFetch(`${API_BASE}/clear`, {
            method: 'POST'
        });
        
        if (response.ok) {
            showNotification('聊天历史已清除', 'success');
            loadChatHistory();
            // 清空聊天界面
            chatMessagesEl.innerHTML = '';
            addWelcomeMessage();
        } else {
            throw new Error('清除失败');
        }
    } catch (error) {
        showNotification('清除历史失败: ' + error.message, 'error');
    }
}

// 处理文件选择
function handleFileSelect(e) {
    const file = e.target.files[0];
    if (!file) return;
    
    // 检查文件类型
    const fileName = file.name.toLowerCase();
    const isPdfFile = fileName.endsWith('.pdf');
    const allowedTextExtensions = ['.txt', '.text', '.md', '.csv', '.json', '.xml', '.html', '.htm'];
    const allowedOfficeExtensions = ['.doc', '.docx', '.xls', '.xlsx', '.ppt', '.pptx', '.odt', '.rtf'];
    const isTextFile = allowedTextExtensions.some(ext => fileName.endsWith(ext));
    const isOfficeFile = allowedOfficeExtensions.some(ext => fileName.endsWith(ext));
    
    fileNameEl.textContent = file.name;
    
    if (isPdfFile) {
        // PDF文件：存储文件并提示使用异步上传
        selectedPdfFile = file;
        selectedOfficeFile = null;
        docContentEl.value = `[PDF文件] ${file.name} (${(file.size / 1024 / 1024).toFixed(2)} MB)\n\n提示：此文件为PDF格式，建议使用"异步上传PDF"按钮进行上传，以避免页面卡顿并获取上传进度。`;
        docContentEl.readOnly = true;
        showNotification(`已选择PDF文件: ${file.name} (${(file.size / 1024 / 1024).toFixed(2)} MB)。建议使用异步上传。`, 'warning');
    } else if (isTextFile) {
        // 文本文件：正常读取
        selectedPdfFile = null;
        selectedOfficeFile = null;
        docContentEl.readOnly = false;
        
        const reader = new FileReader();
        reader.onload = function(event) {
            docContentEl.value = event.target.result;
        };
        reader.onerror = function() {
            showNotification('文件读取失败，请确保是文本文件', 'error');
            fileInputEl.value = '';
            fileNameEl.textContent = '未选择文件';
            docContentEl.value = '';
        };
        reader.readAsText(file, 'UTF-8');
    } else if (isOfficeFile) {
        // Office文档：存储文件，提示使用通用上传
        selectedPdfFile = null;
        selectedOfficeFile = file;
        docContentEl.value = `[Office文档] ${file.name} (${(file.size / 1024 / 1024).toFixed(2)} MB)\n\n提示：此文件为Office格式（Word/Excel/PPT等），可以使用"上传到知识库"按钮进行上传。系统将自动解析文档内容。`;
        docContentEl.readOnly = true;
        showNotification(`已选择Office文档: ${file.name}。可以使用"上传到知识库"按钮上传。`, 'info');
    } else {
        // 其他格式文件（可能不支持）
        selectedPdfFile = null;
        selectedOfficeFile = null;
        docContentEl.value = `[其他格式文件] ${file.name}\n\n注意：当前支持PDF、文本文件以及Office文档（Word、Excel、PPT等）。其他格式可能无法正确解析。`;
        docContentEl.readOnly = true;
        showNotification('建议上传文本文件、PDF文件或Office文档（.doc, .docx, .xls, .xlsx, .ppt, .pptx, .odt, .rtf）。', 'warning');
    }
}

// 上传文档
async function uploadDocument() {
    // 检查是否为PDF文件（提示使用异步上传）
    if (selectedPdfFile) {
        showNotification('检测到PDF文件，建议使用"异步上传PDF"按钮，以获得更好的上传体验和进度跟踪。', 'warning', uploadResultEl);
        uploadPdfBtn.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
        // 高亮PDF上传按钮
        uploadPdfBtn.style.boxShadow = '0 0 0 3px rgba(59, 130, 246, 0.5)';
        setTimeout(() => {
            uploadPdfBtn.style.boxShadow = '';
        }, 3000);
        return;
    }
    
    // 检查是否为Office文档
    if (selectedOfficeFile) {
        const file = selectedOfficeFile;
        // 检查文件大小（限制200MB）
        const maxSize = 200 * 1024 * 1024;
        if (file.size > maxSize) {
            showNotification(`文件大小超过限制 (${(file.size / 1024 / 1024).toFixed(2)} MB > 200 MB)。请压缩或分割文件。`, 'error', uploadResultEl);
            return;
        }
        
        uploadBtn.disabled = true;
        uploadBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> 上传中...';
        
        try {
            const formData = new FormData();
            formData.append('file', file);
            
            const response = await protectedFetch(`${API_BASE}/uploadDocument`, {
                method: 'POST',
                body: formData
            });
            
            const data = await response.json();
            
            if (data.success) {
                showNotification('Office文档上传成功！', 'success', uploadResultEl);
                docContentEl.value = '';
                fileInputEl.value = '';
                fileNameEl.textContent = '未选择文件';
                selectedOfficeFile = null;
                loadDocumentCount();
            } else {
                throw new Error(data.message || '上传失败');
            }
        } catch (error) {
            showNotification('Office文档上传失败: ' + error.message, 'error', uploadResultEl);
        } finally {
            uploadBtn.disabled = false;
            uploadBtn.innerHTML = '<i class="fas fa-cloud-upload-alt"></i> 上传到知识库';
        }
        return;
    }
    
    // 否则，处理文本内容上传
    const content = docContentEl.value.trim();
    if (!content) {
        showNotification('请输入或选择文件内容', 'error', uploadResultEl);
        return;
    }
    
    // 获取文件名（如果选择了文件）
    let fileName = 'manual_input';
    if (fileInputEl.files && fileInputEl.files[0]) {
        fileName = fileInputEl.files[0].name;
    }
    
    uploadBtn.disabled = true;
    uploadBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> 上传中...';
    
    try {
        const response = await protectedFetch(`${API_BASE}/upload`, {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({ 
                content,
                fileName: fileName
            })
        });
        
        const data = await response.json();
        
        if (data.success) {
            showNotification('文档上传成功！', 'success', uploadResultEl);
            docContentEl.value = '';
            fileInputEl.value = '';
            fileNameEl.textContent = '未选择文件';
            loadDocumentCount();
        } else {
            throw new Error(data.message || '上传失败');
        }
    } catch (error) {
        showNotification('上传失败: ' + error.message, 'error', uploadResultEl);
    } finally {
        uploadBtn.disabled = false;
        uploadBtn.innerHTML = '<i class="fas fa-cloud-upload-alt"></i> 上传到知识库';
    }
}

// 执行搜索
async function performSearch() {
    const query = searchQueryEl.value.trim();
    if (!query) {
        showNotification('请输入搜索关键词', 'error');
        return;
    }
    
    const topK = parseInt(searchTopKEl.value) || 5;
    
    searchBtn.disabled = true;
    searchBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> 搜索中...';
    searchResultsEl.innerHTML = '<p class="empty">搜索中...</p>';
    
    try {
        const response = await fetch(`${API_BASE}/select?query=${encodeURIComponent(query)}&topK=${topK}`);
        
        if (response.ok) {
            const documents = await response.json();
            displaySearchResults(documents);
        } else {
            throw new Error('搜索失败');
        }
    } catch (error) {
        searchResultsEl.innerHTML = `<div class="result error">搜索失败: ${error.message}</div>`;
    } finally {
        searchBtn.disabled = false;
        searchBtn.innerHTML = '<i class="fas fa-search"></i> 搜索';
    }
}

// 显示搜索结果
function displaySearchResults(documents) {
    searchResultsEl.innerHTML = '';
    
    if (!documents || documents.length === 0) {
        searchResultsEl.innerHTML = '<p class="empty">未找到相关文档</p>';
        return;
    }
    
    documents.forEach((doc, index) => {
        const item = document.createElement('div');
        item.className = 'result-item';
        
        const score = doc.metadata?.similarityScore || 0;
        const scorePercent = Math.round(score * 100);
        
        let content = doc.content;
        if (content.length > 300) {
            content = content.substring(0, 300) + '...';
        }
        
        item.innerHTML = `
            <div class="score">相关度: ${scorePercent}%</div>
            <div class="content">${escapeHtml(content)}</div>
            <div class="meta">ID: ${doc.id.substring(0, 8)}...</div>
        `;
        
        searchResultsEl.appendChild(item);
    });
}

// 发送消息
async function sendMessage() {
    console.log('sendMessage called');
    const message = userInputEl.value.trim();
    console.log('User message:', message);
    if (!message || isStreaming) return;
    
    // 添加用户消息到界面
    addMessageToChat(message, 'user');
    userInputEl.value = '';
    
    // 添加AI消息占位符
    const aiMessageId = 'ai-' + Date.now();
    console.log('AI message ID:', aiMessageId);
    addMessageToChat('思考中...', 'ai', aiMessageId);
    
    // 开始流式响应
    console.log('Starting streamAIResponse...');
    await streamAIResponse(message, aiMessageId);
    console.log('sendMessage completed');
}

// 流式获取AI响应
async function streamAIResponse(prompt, messageId) {
    isStreaming = true;
    currentStreamController = new AbortController();
    const signal = currentStreamController.signal;
    
    updateStreamStatus(true);
    sendBtn.disabled = true;
    
    try {
        const response = await fetch(`${API_BASE}/chat?prompt=${encodeURIComponent(prompt)}`, {
            signal,
            headers: {
                'Accept': 'text/event-stream'
            }
        });
        
        if (!response.ok || !response.body) {
            throw new Error('请求失败');
        }
        
        const reader = response.body.getReader();
        const decoder = new TextDecoder('utf-8');
        let aiMessageEl = document.getElementById(messageId);
        let fullText = '';
        let buffer = '';
        
        while (true) {
            const { done, value } = await reader.read();
            if (done) break;
            
            const chunk = decoder.decode(value, { stream: true });
            buffer += chunk;
            
            // 添加调试日志
            console.log('Raw chunk:', chunk);
            console.log('Buffer before processing:', buffer);
            
            // 尝试多种解析策略
            let processed = false;
            
            // 策略1：处理标准SSE格式（每行data:开头）
            const lines = buffer.split('\n');
            if (lines.length > 1) {
                // 保留最后一行可能不完整
                buffer = lines.pop() || '';
                
                for (const line of lines) {
                    console.log('Processing line (strategy 1):', line);
                    if (line.startsWith('data:')) {
                        let content = line.substring(5).trim();
                        if (content === '') continue;
                        fullText += content;
                        processed = true;
                    }
                }
            }
            
            // 策略2：如果策略1没有处理，尝试直接清理所有"data:"前缀
            if (!processed && buffer.includes('data:')) {
                console.log('Using strategy 2: direct cleanup');
                // 移除所有"data:"前缀并拼接内容
                let cleaned = buffer.replace(/data:\s*/g, '');
                if (cleaned.trim() !== '') {
                    fullText += cleaned;
                }
                buffer = ''; // 清空缓冲区，因为我们已经处理完了
            } else if (!processed && buffer.trim() !== '') {
                // 策略3：如果缓冲区没有"data:"前缀但也不是空的，直接使用
                console.log('Using strategy 3: raw text');
                fullText += buffer;
                buffer = '';
            }
            
            // 更新AI消息
            if (fullText && aiMessageEl) {
                console.log('Updating UI with text:', fullText);
                aiMessageEl.querySelector('.text').innerHTML = renderMarkdown(fullText);
                // 滚动到底部
                aiMessageEl.scrollIntoView({ behavior: 'smooth', block: 'end' });
            }
        }
        
        console.log('Final buffer:', buffer);
        // 处理剩余的缓冲区
        if (buffer.trim() !== '') {
            // 最后的清理：移除任何剩余的"data:"前缀
            let cleaned = buffer.replace(/data:\s*/g, '');
            if (cleaned.trim() !== '') {
                fullText += cleaned;
                console.log('Final cleanup added:', cleaned);
                if (aiMessageEl) {
                    aiMessageEl.querySelector('.text').innerHTML = renderMarkdown(fullText);
                }
            }
        }
        
        // 加载更新后的历史记录
        loadChatHistory();
        
    } catch (error) {
        if (error.name === 'AbortError') {
            console.log('请求被中止');
        } else {
            console.error('流式请求失败:', error);
            updateAIMessage(messageId, '抱歉，回答生成失败，请重试。');
        }
    } finally {
        isStreaming = false;
        currentStreamController = null;
        updateStreamStatus(false);
        sendBtn.disabled = false;
    }
}

// 中止当前流
function abortCurrentStream() {
    if (currentStreamController) {
        currentStreamController.abort();
        currentStreamController = null;
        isStreaming = false;
        updateStreamStatus(false);
        sendBtn.disabled = false;
    }
}

// 更新流状态显示
function updateStreamStatus(streaming) {
    if (streaming) {
        streamStatusEl.textContent = 'AI 正在思考...';
        streamStatusEl.className = 'stream-status streaming';
    } else {
        streamStatusEl.textContent = '';
        streamStatusEl.className = 'stream-status';
    }
}

// 添加消息到聊天界面
function addMessageToChat(text, sender, id = null) {
    const messageEl = document.createElement('div');
    messageEl.className = `message ${sender}`;
    if (id) messageEl.id = id;
    
    const avatarIcon = sender === 'user' ? 'fas fa-user' : 'fas fa-robot';
    const senderName = sender === 'user' ? '您' : 'AI 助手';
    
    messageEl.innerHTML = `
        <div class="avatar"><i class="${avatarIcon}"></i></div>
        <div class="content">
            <div class="sender">${senderName}</div>
            <div class="text">${sender === 'ai' ? renderMarkdown(text) : escapeHtml(text)}</div>
        </div>
    `;
    
    chatMessagesEl.appendChild(messageEl);
    chatMessagesEl.scrollTop = chatMessagesEl.scrollHeight;
    
    // 如果是欢迎消息，特殊处理
    if (sender === 'ai' && text === '思考中...') {
        return;
    }
}

// 添加欢迎消息
function addWelcomeMessage() {
    const welcomeEl = document.createElement('div');
    welcomeEl.className = 'message welcome';
    welcomeEl.innerHTML = `
        <div class="avatar"><i class="fas fa-robot"></i></div>
        <div class="content">
            <div class="sender">AI 助手</div>
            <div class="text">您好！我是您的个人知识库助手。我已经加载了关于 Spring AI Alibaba 的知识，您可以向我提问相关问题，或者上传更多文档扩展知识库。</div>
        </div>
    `;
    chatMessagesEl.appendChild(welcomeEl);
}

// 更新AI消息内容
function updateAIMessage(messageId, newText) {
    const messageEl = document.getElementById(messageId);
    if (messageEl) {
        const textEl = messageEl.querySelector('.text');
        if (textEl) {
            textEl.innerHTML = renderMarkdown(newText);
        }
    }
}

// 显示通知
function showNotification(message, type, container = null) {
    const notification = document.createElement('div');
    notification.className = `result ${type}`;
    notification.textContent = message;
    
    if (container) {
        container.innerHTML = '';
        container.appendChild(notification);
    } else {
        // 全局通知可以添加到页面顶部
        const existing = document.querySelector('.global-notification');
        if (existing) existing.remove();
        
        notification.className += ' global-notification';
        notification.style.position = 'fixed';
        notification.style.top = '20px';
        notification.style.right = '20px';
        notification.style.zIndex = '1000';
        notification.style.maxWidth = '300px';
        document.body.appendChild(notification);
        
        setTimeout(() => {
            if (notification.parentNode) {
                notification.parentNode.removeChild(notification);
            }
        }, 5000);
    }
}

// 转义HTML特殊字符
function escapeHtml(text) {
    const div = document.createElement('div');
    div.textContent = text;
    return div.innerHTML;
}

// 渲染Markdown为安全的HTML
function renderMarkdown(text) {
    // 检查marked和DOMPurify是否可用
    if (typeof marked === 'undefined' || typeof DOMPurify === 'undefined') {
        console.warn('marked或DOMPurify未加载，回退到转义HTML');
        return escapeHtml(text);
    }
    try {
        // 使用marked解析Markdown（启用GFM和智能标点）
        const options = {
            gfm: true,
            breaks: true,
            headerIds: true,
            mangle: false,
            sanitize: false, // 我们会用DOMPurify进行净化
            smartLists: true,
            smartypants: true,
            xhtml: false
        };
        const rawHtml = marked.parse(text, options);
        // 使用DOMPurify净化HTML
        const cleanHtml = DOMPurify.sanitize(rawHtml);
        return cleanHtml;
    } catch (error) {
        console.error('Markdown渲染失败:', error);
        return escapeHtml(text);
    }
}

// 异步上传PDF文档
async function uploadPdfDocumentAsync() {
    if (!selectedPdfFile) {
        showNotification('请先选择一个PDF文件', 'error');
        return;
    }
    
    const file = selectedPdfFile;
    const uploadPdfBtn = document.getElementById('uploadPdfBtn');
    
    // 检查文件大小 (限制200MB)
    const maxSize = 200 * 1024 * 1024; // 200MB
    if (file.size > maxSize) {
        showNotification(`文件大小超过限制 (${(file.size / 1024 / 1024).toFixed(2)} MB > 200 MB)。请压缩或分割文件。`, 'error');
        return;
    }
    
    uploadPdfBtn.disabled = true;
    uploadPdfBtn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> 准备上传...';
    
    try {
        // 显示进度条
        showUploadProgress(file.name, file.size);
        
        const formData = new FormData();
        formData.append('file', file);
        
        // 开始记录上传时间
        const uploadStartTime = Date.now();
        const uploadStartSize = 0;
        
        // 发送异步上传请求
        const response = await protectedFetch(`${API_BASE}/uploadPdfAsync`, {
            method: 'POST',
            body: formData
        });
        
        const data = await response.json();
        
        if (!data.success) {
            throw new Error(data.message || '上传任务创建失败');
        }
        
        currentTaskId = data.taskId;
        showNotification(`PDF上传任务已开始处理 (任务ID: ${data.taskId})`, 'success');
        
        // 开始轮询进度
        startProgressPolling(data.taskId, file.name, uploadStartTime, file.size);
        
    } catch (error) {
        console.error('PDF上传失败:', error);
        showNotification('PDF上传失败: ' + error.message, 'error');
        hideUploadProgress();
        uploadPdfBtn.disabled = false;
        uploadPdfBtn.innerHTML = '<i class="fas fa-file-upload"></i> 异步上传PDF';
    }
}

// 显示上传进度条
function showUploadProgress(filename, filesize) {
    const progressEl = document.getElementById('uploadProgress');
    document.getElementById('progressFilename').textContent = filename;
    document.getElementById('progressStatus').textContent = '正在准备上传...';
    document.getElementById('progressPercentage').textContent = '0%';
    document.getElementById('progressFill').style.width = '0%';
    document.getElementById('progressMessage').textContent = `文件大小: ${(filesize / 1024 / 1024).toFixed(2)} MB`;
    
    // 重置阶段状态
    ['stageParse', 'stageVector', 'stageBm25'].forEach(stageId => {
        const stageEl = document.getElementById(stageId);
        stageEl.className = 'stage';
    });
    
    progressEl.style.display = 'block';
    
    // 滚动到进度条位置
    progressEl.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
}

// 隐藏上传进度条
function hideUploadProgress() {
    const progressEl = document.getElementById('uploadProgress');
    progressEl.style.display = 'none';
    if (progressInterval) {
        clearInterval(progressInterval);
        progressInterval = null;
    }
    currentTaskId = null;
    // 清除已选择的PDF文件，允许重新选择
    selectedPdfFile = null;
    // 恢复文本区域为可编辑状态
    docContentEl.readOnly = false;
}

// 更新进度UI
function updateProgressUI(progress) {
    const overallProgress = progress.overallProgress || progress.progress || 0;
    const percentage = Math.round(overallProgress * 100);
    
    document.getElementById('progressFill').style.width = `${percentage}%`;
    document.getElementById('progressPercentage').textContent = `${percentage}%`;
    document.getElementById('progressStatus').textContent = progress.status === 'COMPLETED' ? '处理完成' : 
                                                           progress.status === 'FAILED' ? '处理失败' : '处理中...';
    
    // 更新阶段状态
    updateProgressStages(progress);
    
    // 更新消息
    const message = progress.message || '正在处理...';
    document.getElementById('progressMessage').textContent = message;
    
    // 更新统计信息
    const stats = [];
    if (progress.totalPages > 0) {
        stats.push(`页面: ${progress.processedPages}/${progress.totalPages}`);
    }
    if (progress.totalChunks > 0) {
        stats.push(`分块: ${progress.processedChunks}/${progress.totalChunks}`);
    }
    if (progress.duration) {
        stats.push(`耗时: ${Math.round(progress.duration / 1000)}秒`);
    }
    
    // 更新剩余时间估计
    if (progress.status === 'PROCESSING' && percentage > 0 && percentage < 100) {
        const startTime = progress.startTime || Date.now();
        const elapsed = Date.now() - startTime;
        const estimatedTotal = elapsed / (percentage / 100);
        const remaining = Math.max(0, (estimatedTotal - elapsed) / 1000);
        document.getElementById('progressTime').textContent = `剩余时间: ${Math.round(remaining)}秒`;
    } else {
        document.getElementById('progressTime').textContent = '';
    }
}

// 更新进度阶段
function updateProgressStages(progress) {
    const stages = ['stageParse', 'stageVector', 'stageBm25'];
    
    // 根据消息判断当前阶段
    const message = progress.message || '';
    let currentStageIndex = 0;
    
    if (message.includes('解析PDF') || message.includes('正在分块')) {
        currentStageIndex = 0; // 解析阶段
    } else if (message.includes('向量数据库') || message.includes('向量存储')) {
        currentStageIndex = 1; // 向量存储阶段
    } else if (message.includes('BM25') || message.includes('索引')) {
        currentStageIndex = 2; // BM25索引阶段
    }
    
    // 更新阶段状态
    stages.forEach((stageId, index) => {
        const stageEl = document.getElementById(stageId);
        if (index < currentStageIndex) {
            stageEl.className = 'stage completed';
        } else if (index === currentStageIndex) {
            stageEl.className = 'stage active';
        } else {
            stageEl.className = 'stage';
        }
    });
}

// 开始轮询进度
function startProgressPolling(taskId, filename, startTime, fileSize) {
    if (progressInterval) {
        clearInterval(progressInterval);
    }
    
    const uploadPdfBtn = document.getElementById('uploadPdfBtn');
    let lastUpdateTime = startTime;
    let lastProgress = 0;
    
    // 立即查询一次
    checkProgress(taskId, filename, uploadPdfBtn);
    
    // 设置轮询 (每2秒一次)
    progressInterval = setInterval(() => {
        checkProgress(taskId, filename, uploadPdfBtn);
    }, 2000);
}

// 检查进度
async function checkProgress(taskId, filename, uploadPdfBtn) {
    try {
        const response = await protectedFetch(`${API_BASE}/task/progress/${taskId}`);
        if (!response.ok) {
            throw new Error('进度查询失败');
        }
        
        const data = await response.json();
        if (!data.success) {
            throw new Error(data.message || '任务不存在');
        }
        
        const progress = data;
        updateProgressUI(progress);
        
        // 根据状态更新按钮
        if (progress.status === 'COMPLETED' || progress.status === 'FAILED') {
            // 任务完成或失败
            stopProgressPolling();
            
            if (progress.status === 'COMPLETED') {
                uploadPdfBtn.innerHTML = '<i class="fas fa-check-circle"></i> 上传完成';
                uploadPdfBtn.disabled = true;
                
                // 3秒后重置按钮
                setTimeout(() => {
                    uploadPdfBtn.disabled = false;
                    uploadPdfBtn.innerHTML = '<i class="fas fa-file-upload"></i> 异步上传PDF';
                    hideUploadProgress();
                    loadDocumentCount(); // 更新文档计数
                }, 3000);
            } else {
                uploadPdfBtn.innerHTML = '<i class="fas fa-times-circle"></i> 上传失败';
                uploadPdfBtn.disabled = false;
                
                // 5秒后重置按钮
                setTimeout(() => {
                    uploadPdfBtn.innerHTML = '<i class="fas fa-file-upload"></i> 异步上传PDF';
                }, 5000);
            }
        }
        
    } catch (error) {
        console.error('进度查询失败:', error);
        // 不显示错误，继续轮询
    }
}

// 停止进度轮询
function stopProgressPolling() {
    if (progressInterval) {
        clearInterval(progressInterval);
        progressInterval = null;
    }
}

// 计算上传速度
function calculateUploadSpeed(currentSize, startTime) {
    const elapsedSeconds = (Date.now() - startTime) / 1000;
    if (elapsedSeconds === 0) return '0 KB/s';
    
    const speedBps = currentSize / elapsedSeconds;
    if (speedBps > 1024 * 1024) {
        return `${(speedBps / 1024 / 1024).toFixed(2)} MB/s`;
    } else if (speedBps > 1024) {
        return `${(speedBps / 1024).toFixed(2)} KB/s`;
    } else {
        return `${speedBps.toFixed(2)} B/s`;
    }
}

// 页面卸载时中止流
window.addEventListener('beforeunload', abortCurrentStream);

// ==================== 用户认证功能 ====================

/**
 * 加载当前用户信息
 */
async function loadUserInfo() {
    try {
        const response = await fetch(`${API_BASE}/user/info`);
        if (response.ok) {
            const userInfo = await response.json();
            currentUser = userInfo;
            updateUserUI(userInfo);
            
            // 设置事件监听器（确保DOM已加载）
            setupUserEventListeners();
            
            console.log('用户信息加载成功:', userInfo);
        } else {
            console.error('用户信息加载失败:', response.status);
            updateUserUI({ authenticated: false, username: 'anonymous' });
        }
    } catch (error) {
        console.error('用户信息加载异常:', error);
        updateUserUI({ authenticated: false, username: 'anonymous' });
    }
}

/**
 * 更新用户界面
 */
function updateUserUI(userInfo) {
    if (!userActionsEl || !userLoggedInEl || !currentUserEl) {
        console.warn('用户界面元素未找到，跳过UI更新');
        return;
    }
    
    if (userInfo.authenticated) {
        // 用户已登录
        userActionsEl.style.display = 'none';
        userLoggedInEl.style.display = 'flex';
        
        currentUserEl.textContent = userInfo.username;
        
        // 根据角色调整欢迎词
        const roles = userInfo.roles || [];
        if (roles.includes('ADMIN')) {
            welcomeTextEl.textContent = '管理员，';
            currentUserEl.className = 'user-name admin';
        } else {
            welcomeTextEl.textContent = '欢迎，';
            currentUserEl.className = 'user-name';
        }
        
        // 启用所有需要认证的功能
        enableAuthFeatures(true);
        
        console.log(`用户 ${userInfo.username} 已登录，角色: ${roles.join(', ')}`);
    } else {
        // 用户未登录
        userActionsEl.style.display = 'block';
        userLoggedInEl.style.display = 'none';
        
        // 禁用需要认证的功能并显示提示
        enableAuthFeatures(false);
        
        // 显示未登录提示
        showNotification('请先登录以使用上传、清除历史等高级功能', 'info');
        
        console.log('用户未登录');
    }
}

/**
 * 启用或禁用需要认证的功能
 * @param {boolean} enabled - 是否启用
 */
function enableAuthFeatures(enabled) {
    // 上传相关按钮
    const uploadButtons = [
        uploadBtn,
        uploadPdfBtn
    ];
    
    uploadButtons.forEach(button => {
        if (button) {
            if (!enabled) {
                button.disabled = true;
                button.title = '请先登录以使用此功能';
                button.classList.add('disabled-auth');
            } else {
                button.disabled = false;
                button.title = '';
                button.classList.remove('disabled-auth');
            }
        }
    });
    
    // 清除历史按钮
    if (clearHistoryBtn) {
        if (!enabled) {
            clearHistoryBtn.disabled = true;
            clearHistoryBtn.title = '请先登录以使用此功能';
            clearHistoryBtn.classList.add('disabled-auth');
        } else {
            clearHistoryBtn.disabled = false;
            clearHistoryBtn.title = '';
            clearHistoryBtn.classList.remove('disabled-auth');
        }
    }
    
    // 文件输入
    if (fileInputEl) {
        fileInputEl.disabled = !enabled;
        if (!enabled) {
            fileInputEl.title = '请先登录以上传文件';
        } else {
            fileInputEl.title = '';
        }
    }
    
    // 文档内容输入区域
    if (docContentEl) {
        if (!enabled) {
            // 如果用户未登录，显示提示信息
            if (docContentEl.value.trim() === '') {
                docContentEl.value = '请先登录以使用文档上传功能。\n登录后您可以：\n1. 上传文本内容\n2. 上传PDF文档\n3. 上传Office文档\n4. 管理您的个人聊天历史';
                docContentEl.readOnly = true;
                docContentEl.classList.add('disabled-auth-textarea');
            }
        } else {
            // 用户已登录，如果显示的是提示信息则清除
            if (docContentEl.value.includes('请先登录以使用文档上传功能')) {
                docContentEl.value = '';
            }
            docContentEl.readOnly = false;
            docContentEl.classList.remove('disabled-auth-textarea');
        }
    }
}

/**
 * 设置用户事件监听器
 */
function setupUserEventListeners() {
    // 登出链接
    if (logoutLink) {
        logoutLink.addEventListener('click', function(e) {
            e.preventDefault();
            handleLogout();
        });
    }
    
    // 个人信息链接
    if (profileLink) {
        profileLink.addEventListener('click', function(e) {
            e.preventDefault();
            showNotification('个人信息功能开发中...', 'info');
        });
    }
    
    // 用户菜单按钮点击事件
    if (userMenuBtn) {
        userMenuBtn.addEventListener('click', function(e) {
            e.stopPropagation();
            userDropdown.style.display = userDropdown.style.display === 'block' ? 'none' : 'block';
        });
    }
    
    // 点击页面其他地方关闭下拉菜单
    document.addEventListener('click', function() {
        if (userDropdown) {
            userDropdown.style.display = 'none';
        }
    });
}

/**
 * 处理用户登出
 */
async function handleLogout() {
    if (!confirm('确定要退出登录吗？')) return;
    
    try {
        // Spring Security 的默认登出端点是 /logout
        const response = await fetch('/logout', {
            method: 'POST',
            headers: {
                'X-Requested-With': 'XMLHttpRequest'
            }
        });
        
        if (response.ok) {
            // 登出成功，刷新页面
            showNotification('退出登录成功', 'success');
            setTimeout(() => {
                window.location.href = '/login?logout';
            }, 1000);
        } else {
            // 如果POST失败，尝试GET方式（某些配置可能使用GET登出）
            const getResponse = await fetch('/logout');
            if (getResponse.ok) {
                showNotification('退出登录成功', 'success');
                setTimeout(() => {
                    window.location.href = '/login?logout';
                }, 1000);
            } else {
                throw new Error('登出失败');
            }
        }
    } catch (error) {
        console.error('登出失败:', error);
        showNotification('登出失败: ' + error.message, 'error');
    }
}

/**
 * 检查用户是否有权限访问特定功能
 * @param {string} requiredRole 需要的角色（USER, ADMIN等）
 * @returns {boolean} 是否有权限
 */
function hasPermission(requiredRole) {
    if (!currentUser || !currentUser.authenticated) {
        return false;
    }
    
    const roles = currentUser.roles || [];
    return roles.includes(requiredRole);
}

/**
 * 保护API调用（添加认证错误处理）
 */
async function protectedFetch(url, options = {}) {
    const response = await fetch(url, options);
    
    if (response.status === 401 || response.status === 403) {
        // 认证失败，显示登录提示
        showNotification('请先登录以使用此功能', 'error');
        
        // 如果是401未认证，跳转到登录页面
        if (response.status === 401) {
            setTimeout(() => {
                window.location.href = '/login';
            }, 1500);
        }
        
        throw new Error('认证失败');
    }
    
    return response;
}