# 盐集 Distilled（Ai-Knowledge-Base）V2.0 后续优化与差异化路线图

> 生成时间：2026-12-20 ｜ 代码基线：`main` `70a65a9`  
> 用途：沉淀后续可随时按需挑项执行的迭代清单，不追求一次性做完，每项均可独立拆成小 Sprint 闭环交付。

---

## 一、核心差异化定位

市面上不缺“上传 PDF 就能聊天的通用 RAG 壳”，也不必拿个人项目去跟 Dify / RAGFlow 拼企业级后台，或跟港大 `DeepTutor` 拼功能大而全。本项目的最佳错位定位是：

> **私有可控、受“我的世界任务书（FTB Quests）”启发、反“假性学习”的个人 AI 研习工作台**
>
> - **取 NotebookLM 精华**：严格来源约束、勾选资料范围提问、句内角标溯源、笔记反哺来源；
> - **取 RAGFlow / Dify / FastGPT 精华**：父子上下文回填、检索分数透明可观测；
> - **取港大 HKUDS（LightRAG / DeepTutor / RAG-Anything）精华**：双层全局+细节召回、学习模式共享上下文、三层可见可编辑记忆、Query Rewrite；
> - **放大本项目独有壁垒**：**Java 17 + Vue 3 轻量化生产底座（2C2G 稳跑） + 任务书式网图/划词传送门定位 + 强制先盲答再核对证据的反假性学习闭环**。

---

## 二、当前基线快照（2026-12-20）

- **已跑通完整线上链路**：Vue 3 前端 + Spring Boot 3.3.4 后端 + MySQL 8.0（12 张表）+ Redis + 阿里云 OSS + DeepSeek（对话 + 官方 Search API）+ DashScope Embedding + DashVector（1127 切片 / 15 记忆）+ SiliconFlow BGE-Reranker。
- **已有核心特色底座**：
  - 知识图谱与知识树联动（`GraphPanel.vue` / `Tree.vue`）
  - 划词定位传送门 B-110（`SelectionLocateButton.vue` / `KnowledgeLocatePanel.vue` / `FilePreview.vue`）
  - 章节大纲研习工作台 + 盲答自测 + 固定要点核对 + 持久化反馈历史 + 24h 到期复答（`OutlinePanel.vue` / `Review.vue`）
  - ReAct Agent Loop + MCP Server（3 工具）+ 多租户隔离 + RBAC 管理端 + 故障降级与索引租约恢复。
- **运维时效提醒**：
  - 当前 DashVector 免费集群 `aikb-free-20261220` 到期时间：**2027-01-19 19:42:27**（到期前需续迁，或直接实施 P3 自托管向量库治本）。
  - `yuan` 账号下 65 份旧文件尚未生成大纲节点（`knowledge_outline_node = 0`）。

---

## 三、分阶段优化清单（按 ROI 与依赖顺序）

### P0｜答辩前（零风险准备，不改核心架构）

- [ ] **P0-1 精选 1～2 份典型资料补建大纲**：在演示账号中挑 1～2 份带清晰标题的 Markdown 原稿补建大纲，走通 1 条“阅读 → 盲答自测 → 核对反馈 → 到期复答”完整链路供现场演示（暂不批量刷 65 份旧文件）。
- [ ] **P0-2 答辩演示剧本固化**：普通用户功能（问答、划词传送、图谱、学习闭环）用 `yuan` 或 `demo` 演示；管理端运维与防越权用 `aikb_admin` 对比演示。

---

### P1｜日常问答“顺手度”跃升（答辩后第一优先级，体感提升最大）

- [x] **P1-1 多轮追问 Query Rewrite（指代消解）**（2026-12-22 Round 73 本地交付：最近 2 轮历史启发式改写 + 取消/降级安全 + 透视展示改写检索词）
  - **痛点**：追问“继续 / 展开说说第二个 / 它和策略模式的区别”时直接拿原词检索，易被 Rerank `0.3` 阈值全量过滤为 0 条。
  - **方案**：在 `ChatServiceImpl.buildChatContext` 中，当存在会话历史且当前问句偏短或含指代词时，用一次极短 LLM 调用结合最近 2 轮历史改写成独立检索问句，再用改写词检索；原问题仍保留给最终生成。
  - **涉及文件**：`ChatServiceImpl.java`、`RetrievalServiceImpl.java`、新增 `QueryRewriteService`。
  - **验收**：连续 3 轮追问场景下检索有效命中率明显提升，且单轮简单问题不触发多余改写开销。

