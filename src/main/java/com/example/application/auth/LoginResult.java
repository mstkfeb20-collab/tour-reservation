package com.example.application.auth;

import com.example.domain.message.MessageId;

/** ログインの結果。失敗は例外ではなく戻り値で返す（例外だと失敗回数の更新が取り消されるため）。 */
public sealed interface LoginResult {

    /** 成功。sessionId は新しく作ったセッションのID（ログイン前のIDは引き継がない）。 */
    record Success(long memberId, String sessionId) implements LoginResult {
    }

    /** 失敗。メール不明とパスワード不一致は区別しない（E-00002）。ロック中は E-00005。 */
    record Failure(MessageId message) implements LoginResult {
    }
}
