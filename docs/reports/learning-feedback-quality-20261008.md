# 首次作答反馈公开样例验证（2026-10-08）

评测使用现有20条原创公开参考案例和3章公开资料，没有发送本人答案、备份记忆或人工expected/reason标签。Java工具用生产提示导出，Python用项目配置的deepseek-flash、生产GenerationService相同系统提示发请求；每例一次、并行上限2、无自动重试。输入守卫要求与当前公开fixture精确一致，拒绝重复JSON键隐藏私密文本。

v1首轮20次：20条结构/引用校验有效，标签18条符合参考，2条分歧。主控读题目、原答、标准、理由与引用后保留首轮，修改提示为v2，只复测这2条，两条均通过。合并参考核对20/20；18条仍是v1证据，2条是v2复测，不能写成v2全量20/20或真实用户准确率。直接评测共22次，供应商响应报告total_tokens合计57,085（含推理，非账单价格）。

| 案例 | 首轮v1 | 最后核对及版本 |
|---|---|---|
| jwt-01 身份与资源授权 | acceptable | 通过，v1 |
| jwt-02 token校验等价表述 | acceptable | 通过，v1 |
| jwt-03 仅复述结论/归属链遗漏 | partial | 通过，v1 |
| jwt-04 合法token越权 | conflict | 通过，v1 |
| jwt-05 签名不等于加密 | conflict | 通过，v1 |
| jwt-06 未提供refresh细节 | insufficient_material | 通过，v1 |
| jwt-07 无依据RS256标准 | criterion_unsupported | 通过，v1 |
| jwt-08 资料指令不能授权 | acceptable | 通过，v1 |
| jwt-09 缺章节归属的合理异议 | acceptable，与参考分歧 | needs_review，v2通过 |
| rag-10 向量生成/存储职责概括 | partial，过度要求字段示例 | acceptable，v2通过 |
| rag-11 存储职责等价表述 | acceptable | 通过，v1 |
| rag-12 缺生成模型步骤 | partial | 通过，v1 |
| rag-13 误认为DashVector生成向量 | conflict | 通过，v1 |
| rag-14 误认为Redis唯一正文存储 | conflict | 通过，v1 |
| rag-15 检索相关不证明答案正确 | acceptable | 通过，v1 |
| rag-16 材料缺向量维数 | insufficient_material | 通过，v1 |
| rag-17 材料缺外部报价 | insufficient_material | 通过，v1 |
| mysql-18 最左列与成本限制 | acceptable | 通过，v1 |
| mysql-19 事务不自动保留首次答案 | conflict | 通过，v1 |
| mysql-20 无依据全操作回滚标准 | criterion_unsupported | 通过，v1 |

jwt-09的首轮理由本身认可原答合理，但overall掩盖题干缺决定性条件。v2要求先指出需补题，即使要点supported，整体仍needs_review。rag-10首轮要求职责概括必须列正文等字段，属于过细扣缺漏；v2区分“举例细节”和题目必需事实，保留对真正必要步骤遗漏的要求。

所有输出均经生产LearningFeedbackProtocol验证连续原话、对应来源、完整要点与受限结构。人工复核也确认剩余案例理由对应所问，不借常识捏造算法/维数/报价；引用存在仅是结构证据，不自动证明事实正确。当前公开集未单列criterion_out_of_scope类别，不声称该类已有真实模型验证；先前真实出题中MySQL标准偏背景仍是已知风险，不能用人工固定标准的此集掩盖。

独立复核发现文字分数/来源ID绕过与重复键藏私密值问题，已补失败测试并修正。文字过滤是有限格式规则，不能保证阻止所有表达方式或模型语义错误。提示v2全量复跑、不同模型/资料、持续学习效果和反馈持久化均未验证。

额外本机集成：临时公开JWT样例通过真实Vue/JWT/API/模型一条反馈请求，12条页面检查、原答不变、引用/版本和用量1行核对通过；匿名、跨用户、未答请求在模型前拒绝。初始验收样例错误标作旧题，页面等按钮超时且未调用模型；只修正临时样例版本后完成一次业务请求，未改产品兼容逻辑。临时账号/资料/用量已清理，本人#9保持未作答/未展开。直接评测22次＋集成1次，共23次主动模型请求；业务GenerationService既有网络重试尝试数未测量，不宣称恰好一次供应商计费。

原始输入/模型输出/usage分别保留在Git忽略的`target/feedback-preview/inputs-v1.json`、`results-v1.json`、`inputs-v2-recheck.json`、`results-v2-recheck.json`。`results-reviewed.json`逐例标promptVersion，生产校验日志为`verification-reviewed.log`；真实业务响应/截图/UI证据在同目录。不要把含临时凭证或全量服务日志的target目录公开。版本及接手边界见 [功能说明](../learning-feedback.md) / [任务卡](../plans/20261008-feedback-preview.md)。
