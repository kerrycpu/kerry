package com.example.demo.agent.memory.workflow;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 用户 session 内滴滴订单列表，供 list_orders 与 prompt 注入。
 */
public final class DidiOrderStore {

    private final Map<String, CopyOnWriteArrayList<Entry>> orders = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration memoryTtl;

    public DidiOrderStore(Clock clock, Duration memoryTtl) {
        this.clock = clock;
        this.memoryTtl = memoryTtl;
    }

    /**
     * 追加一条订单记录。
     *
     * @param userId 用户 ID
     * @param record 订单信息
     */
    public void add(String userId, DidiOrderRecord record) {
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
                DidiOrderRecord updated = new DidiOrderRecord(
                        entry.record().orderId(),
                        entry.record().origin(),
                        entry.record().destination(),
                        entry.record().carType(),
                        status);
                list.set(i, new Entry(updated, entry.createdAtMillis()));
                return;
            }
        }
    }

    /**
     * 列出有效订单（未过期）。
     *
     * @param userId 用户 ID
     * @return 订单列表，按创建时间正序
     */
    public List<DidiOrderRecord> list(String userId) {
        if (userId == null) {
            return List.of();
        }
        CopyOnWriteArrayList<Entry> list = orders.get(userId);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        long now = clock.millis();
        List<DidiOrderRecord> result = new ArrayList<>();
        for (Entry entry : list) {
            if (now - entry.createdAtMillis() < memoryTtl.toMillis()) {
                result.add(entry.record());
            }
        }
        return result;
    }

    /**
     * 清除用户全部订单记录。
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

    private record Entry(DidiOrderRecord record, long createdAtMillis) {}
}
