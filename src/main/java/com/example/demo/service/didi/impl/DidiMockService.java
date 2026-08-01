package com.example.demo.service.didi.impl;

import com.example.demo.service.didi.DidiEstimateResult;
import com.example.demo.service.didi.DidiLandmarks;
import com.example.demo.service.didi.DidiPoiCandidate;
import com.example.demo.service.didi.DidiResolveOutcome;
import com.example.demo.service.didi.DidiRideOutcome;
import com.example.demo.service.didi.DidiRideService;
import com.example.demo.service.didi.impl.DidiApiClient.DidiMcpException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 滴滴打车服务实现，直接对接滴滴出行官方 MCP Server。
 *
 * <p>通过 {@link DidiApiClient} 调用 JSON-RPC 2.0 接口。
 * 沙箱环境不产生真实订单，正式环境需 Pro 权限。</p>
 */
@Slf4j
@Service
public class DidiMockService implements DidiRideService {

    private final DidiApiClient apiClient;
    private final boolean enabled;

    /**
     * @param apiClient 滴滴 MCP HTTP 客户端
     * @param enabled   是否启用
     */
    public DidiMockService(
            DidiApiClient apiClient,
            @Value("${didi.enabled:true}") boolean enabled) {
        this.apiClient = apiClient;
        this.enabled = enabled;
    }

    @Override
    public DidiRideOutcome estimatePrice(String origin, String destination,
                                         String originLat, String originLng,
                                         String destLat, String destLng) {
        if (!enabled) {
            return DidiRideOutcome.failure("滴滴打车未启用，请设置 didi.enabled=true");
        }
        String normalizedOrigin = trim(origin);
        String normalizedDest = trim(destination);
        if (normalizedOrigin.isBlank() || normalizedDest.isBlank()) {
            return DidiRideOutcome.failure("请提供出发地和目的地");
        }

        log.info("滴滴估价：{} → {}", normalizedOrigin, normalizedDest);

        try {
            DidiEstimateResult estimate = apiClient.estimatePrice(
                    normalizedOrigin, normalizedDest,
                    trim(originLat), trim(originLng),
                    trim(destLat), trim(destLng));
            return DidiRideOutcome.estimateSuccess(
                    estimate.text(), estimate.traceId(), estimate.productCategoriesByName());
        } catch (DidiMcpException e) {
            log.warn("滴滴 MCP 估价失败: {}", e.getMessage());
            return DidiRideOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("滴滴估价异常: {}", e.getMessage());
            return DidiRideOutcome.failure("滴滴估价暂时不可用：" + e.getMessage());
        }
    }

    @Override
    public DidiResolveOutcome resolvePoi(String origin, String destination, String city) {
        if (!enabled) {
            return DidiResolveOutcome.failure("滴滴打车未启用，请设置 didi.enabled=true");
        }
        String normalizedCity = trim(city);
        String enrichedOrigin = DidiLandmarks.enrichAddress(trim(origin), normalizedCity);
        String enrichedDest = DidiLandmarks.enrichAddress(trim(destination), normalizedCity);
        if (enrichedOrigin.isBlank() || enrichedDest.isBlank()) {
            return DidiResolveOutcome.failure("请提供出发地和目的地");
        }
        log.info("滴滴 POI 解析：{} → {}", enrichedOrigin, enrichedDest);
        try {
            List<DidiPoiCandidate> originCandidates = apiClient.searchPoi(enrichedOrigin, normalizedCity);
            List<DidiPoiCandidate> destCandidates = apiClient.searchPoi(enrichedDest, normalizedCity);
            DidiPoiCandidate originPoi = originCandidates.getFirst();
            DidiPoiCandidate destPoi = destCandidates.getFirst();
            String text = formatResolveText(originPoi, destPoi);
            return DidiResolveOutcome.success(text, originPoi, destPoi, originCandidates, destCandidates);
        } catch (DidiMcpException e) {
            return DidiResolveOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("滴滴 POI 解析异常: {}", e.getMessage());
            return DidiResolveOutcome.failure("POI 解析暂时不可用：" + e.getMessage());
        }
    }