- [x] **P1-2 聊天限定来源范围勾选（借鉴 NotebookLM）**（2026-12-22 Round 72 本地交付，待上线部署）
  - **痛点**：全库多本书混搜时，不同主题切片容易互相稀释。
  - **方案**：聊天输入框上方增加轻量“检索范围”多选器（默认「全部知识库」，支持勾选单本/多本书或指定文件）；`ChatDTO` 增加可选 `knowledgeIds / fileIds`，`RetrievalServiceImpl` 校验归属当前用户后缩小 `file_id` 过滤范围。
  - **涉及文件**：`ChatDTO.java`、`RetrievalServiceImpl.java`、`Chat.vue`、`chat.ts`。
  - **验收**：勾选《软件工程》后提问，召回结果 100% 仅来自该书，且跨用户传入他人 ID 严格被拒。

- [x] **P1-3 零成本“父子上下文回填” + 大纲摘要双层召回（借鉴 Dify + LightRAG）**（2026-12-23 Round 75A 已完成零成本 `chunk_index ± 1` 父子上下文批量回填 + `@JsonIgnore expandedContent` 保高亮 + 冷/缓存双路径填充；高层摘要双层召回按需后续扩展）
  - **痛点**：500 字切片易断章取义；问跨章/整本书宏观问题时，局部切片无法覆盖全局脉络。
  - **方案**：
    1. **父子回填（无需重切库）**：检索仍用 500 字细切片（Child）保精度，命中后从 MySQL 拉取同文件 `chunk_index ± 1` 或所属 `knowledge_outline_node` 关联段落拼成完整上下文（上限 ~1200 字）喂给 LLM；原文高亮仍精准锚定命中的 Child 切片。
    2. **低成本双层召回（LightRAG 平替）**：为每本书与大纲一级节点生成轻量摘要，宏观问题走“高层目录/摘要 + 低层切片”双路合并，成本约为重度实体建图的 1/10。
  - **涉及文件**：`ChunkMapper.xml`、`OutlineMapper.xml`、`RetrievalServiceImpl.java`、`PromptServiceImpl.java`。
  - **验收**：跨章总结题不再答偏；验证并开启既有开关 `retrieval.tree-boost.enabled=true`。

- [x] **P1-4 句内引用角标侧滑高亮原文 + 检索透视面板 + 笔记自动反哺**（2026-12-22 Round 72–73 已全部本地完成：正文 `[1][2]` 点击侧滑高亮原文 + 可折叠检索透明胶囊 + 存为笔记自动向量化）
  - **痛点**：引用堆在文末看不到对应哪一句；点原文会打断聊天心流；查不到时不知道为何没命中。
  - **方案**：
    1. 回答正文支持可点角标 `[1][2]`，点击直接在聊天页右侧滑出 `FilePreview` 抽屉并滚动高亮对应切片。
    2. 每条回答下方提供可折叠的“检索透视”胶囊（向量命中数、BM25 命中数、重排分数、耗时），打破黑盒。
    3. “保存为笔记”自动触发切片与向量化入库，形成“提问 → 笔记 → 新来源”正向循环。
  - **涉及文件**：`PromptServiceImpl.java`、`Chat.vue`、`FilePreview.vue`、`KnowledgeServiceImpl.java`。

- [x] **P1-5 Agent 模式最后一轮真流式输出**（2026-12-23 Round 75A 已完成 `FunctionCallingService` 5 参流式 `openAiChatModel.stream` + `BaseSubscriber` + `run.onCancel(dispose)`，零重复计费与秒级断流）
  - **痛点**：`ChatServiceImpl.streamAskWithAgent` 当前全程非流式 `call()`，工具多轮调用后需等待整段回答生成完才一起吐出。
  - **方案**：工具调用决策轮保留同步执行与实时轨迹事件，确认无更多工具调用后最终回答改走 `generateStream` 逐字推送。
  - **涉及文件**：`FunctionCallingServiceImpl.java`、`ChatServiceImpl.java`。

