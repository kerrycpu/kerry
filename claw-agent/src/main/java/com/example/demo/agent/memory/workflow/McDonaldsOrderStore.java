package com.example.demo.agent.memory.workflow;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 用户 session 内麦当劳订单列表，避免查单/取消误路由到滴滴。
 */
public final class McDonaldsOrderStore {

    private final Map<String, CopyOnWriteArrayList<Entry>> orders = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public McDonaldsOrderStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 追加订单记录。
     *
     * @param userId 用户 ID
     * @param record 订单
     */
    public void add(String userId, McDonaldsOrderRecord record) {
        if (userId == null || record == null || record.orderId() == null || record.orderId().isBlank()) {
            return;
        }
        orders.computeIfAbsent(userId, ignored -> new CopyOnWriteArrayList<>())
                .add(new Entry(record, clock.millis()));
    }

    /**
     * 更新订单状态。
     *
     * @param userId  用户 ID
     * @param orderId 订单号
     * @param status  新状态
     */
    public void updateStatus(String userId, String orderId, String status) {
        if (userId == null || orderId == null) {
            return;
        }
        CopyOnWriteArrayList<Entry> list = orders.get(userId);
        if (list == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            Entry entry = list.get(i);
            if (orderId.equals(entry.record().orderId())) {
                McDonaldsOrderRecord updated = new McDonaldsOrderRecord(
                        entry.record().orderId(), entry.record().summary(), status);
                list.set(i, new Entry(updated, entry.createdAtMillis()));
                return;
            }
        }
    }

    /**
     * 列出未过期的 session 订单。
     *
     * @param userId 用户 ID
     * @return 订单列表
     */
    public List<McDonaldsOrderRecord> list(String userId) {
        if (userId == null) {
            return List.of();
        }
        CopyOnWriteArrayList<Entry> list = orders.get(userId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        long now = clock.millis();
        List<McDonaldsOrderRecord> result = new ArrayList<>();
        for (Entry entry : list) {
            if (now - entry.createdAtMillis() < memoryTtl.toMillis()) {
                result.add(entry.record());
            }
        }
        return result;
    }

    /**
     * 最近一条有效订单。
     *
     * @param userId 用户 ID
     * @return 最近订单；无则 empty
     */
    public java.util.Optional<McDonaldsOrderRecord> latest(String userId) {
        List<McDonaldsOrderRecord> list = list(userId);
        if (list.isEmpty()) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(list.get(list.size() - 1));
    }

    /**
     * 清除用户订单记录。
     *
     * @param userId 用户 ID
     */
    public void clear(String userId) {
        if (userId != null) {
            orders.remove(userId);
        }
    }

    public void cleanupExpired() {
        long now = clock.millis();
        orders.entrySet().removeIf(entry -> {
            entry.getValue().removeIf(value -> now - value.createdAtMillis() >= memoryTtl.toMillis());
            return entry.getValue().isEmpty();
        });
    }

    private record Entry(McDonaldsOrderRecord record, long createdAtMillis) {
    }
}
