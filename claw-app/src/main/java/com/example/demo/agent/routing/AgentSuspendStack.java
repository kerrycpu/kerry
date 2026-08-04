package com.example.demo.agent.routing;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户级 Skill 挂起栈：支持「先麦当劳后恢复滴滴」等跨 Skill 场景。
 */
@Component
public class AgentSuspendStack {

    private final Map<String, Deque<SuspendFrame>> stacks = new ConcurrentHashMap<>();

    /**
     * 挂起当前 Skill 断点。
     *
     * @param userId  用户 ID
     * @param route   被挂起的路由
     * @param summary 恢复提示
     */
    public void push(String userId, AgentRoute route, String summary) {
        if (userId == null || route == null) {
            return;
        }
        stacks.computeIfAbsent(userId, k -> new ArrayDeque<>())
                .push(new SuspendFrame(route, summary == null ? "" : summary));
    }

    /**
     * 弹出最近一次挂起帧。
     *
     * @param userId 用户 ID
     * @return 挂起帧；栈空时 empty
     */
    public Optional<SuspendFrame> pop(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        Deque<SuspendFrame> deque = stacks.get(userId);
        if (deque == null || deque.isEmpty()) {
            return Optional.empty();
        }
        SuspendFrame frame = deque.pop();
        if (deque.isEmpty()) {
            stacks.remove(userId);
        }
        return Optional.of(frame);
    }

    /**
     * 查看栈顶挂起帧但不弹出。
     *
     * @param userId 用户 ID
     * @return 栈顶帧；栈空时 empty
     */
    public Optional<SuspendFrame> peek(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        Deque<SuspendFrame> deque = stacks.get(userId);
        if (deque == null || deque.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(deque.peek());
    }

    /**
     * 清除用户挂起栈。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            stacks.remove(userId);
        }
    }
}
