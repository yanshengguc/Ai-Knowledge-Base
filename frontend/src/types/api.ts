// 后端 Result 包装
export interface Result<T = unknown> {
  code: number
  message: string
  data: T
}

// 登录/注册请求
export interface LoginDTO {
  username: string
  password: string
}

export interface RegisterDTO extends LoginDTO {
  nickname?: string
}

// 知识
export interface KnowledgeVO {
  id: number
  title: string
  category?: string
  author?: string
  content?: string
  createTime?: string
  updateTime?: string
  fileCount?: number
  waypointCount?: number
  questTotal?: number
  questMastered?: number
}

export interface KnowledgeDetailVO extends KnowledgeVO {
  content?: string
}

/** B-104 服务端分页外壳:与后端 KnowledgePageVO / AdminUserPageVO 同形 */
export interface KnowledgePageVO {
  total: number
  page: number
  size: number
  list: KnowledgeVO[]
}

export interface KnowledgeDTO {
  title: string
  content: string
  category?: string
}

// 文件
export interface FileVO {
  id: number
  fileName?: string
  fileUrl?: string
  fileSize?: number
  knowledgeId?: number
  status?: string
  /** 处理失败原因(FAILED 时) */
  errorMsg?: string
  /** MIME 类型;笔记来源编码于此(text/markdown;source=ai-chat|manual) */
  fileType?: string
  updateTime?: string
  indexRetryAllowed?: boolean
  indexRetryReason?: string
}

/** B-112 文件在线预览:md 文本类返回 content;pdf/docx content=null(前端提示不支持) */
export interface FileContentVO {
  id: number
  fileName?: string
  fileType?: string
  content?: string | null
}

/** 网页 URL 一键抓取入库结果 */
export interface UrlImportResultVO {
  title: string
  sourceUrl: string
  contentLength: number
  preview?: string
}

/** B-110 知识定位:选中文本经 RAG 检索命中的原文片段(未命中返回空数组) */
export interface ChunkHitVO {
  fileId: number
  fileName?: string
  /** 切片序号;旧缓存条目可能缺失,后端补填失败时保留 null */
  chunkIndex?: number | null
  content: string
  score?: number
}

// 聊天
export interface SearchResult {
  knowledgeId: number
  fileId?: number
  content: string
  score: number
  /** 来源文件名(检索出口填充,引用面板展示出处) */
  fileName?: string
  /** 切片在文件内的序号(引用溯源;旧缓存条目可能缺失) */
  chunkIndex?: number
}

/** 问答检索透明元数据(SSE meta 事件 / ChatResponse.retrievalMeta) */
export interface RetrievalMeta {
  vectorHits: number
  bm25Hits: number
  reranked: boolean
  treeBoostHits: number
  finalCount: number
  cacheHit: boolean
  scopedCount: number
  elapsedMs: number
  rewrittenQuery?: string
}

export interface ChatResponse {
  answer: string
  references: SearchResult[]
  retrievalMeta?: RetrievalMeta
}

/** Agent 模式工具调用轨迹(SSE tool 事件载荷) */
export interface ToolTraceEvent {
  step: number
  tool: string
  args: string
  summary: string
}

export type QuestState = 'unexplored' | 'in_progress' | 'due' | 'mastered'

// 知识图谱 / 任务书地图(GET /graph)
export interface GraphNodeVO {
  /** "k-{知识id}" / "f-{文件id}",避免两类节点 id 撞号 */
  id: string
  /** knowledge | file */
  type: 'knowledge' | 'file'
  name: string
  /** 所属知识条目 id(前端按 group 配色) */
  group: number
  status?: string
  fileType?: string
  category?: string
  questState?: QuestState
  recordCount?: number
  answeredCount?: number
  dueCount?: number
  waypointCount?: number
}

export interface GraphEdgeVO {
  source: string
  target: string
  /** structure(归属) | similar(向量相似) | waypoint(自定义跳转链) */
  type: 'structure' | 'similar' | 'waypoint'
  /** similar 边 = 余弦相似度(0~1);structure/waypoint 边恒为 1.0 */
  weight: number
  label?: string
  sourceWaypointId?: number
  targetWaypointId?: number
  sourceTitle?: string
  sourceExcerpt?: string
  targetTitle?: string
  targetExcerpt?: string
}

export interface GraphVO {
  nodes: GraphNodeVO[]
  edges: GraphEdgeVO[]
}

// 自定义跳转点(Waypoint)
export type WaypointTag = 'concept' | 'pitfall' | 'prerequisite' | 'exam' | string

export interface WaypointVO {
  id: number
  knowledgeId: number
  knowledgeTitle?: string
  fileId: number
  fileName?: string
  title: string
  excerpt: string
  note?: string | null
  tag: WaypointTag
  targetWaypointId?: number | null
  targetTitle?: string | null
  targetFileId?: number | null
  targetFileName?: string | null
  targetExcerpt?: string | null
  sortOrder?: number
  createdAt?: string
  updatedAt?: string
}

export interface WaypointCreateDTO {
  fileId: number
  title: string
  excerpt: string
  note?: string
  tag?: WaypointTag
  targetWaypointId?: number | null
}

export interface WaypointUpdateDTO {
  title?: string
  note?: string
  tag?: WaypointTag
  targetWaypointId?: number | null
  clearTarget?: boolean
}
