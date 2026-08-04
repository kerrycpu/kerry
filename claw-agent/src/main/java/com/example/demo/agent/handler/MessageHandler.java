package com.example.demo.agent.handler;

import com.example.demo.agent.AgentContext;

/**
 * 消息处理器——责任链中的一环。
 *
 * Handler 接口：责任链的一环，matches(text) 判断是否接受，handle(ctx) 执行业务。
 *
 * 由 {@link com.example.demo.agent.AgentDispatcher} 按 {@code @Order} 顺序遍历调用。</p>
 *
 * <p>两个方法形成两步协议：</p>
 * <ol>
 *   <li>{@code matches(text)}——这条消息你能处理吗？</li>
 *   <li>{@code handle(ctx)}——能，那你来处理</li>
 * </ol>
 */
public interface MessageHandler {

    /**
     * 判断是否能处理这条消息。
     *
     * @param text 消息文本（图片/语音消息为 {@code "[图片消息]"} 或 {@code "[语音消息]"} 占位符）
     * @return true 表示可处理，false 继续遍历下一个 Handler
     */
    /** AgentDispatcher 遍历时调用：判断此 Handler 能否处理该消息 */
    boolean matches(String text);

    /**
     * 处理消息。
     *
     * @param ctx 消息上下文（含发送人、内容、图片/语音数据、回复能力）
     * @throws Exception 处理或发送回复失败时抛出
     */
    /** matches()==true 后 AgentDispatcher 调用：执行业务逻辑，ctx.reply() 回复 */
    void handle(AgentContext ctx) throws Exception;

}