    private static String formatResolveText(DidiPoiCandidate origin, DidiPoiCandidate destination) {
        StringBuilder sb = new StringBuilder("为您解析到以下上下车点：\n\n");
        sb.append("📍 上车：").append(origin.displayName()).append('\n');
        if (origin.address() != null && !origin.address().isBlank()) {
            sb.append("   地址：").append(origin.address()).append('\n');
        }
        sb.append("📍 下车：").append(destination.displayName()).append('\n');
        if (destination.address() != null && !destination.address().isBlank()) {
            sb.append("   地址：").append(destination.address()).append('\n');
        }
        sb.append("""
                
                请确认是否正确。
                · 回复「确认」开始估价
                · 不对请直接说，如「下车改成断桥」
                · 回复「取消叫车」放弃本次""");
        return sb.toString();
    }

    @Override
    public DidiRideOutcome createOrder(String estimateTraceId, String productCategory, String phone) {
        if (!enabled) {
            return DidiRideOutcome.failure("滴滴打车未启用，请设置 didi.enabled=true");
        }
        String normalizedTraceId = trim(estimateTraceId);
        String normalizedCategory = trim(productCategory);
        if (normalizedTraceId.isBlank()) {
            return DidiRideOutcome.failure("缺少 estimate_trace_id，请先调用 estimate 估价");
        }
        if (normalizedCategory.isBlank()) {
            return DidiRideOutcome.failure("缺少 product_category，请选择 estimate 返回的车型");
        }

        log.info("滴滴下单：traceId={} productCategory={}", normalizedTraceId, normalizedCategory);

        try {
            String result = apiClient.createOrder(normalizedTraceId, normalizedCategory, trim(phone));
            return DidiRideOutcome.success(result);
        } catch (DidiMcpException e) {
            String msg = e.getMessage();
            if (msg.contains("permission") || msg.contains("auth") || msg.contains("Pro")) {
                return DidiRideOutcome.failure("下单需要滴滴 MCP Pro 权限（当前为沙箱环境），请升级或使用正式环境");
            }
            if (msg.contains("-32060") || msg.contains("免密支付")) {
                return DidiRideOutcome.failure(
                        "支付失败：请在滴滴 App 中为 MCP 授权账号开通微信或支付宝免密支付后重试");
            }
            return DidiRideOutcome.failure(msg);
        } catch (Exception e) {
            log.warn("滴滴下单异常: {}", e.getMessage());
            return DidiRideOutcome.failure("滴滴下单暂时不可用：" + e.getMessage());
        }
    }

    @Override
    public DidiRideOutcome queryOrder(String orderId) {
        if (!enabled) {
            return DidiRideOutcome.failure("滴滴打车未启用，请设置 didi.enabled=true");
        }
        String normalizedOrderId = trim(orderId);
        if (normalizedOrderId.isBlank()) {
            return DidiRideOutcome.failure("请提供订单号");
        }

        log.info("滴滴查单：{}", normalizedOrderId);

        try {
            String result = apiClient.queryOrder(normalizedOrderId);
            return DidiRideOutcome.success(result);
        } catch (DidiMcpException e) {
            return DidiRideOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("滴滴查单异常: {}", e.getMessage());
            return DidiRideOutcome.failure("滴滴查单暂时不可用：" + e.getMessage());
        }
    }

    @Override
    public DidiRideOutcome cancelOrder(String orderId) {
        if (!enabled) {
            return DidiRideOutcome.failure("滴滴打车未启用，请设置 didi.enabled=true");
        }
        String normalizedOrderId = trim(orderId);
        if (normalizedOrderId.isBlank()) {
            return DidiRideOutcome.failure("请提供订单号");
        }

        log.info("滴滴取消订单：{}", normalizedOrderId);

        try {
            String result = apiClient.cancelOrder(normalizedOrderId);
            return DidiRideOutcome.success(result);
        } catch (DidiMcpException e) {
            return DidiRideOutcome.failure(e.getMessage());
        } catch (Exception e) {
            log.warn("滴滴取消订单异常: {}", e.getMessage());
            return DidiRideOutcome.failure("滴滴取消订单暂时不可用：" + e.getMessage());
        }
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
