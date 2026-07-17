package com.example.demo.agent.tool;

/**
 * 工具——可供 LLM 调用的能力
 */
public interface Tool {

    /** 工具名称，LLM 通过名字调用 */
    String name();

    /** 工具描述，LLM 据此判断何时调用 */
    String description();

    /** 执行工具，传入用户原始输入，返回结果 */
    String execute(String input);

}
