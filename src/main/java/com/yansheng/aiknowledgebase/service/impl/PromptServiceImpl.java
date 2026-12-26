package com.yansheng.aiknowledgebase.service.impl;

import com.yansheng.aiknowledgebase.entity.SearchResult;
import com.yansheng.aiknowledgebase.service.PromptService;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class PromptServiceImpl implements PromptService {

    private static final int MAX_CONTEXT_LENGTH = 4500; // TODO: 简单字符数上限，后续用真实token计数库精细化

    /**
     * 输出规范(所有模板共用):资料是素材不是答案。
     * 背景:用户文档里常含代码/JSON 示例,LLM 检索到后会整段照搬进回答,观感很差;
     * 明确"不复述原文、用自己的话组织"后实测收敛。
     */
    private static final String OUTPUT_RULES_WITH_REFS_TEMPLATE = """
            【输出要求】
            1. 用自己的话组织答案,简洁清晰;不要把参考资料中的原文、代码块、JSON 示例整段复述进回答。
            2. 需要展示代码时,只保留与问题直接相关的最小片段。
            3. 引用【参考资料】中的事实时,请在对应句末用紧凑角标 [1]、[2] 标注出处(编号与“资料1”“资料2”一一对应,多条可用 [1][2]);不要写[来源:资料N]等冗长格式,且不要编造超出资料总数(1~%d)的编号。""";

    private static final String OUTPUT_RULES_NO_REFS = """
            【输出要求】
            1. 用自己的话组织答案,简洁清晰;不要把参考资料中的原文、代码块、JSON 示例整段复述进回答。
            2. 需要展示代码时,只保留与问题直接相关的最小片段。
            3. 本次未检索到参考资料,不要在回答中生成[1]、[来源:资料N]等任何引用标记。""";

    @Override
    public String buildPrompt(String question, List<SearchResult> retrievedResults) {
        return buildChatPrompt(question, retrievedResults, List.of());
    }

    @Override
    public String buildChatPrompt(String question, List<SearchResult> retrievedResults,
                                  List<java.util.Map<String, String>> history) {
        return buildChatPrompt(question, retrievedResults, history, List.of());
    }

    @Override
    public String buildChatPrompt(String question, List<SearchResult> retrievedResults,
                                  List<java.util.Map<String, String>> history,
                                  List<String> memories) {
        StringBuilder contextBuilder = new StringBuilder();

        int includedCount = 0;
        if (retrievedResults == null || retrievedResults.isEmpty()) {
            contextBuilder.append("（未检索到相关资料）");
        } else {
            int currentLength = 0;
            for (int i = 0; i < retrievedResults.size(); i++) {
                SearchResult result = retrievedResults.get(i);
                String rawContent = (result.getExpandedContent() != null && !result.getExpandedContent().isBlank())
                        ? result.getExpandedContent()
                        : result.getContent();
                String cleanedContent = rawContent == null ? "" : rawContent.trim();
                String segment = String.format("资料%d：%s%n", i + 1, cleanedContent);

                if (currentLength + segment.length() > MAX_CONTEXT_LENGTH) {
                    break; // 超出上限就停止拼接，保留前面更相关的内容（已按score排序）
                }
                contextBuilder.append(segment);
                currentLength += segment.length();
                includedCount++;
            }
        }
        String outputRules = includedCount > 0
                ? String.format(OUTPUT_RULES_WITH_REFS_TEMPLATE, includedCount)
                : OUTPUT_RULES_NO_REFS;

        // 会话历史(动态上下文):非空时拼入,让模型能引用前文;空则省略该段
        boolean hasHistory = history != null && !history.isEmpty();
        StringBuilder historyBuilder = new StringBuilder();
        if (hasHistory) {
            for (java.util.Map<String, String> msg : history) {
                String role = "user".equals(msg.get("role")) ? "用户" : "助手";
                historyBuilder.append(role).append("：").append(msg.get("content")).append("\n");
            }
        }

        // 长期记忆(跨会话):非空时拼入,让模型记得用户此前的偏好/结论
        boolean hasMemories = memories != null && !memories.isEmpty();
        StringBuilder memoryBuilder = new StringBuilder();
        if (hasMemories) {
            for (int i = 0; i < memories.size(); i++) {
                memoryBuilder.append("记忆").append(i + 1).append("：").append(memories.get(i)).append("\n");
            }
        }

        if (!hasHistory) {
            if (!hasMemories) {
                return String.format("""
                        【参考资料】
                        %s

                        【用户问题】
                        %s
                        请基于参考资料回答；资料中没有的内容如实说明，不要编造。
                        %s
                        """, contextBuilder.toString(), question, outputRules);
            }
            return String.format("""
                    【长期记忆】
                    %s
                    【参考资料】
                    %s

                    【用户问题】
                    %s
                    请结合长期记忆和参考资料回答；资料中没有的内容如实说明，不要编造。
                    %s
                    """, memoryBuilder.toString(), contextBuilder.toString(), question, outputRules);
        }
        if (!hasMemories) {
            return String.format("""
                    【对话历史】
                    %s
                    【参考资料】
                    %s

                    【用户问题】
                    %s
                    请基于对话历史和参考资料回答；资料中没有的内容如实说明，不要编造。
                    %s
                    """, historyBuilder.toString(), contextBuilder.toString(), question, outputRules);
        }
        return String.format("""
                【对话历史】
                %s
                【长期记忆】
                %s
                【参考资料】
                %s

                【用户问题】
                %s
                请结合对话历史和长期记忆回答；资料中没有的内容如实说明，不要编造。
                %s
                """, historyBuilder.toString(), memoryBuilder.toString(), contextBuilder.toString(), question, outputRules);
    }
}
