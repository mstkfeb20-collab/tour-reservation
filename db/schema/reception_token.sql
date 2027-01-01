-- One-time screen request token, scoped to a shared visitor session and action.
CREATE TABLE reception_token (
    token_hash   CHAR(64)    NOT NULL,
    session_hash CHAR(64)    NOT NULL,
    action       VARCHAR(100) NOT NULL,
    reservation_quote JSONB,
    expires_at   TIMESTAMPTZ NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_by   VARCHAR(64) NOT NULL,
    updated_by   VARCHAR(64) NOT NULL,
    CONSTRAINT pk_reception_token PRIMARY KEY (token_hash),
    CONSTRAINT fk_reception_token_session FOREIGN KEY (session_hash)
        REFERENCES app_session (session_hash) ON DELETE CASCADE,
    CONSTRAINT ck_reception_token_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_reception_token_session_hash CHECK (session_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_reception_token_action CHECK (length(action) > 0),
    CONSTRAINT ck_reception_token_expiry CHECK (expires_at > created_at)
);

CREATE INDEX ix_reception_token_expiry ON reception_token (expires_at);

COMMENT ON TABLE reception_token IS '一意な受付トークンを共有DBに保存し、状態変更の重複受付を防ぐ';
COMMENT ON COLUMN reception_token.token_hash IS '受付トークンのSHA-256。平文は応答にのみ含め、保存しない';
COMMENT ON COLUMN reception_token.session_hash IS '受付トークンを発行した共有セッションのハッシュ';
COMMENT ON COLUMN reception_token.action IS 'トークンを利用できる画面操作';
COMMENT ON COLUMN reception_token.reservation_quote IS '予約確認画面に表示した料金と税率。予約操作のトークンだけに入る';
COMMENT ON COLUMN reception_token.expires_at IS '受付トークンの有効期限。発行から12時間';
COMMENT ON COLUMN reception_token.created_at IS '受付トークンの発行日時（DB時刻）';
COMMENT ON COLUMN reception_token.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN reception_token.created_by IS '監査項目: 作成者';
COMMENT ON COLUMN reception_token.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
