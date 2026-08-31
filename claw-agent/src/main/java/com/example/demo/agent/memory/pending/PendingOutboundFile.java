package com.example.demo.agent.memory.pending;

/** File staged for outbound delivery. */
public record PendingOutboundFile(byte[] bytes, String fileName) {
}
