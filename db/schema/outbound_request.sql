-- S-16-014 outbound_request（メール・返金等の送信要求）。業務更新と同じトランザクションで作る（S-11-001/D-06001/3）。
-- メールの対象は持たない（会員登録のメールのように決済・返金・決済注文のどれにも当たらない要求を含むため）。
CREATE TABLE outbound_request (
    request_id       UUID         NOT NULL,
    request_key      VARCHAR(200) NOT NULL,
    request_type     VARCHAR(16)  NOT NULL,
    refund_id        BIGINT,
    payment_order_no VARCHAR(64),
    payload          JSONB        NOT NULL,
    status           VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    attempt_count    SMALLINT     NOT NULL DEFAULT 0,
    next_attempt_at  TIMESTAMPTZ,
    result_code      VARCHAR(50),
    completed_at     TIMESTAMPTZ,
    handled_at       TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by       VARCHAR(64)  NOT NULL,
    updated_by       VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_outbound_request PRIMARY KEY (request_id),
    CONSTRAINT uq_outbound_request_key UNIQUE (request_key),
    CONSTRAINT fk_outbound_request_refund FOREIGN KEY (refund_id) REFERENCES refund (refund_id) ON DELETE RESTRICT,
    CONSTRAINT fk_outbound_request_order FOREIGN KEY (payment_order_no) REFERENCES payment_order (payment_order_no) ON DELETE RESTRICT,
    CONSTRAINT ck_outbound_request_type CHECK (request_type IN ('MAIL', 'REFUND', 'FULL_CANCEL')),
    CONSTRAINT ck_outbound_request_target CHECK (
        (request_type = 'MAIL' AND refund_id IS NULL AND payment_order_no IS NULL)
        OR (request_type = 'REFUND' AND refund_id IS NOT NULL AND payment_order_no IS NULL)
        OR (request_type = 'FULL_CANCEL' AND refund_id IS NULL AND payment_order_no IS NOT NULL)),
    CONSTRAINT ck_outbound_request_status CHECK (status IN ('PENDING', 'SENDING', 'UNKNOWN', 'RETRY', 'DONE', 'STOPPED')),
    CONSTRAINT ck_outbound_request_attempt_count CHECK (attempt_count >= 0),
    CONSTRAINT ck_outbound_request_done CHECK (status <> 'DONE' OR completed_at IS NOT NULL)
);

CREATE INDEX ix_outbound_request_unfinished ON outbound_request (status, next_attempt_at) WHERE status <> 'DONE';
CREATE INDEX ix_outbound_request_refund ON outbound_request (refund_id) WHERE refund_id IS NOT NULL;
CREATE INDEX ix_outbound_request_order ON outbound_request (payment_order_no) WHERE payment_order_no IS NOT NULL;
CREATE INDEX ix_outbound_request_completed ON outbound_request (completed_at);
CREATE INDEX ix_outbound_request_handled ON outbound_request (handled_at) WHERE handled_at IS NOT NULL;

COMMENT ON TABLE outbound_request IS 'メール・返金・全額取消の送信要求。完了（成功確認）または対応済みから90日以上保持して削除する。未完了は削除しない（S-20-001/D-05009/10）';
COMMENT ON COLUMN outbound_request.request_id IS '要求ID（UUID。システム採番）';
COMMENT ON COLUMN outbound_request.request_key IS '要求キー（種別・対象・発生契機で決まる値）。一意で、再実行で二重に作らない（S-16-014/D-05002/1）';
COMMENT ON COLUMN outbound_request.request_type IS '要求の種別。値の意味は S-15-001/D-05005/15。対象は種別ごとに refund_id・payment_order_no で持つ';
COMMENT ON COLUMN outbound_request.refund_id IS '返金の対象（返金ID）。返金要求のときだけ入る。要求を対象より先に削除する（削除を妨げる）';
COMMENT ON COLUMN outbound_request.payment_order_no IS '全額取消の対象（決済注文番号）。全額取消のときだけ入る。要求を対象より先に削除する（削除を妨げる）';
COMMENT ON COLUMN outbound_request.payload IS '要求の内容（再開・結果照合に必要な情報。決済トークン・カード情報は含めない）';
COMMENT ON COLUMN outbound_request.status IS '送信要求の状態。値の意味は S-15-001/D-05005/12';
COMMENT ON COLUMN outbound_request.attempt_count IS '試行回数（再送の記録は同じ行で持つ。S-16-014/D-05011/1）';
COMMENT ON COLUMN outbound_request.next_attempt_at IS '次回予定の日時';
COMMENT ON COLUMN outbound_request.result_code IS '直近の結果の区分（相手応答のコード。本文・個人情報は入れない）';
COMMENT ON COLUMN outbound_request.completed_at IS '完了日時（成功と確認できた日時。S-20-001/D-05009/10）';
COMMENT ON COLUMN outbound_request.handled_at IS '対応済み日時（運用担当が対応済みにした日時。通常は空。S-20-001/D-05009/10）';
COMMENT ON COLUMN outbound_request.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN outbound_request.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN outbound_request.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN outbound_request.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
