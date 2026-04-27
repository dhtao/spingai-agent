# 个人知识库 RAG 系统

基于 Spring AI + Milvus + 通义千问构建的检索增强生成 (RAG) 个人知识库系统，包含完整的前后端界面。

## 功能特性

- **智能问答**: 基于个人知识库的对话式问答，支持流式响应
- **文档管理**: 上传文本内容到向量知识库
- **语义搜索**: 基于向量的相似性搜索，查找相关文档
- **聊天历史**: 保存最近的对话历史
- **现代化界面**: 响应式设计，美观易用的 Web 界面

## 技术栈

- **后端**: Spring Boot 3.4.4, Spring AI 1.1.2
- **AI 模型**: 阿里云通义千问 (DashScope)
- **向量数据库**: Milvus
- **前端**: HTML5, CSS3, JavaScript (ES6)
- **构建工具**: Maven

## 快速开始

### 前置要求

1. **Java 17+** 已安装
2. **Milvus 向量数据库** 运行中 (默认配置: localhost:19530)
3. **通义千问 API Key** 配置在 `application.yml` 中

### 启动步骤

1. **启动 Milvus** (使用 Docker):
   ```bash
   docker run -d --name milvus -p 19530:19530 milvusdb/milvus:v2.4.0
   ```

2. **配置 API Key**:
   在 `src/main/resources/application.yml` 中设置你的 DashScope API Key:
   ```yaml
   spring:
     ai:
       dashscope:
         api-key: sk-your-api-key-here
   ```

3. **运行应用程序**:
   ```bash
   mvn spring-boot:run
   ```
   或使用 IDE 运行 `SpringAiStudyApplication.java`

4. **访问 Web 界面**:
   打开浏览器访问: [http://localhost:8090](http://localhost:8090)

## API 端点

### RAG 聊天接口
- `GET /ai/chat?prompt={问题}` - 流式问答 (SSE)
- `GET /ai/select?query={关键词}&topK={数量}` - 相似性搜索
- `POST /ai/upload` - 上传文档到知识库
- `GET /ai/history` - 获取聊天历史
- `POST /ai/clear` - 清除聊天历史
- `GET /ai/count` - 获取知识库文档数量

## 项目结构

```
src/main/java/cn/gupao/
├── ai/controller/
│   ├── RagController.java          # RAG 核心控制器
│   └── AIController.java           # 简单 AI 控制器 (已禁用)
├── config/
│   └── VectorDataInit.java         # 向量数据初始化
└── SpringAiStudyApplication.java   # 主应用类

src/main/resources/
├── static/                         # 前端静态资源
│   ├── index.html                  # 主页面
│   ├── style.css                   # 样式文件
│   └── app.js                      # JavaScript 逻辑
└── application.yml                 # 应用配置
```

## 配置说明

### 向量数据库配置
默认使用 Milvus，配置参数：
```yaml
spring:
  ai:
    vectorstore:
      milvus:
        client:
          host: localhost
          port: 19530
          username: root
          password: milvus
        collection-name: vector_store_v2
        embedding-dimension: 1024
```

### AI 模型配置
使用通义千问模型：
```yaml
spring:
  ai:
    dashscope:
      chat:
        options:
          model: qwen-max
      embedding:
        options:
          model: text-embedding-v3
```

## 使用指南

1. **初始化知识库**: 应用启动时会自动加载示例文档
2. **上传文档**: 在左侧面板粘贴文本或上传 .txt 文件
3. **搜索知识库**: 使用关键词搜索相关文档
4. **开始对话**: 在右侧聊天框提问，AI 将基于知识库回答
5. **管理历史**: 查看或清除聊天历史

## 故障排除

### 常见问题

1. **连接 Milvus 失败**
   - 确认 Milvus 服务已启动
   - 检查 `application.yml` 中的连接配置

2. **API Key 无效**
   - 确认 DashScope API Key 已正确配置
   - 检查余额和权限

3. **前端无法加载**
   - 确认应用运行在端口 8090
   - 检查浏览器控制台错误信息

### 日志查看
启用详细日志：
```yaml
logging:
  level:
    org.springframework.ai: DEBUG
```

## 扩展开发

### 添加新功能
1. **文件格式支持**: 扩展上传功能支持 PDF、Word 等格式
2. **多轮对话**: 改进聊天历史管理，支持上下文理解
3. **用户认证**: 添加登录和权限控制
4. **文档分块**: 实现更智能的文档分块策略

### 部署建议
- 生产环境建议使用 Docker 容器化部署
- 考虑使用 Redis 缓存频繁查询结果
- 配置反向代理 (Nginx) 处理静态资源

## 许可证

本项目仅供学习参考，基于 Spring Boot 和 Spring AI 框架构建。