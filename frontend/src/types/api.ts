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

export interface ChatResponse {
  answer: string
  references: SearchResult[]
}

/** Agent 模式工具调用轨迹(SSE tool 事件载荷) */
export interface ToolTraceEvent {
  step: number
  tool: string
  args: string
  summary: string
}

// 知识图谱(GET /graph)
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
}

export interface GraphEdgeVO {
  source: string
  target: string
  /** structure(归属) | similar(向量相似) */
  type: 'structure' | 'similar'
  /** similar 边 = 余弦相似度(0~1);structure 边恒为 1.0 */
  weight: number
}

export interface GraphVO {
  nodes: GraphNodeVO[]
  edges: GraphEdgeVO[]
}
