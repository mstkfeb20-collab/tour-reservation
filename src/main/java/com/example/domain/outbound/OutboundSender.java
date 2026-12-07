package com.example.domain.outbound;

import com.example.domain.code.OutboundRequestType;

/**
 * 外への要求を相手に送る入口（共通のIFクライアントの接点。S-11-001/D-01009/2）。実装は infrastructure に置き、
 * 機能の中で直接HTTP接続を書かない。トランザクションの外で呼ばれる。
 */
public interface OutboundSender {

    OutboundRequestType type();

    SendResult send(OutboundRequest request);
}