---

### P2｜把“我的世界任务书”与反假性学习做成护城河（核心差异化）

- [x] **P2-1 知识图谱 & 大纲树“任务书点亮机制”**（2026-12-22 已完成任务地图真实学习态聚合 + 自定义跨书跳转点/任务链 + 单书聚焦 + 推荐下一任务，待执行 `docs/migrations/20261222-knowledge-waypoint.sql` 并上线）
  - **思路**：把已有的 `learning_record` / `learning_answer_attempt` / `learning_feedback_history` 聚合为节点掌握态，注入 `GraphPanel.vue` 与 `OutlinePanel.vue`：
    - 灰色：未探索（未自测）
    - 琥珀黄：学习中 / 到期待复习 / 反馈存在缺漏
    - 翡翠绿：自测与复答均通过（已通关）
  - **配套增强**：书目顶部显示通关进度条（如 `6/24 已点亮`）；图谱侧边卡增加 **“开始本节挑战（自测）”** 与 **“前置/关联节点直跳（Next Quest）”**。
  - **涉及文件**：`GraphServiceImpl.java`、`OutlineServiceImpl.java`、`GraphPanel.vue`、`OutlinePanel.vue`。

- [x] **P2-2 划词传送门（B-110）双出口 + 详情页共享上下文研习抽屉（借鉴 DeepTutor）**（2026-12-22 Round 74 完成划词双出口；2026-12-23 Round 76B 完成 `ContextualAskDrawer.vue` + `chatStream.ts` 详情页「问本书」/大纲「就本节提问」独立抽屉、`/chat?knowledgeId=&q=` 深链预选书目及 `QuickPortalDialog` / `Review` 一键追问闭环）
  - **思路**：
    1. `SelectionLocateButton` / `KnowledgeLocatePanel` 命中切片后，除“查看原文”外增加 **“跳到该节自测 / 查看图谱位置”** 按钮，串起 `聊天 → 划词传送 → 原文高亮 → 盲答通关 → 点亮图谱` 完整爽感闭环。
    2. 在知识详情页/大纲抽屉右侧内嵌共享当前章节上下文的轻量 AI 问答与划词出题入口，避免在“阅读 / 聊天 / 复习”三页间频繁跳转。
  - **涉及文件**：`KnowledgeLocatePanel.vue`、`OutlinePanel.vue`、`FilePreview.vue`。

- [x] **P2-3 固定 24h 复习升级为 SM-2 / FSRS 动态遗忘曲线**（2026-12-23 Round 76A/76B 全栈交付：独立子表 `docs/migrations/20261223-learning-review-schedule.sql` + 表缺失自动回退 24h 零破坏降级 + 4 档 SM-2 调度 `POST /api/learning/review/{id}/rate` + 任务地图/书目进度联动 + `Review.vue` 阶段徽标与可选自评条）
  - **思路**：按用户每次自测/复答反馈评级（`acceptable` / 需巩固 / 遗忘）动态计算 `next_review_at`（如 1d → 3d → 7d → 15d → 30d），替代固定 24 小时到期机制。
  - **涉及文件**：新增增量 SQL 迁移（`learning_record` 增 `stability / difficulty / next_review_at`）、`LearningRecordService`、`Review.vue`。

