package com.example.domain.outbound;

/** 相手への送信の結果。区別が大事: 届いていないと確かな失敗だけを再送の対象にし、結果不明は無条件に再送しない。 */
public sealed interface SendResult {

    String resultCode();

    /** 相手が受け付けたと確認できた */
    record Succeeded(String resultCode) implements SendResult {
    }

    /** 相手に届いていない・受け付けられなかったと確かな失敗（接続できない、明確な拒否など） */
    record NotDelivered(String resultCode) implements SendResult {
    }

    /** 応答なし・途中切断など、相手が受け付けたかどうかが分からない */
    record Unknown(String resultCode) implements SendResult {
    }
}
