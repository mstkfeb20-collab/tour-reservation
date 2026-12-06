-- S-16-007 refund（返金）。返金額の合計が入金額を超えないことは複数行にまたがるため、DDLの制約では守らず、実装で守りテストで確かめる（S-16-007/D-05015）。
CREATE TABLE refund (
    refund_id    BIGINT GENERATED ALWAYS AS IDENTITY,
    payment_id   BIGINT      NOT NULL,
    amount       INTEGER     NOT NULL,
    reason       VARCHAR(32) NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    completed_at TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by   VARCHAR(64) NOT NULL,
    updated_by   VARCHAR(64) NOT NULL,
    CONSTRAINT pk_refund PRIMARY KEY (refund_id),
    CONSTRAINT fk_refund_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id) ON DELETE RESTRICT,
    CONSTRAINT ck_refund_amount CHECK (amount > 0),
    CONSTRAINT ck_refund_reason CHECK (reason IN (
        'OVERPAYMENT', 'CANCELLATION', 'REFUND_TOUR_CANCELLED', 'REFUND_CANCELLED_DEPOSIT',
        'REFUND_PAID_ACCOUNT_DEPOSIT', 'AFTER_DEPARTURE_DEPOSIT', 'REFUND_PARTIAL_PAYMENT_CANCEL',
        'REFUND_PARTIAL_PAYMENT_EXPIRED')),
    CONSTRAINT ck_refund_status CHECK (status IN ('PENDING', 'REFUNDED', 'HANDED_OVER')),
    CONSTRAINT ck_refund_completed CHECK ((status = 'REFUNDED') = (completed_at IS NOT NULL))
);

CREATE INDEX ix_refund_payment ON refund (payment_id);
CREATE INDEX ix_refund_status_created ON refund (status, created_at);

COMMENT ON TABLE refund IS '返金。出発日から7年保持し、出発日とともに削除する（S-16-007/D-05012/1）';
COMMENT ON COLUMN refund.refund_id IS '返金ID（システム採番）';
COMMENT ON COLUMN refund.payment_id IS '支払ID。支払の削除は返金を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN refund.amount IS '返金額（円、正の値）';
COMMENT ON COLUMN refund.reason IS '返金理由。値の意味は S-15-001/D-05005/9';
COMMENT ON COLUMN refund.status IS '返金の状態。値の意味は S-15-001/D-05005/14';
COMMENT ON COLUMN refund.completed_at IS '返金完了日時（S-16-007/D-05010/1）。返金済（REFUNDED）のときだけ入る。返金待ち・窓口対応へ引継ぎ（HANDED_OVER）は空（S-15-001/D-05005/14）';
COMMENT ON COLUMN refund.created_at IS '監査項目: 作成日時。返金対象を作成した日時（S-16-007/D-05008/1）';
COMMENT ON COLUMN refund.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN refund.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN refund.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