- [x] **P2-4 三层可见可编辑记忆（借鉴 DeepTutor）**（2026-12-24 Round 77A/77B 全栈交付：L2 记忆补齐 `POST /api/memory`、`PUT /api/memory/{id}`、`GET /api/memory?q=` 与 `!available()` 200 静默降级；L3 新增零新表多层降级聚合 `GET /api/learning/profile` 输出全局/分书/分类掌握率与 Top 8 薄弱章节；前端新增 `/memory` 独立页 + 侧边栏 + `Ctrl+K` + `Chat.vue` 就地抽屉 4 入口与「针对性提问 / 去复习 / 看原文」一键行动闭环）
  - **思路**：
    - L1：现有学习作答与反馈轨迹；
    - L2：启用已迁好的 `durable_memory`（开启 `MEMORY_PERSISTENCE_ENABLED=true`）并做用户可见的“AI 记忆抽屉”（支持查看、编辑、删除）；
    - L3：定期把 L1 聚合为“学科薄弱点与掌握度画像”，在提问与出题时优先针对薄弱点。

---

### P3｜零摩擦输入、运维治本与简历硬指标

- [x] **P3-1 粘贴 URL 一键抓取入库（零新增依赖纯 JDK SSRF 防护 + 严格 O(n) 线性 HTML→Markdown 提取）**（2026-12-23 Round 75B 全栈交付：前置双重归属鉴权与限流 + 全量 IPv4/IPv6 SSRF 与 3 跳重定向重检 + 2MB 流式上限 + 线性解析器复用 `createNote(..., "web-import")` + `UrlImportDialog.vue` 与 `WEB` 标签）
  - **方案**：接入 DeepSeek 官方 Fetch API（传入 URL 直接返回干净 Markdown），在上传弹窗新增“网页链接导入”Tab，抓取后自动落盘 OSS + 建大纲 + 切片向量化，大幅降低日常收集技术文章的阻力。

- [ ] **P3-2 向量库自托管替代 30 天免费集群（运维治本）**
  - **痛点**：DashVector 免费集群每 30 天过期释放一次（当前至 `2027-01-19`），依赖手动重建和 IP 白名单。
  - **方案**：在 2C2G 服务器或后续升级机上部署轻量自托管 **Qdrant**（单容器、支持 Payload 过滤 `file_id` / `user_id`、内存占用可控）或迁移至 **PostgreSQL + pgvector**，抽象 `VectorStoreService` 适配器平滑切换，彻底告别月度续迁。

- [ ] **P3-3 域名 + HTTPS + MCP 个人接入文档**
  - **方案**：绑定域名并用 Nginx + Certbot 配置 Let's Encrypt 自动续签 HTTPS（消除 HTTP 下 `crypto.randomUUID` 限制与浏览器不安全提示，真正激活 HSTS）；为 `/api/mcp-endpoint` 增加个人 API Token 鉴权，方便 Cursor / Antigravity / Claude 直接连接你的个人知识库。

- [ ] **P3-4 复杂文档解析升级（借鉴 RAG-Anything）**
  - **方案**：对含数学公式、复杂表格或架构图的 PDF，预留异步解析通道（按需接 MinerU / Docling 或多模态视觉模型转 Markdown），避免纯文本提取丢失图表信息。

- [ ] **P3-5 工程收口与 RAG 量化评测基准（面试加分核武器）**
  - **工程收口**：清理 `pom.xml` 中重复的 `lombok` 依赖声明，并在 `<build><resources>` 中显式排除 `application-local.properties*`；沉淀一键构建+校验+备份+原子发布的 `scripts/release.ps1`。
  - **量化评测**：基于自有知识库整理 **30～50 题 Golden Dataset**（标注标准命中 `chunk_id`），写离线评测脚本实测并沉淀对比表：
    - `纯向量` vs `向量 + BM25` vs `+ BGE-Rerank` vs `+ Query Rewrite + 父子回填` 的 **Hit Rate@5、MRR、平均耗时与 Token 成本**。

---

## 四、推荐执行节奏（随时挑着做）

1. **第一批（最先做，立竿见影更好用）**：`P1-1 Query Rewrite` + `P1-2 限定书目范围` + `P1-4 句内角标侧滑高亮` + `P3-1 URL 一键抓取`
2. **第二批（立住独家招牌）**：`P2-1 图谱任务书点亮` + `P2-2 划词传送门双出口` + `P2-3 FSRS 动态复习`
3. **第三批（长久省心 + 面试封神）**：`P3-2 自托管 Qdrant` + `P3-3 域名 HTTPS` + `P3-5 50 题检索量化评测`
