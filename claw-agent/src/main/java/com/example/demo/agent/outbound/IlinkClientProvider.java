package com.example.demo.agent.outbound;

import com.github.wechat.ilink.sdk.ILinkClient;

/**
 * 向 Agent 内核提供当前可用的 iLink 客户端（由 adapter/app 实现）。
 */
public interface IlinkClientProvider {

    /**
     * 获取当前 bot 出站客户端。
     *
     * @return 客户端；尚未登录/未就绪时可为 {@code null}
     */
    ILinkClient getClient();
}
