package com.example.demo.agent;

import java.util.function.Supplier;

/**
 * 当前线程是否仍有排队追加消息（由 com.example.demo.ilink.MessageProcessingService 设置）。
 */
public final class PendingMessageCheck {

    private static final ThreadLocal<Supplier<Boolean>> CHECKER = new ThreadLocal<>();

    private PendingMessageCheck() {
    }

    public static void set(Supplier<Boolean> checker) {
        CHECKER.set(checker);
    }

    public static Supplier<Boolean> get() {
        return CHECKER.get();
    }

    public static void clear() {
        CHECKER.remove();
    }
}