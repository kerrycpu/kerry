package com.example.demo.ilink;

import com.example.demo.agent.outbound.IlinkClientProvider;
import com.github.wechat.ilink.sdk.ILinkClient;
import org.springframework.stereotype.Component;

/**
 * 将 {@link IlinkService} 适配为 Agent 侧 {@link IlinkClientProvider}。
 */
@Component
public class IlinkClientProviderAdapter implements IlinkClientProvider {

    private final IlinkService ilinkService;

    /**
     * @param ilinkService iLink 会话服务
     */
    public IlinkClientProviderAdapter(IlinkService ilinkService) {
        this.ilinkService = ilinkService;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ILinkClient getClient() {
        return ilinkService.getClient();
    }
}
