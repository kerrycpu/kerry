package com.example.demo.agent.skill.culture;

/**
 * Culture 领域能力（可被 Agent 单点或组合调用，无强制步骤链）。
 */
public enum CultureCapability {
    /** 故事化 + 结构化讲解 */
    EXPLAIN,
    /** 从视觉描述识别文化对象 */
    IDENTIFY,
    /** 结构化非遗条目检索 */
    LOOKUP,
    /** 只读文化关系图中的传播边 */
    GRAPH_LOOKUP
}
