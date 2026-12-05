-- S-16-008 claim（請求）。
CREATE TABLE claim (
    claim_id       BIGINT GENERATED ALWAYS AS IDENTITY,
    reservation_id BIGINT      NOT NULL,
    amount         INTEGER     NOT NULL,
    reason         VARCHAR(32) NOT NULL,
    reported_at    TIMESTAMPTZ,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by     VARCHAR(64) NOT NULL,
    updated_by     VARCHAR(64) NOT NULL,
    CONSTRAINT pk_claim PRIMARY KEY (claim_id),
    CONSTRAINT fk_claim_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT ck_claim_amount CHECK (amount > 0),
    CONSTRAINT ck_claim_reason CHECK (reason IN (
        'UNPAID_CANCEL', 'CLAIM_PAYMENT_EXPIRED', 'CLAIM_PARTIAL_PAYMENT_CANCEL', 'CLAIM_PARTIAL_PAYMENT_EXPIRED'))
);

CREATE INDEX ix_claim_reservation ON claim (reservation_id);
CREATE INDEX ix_claim_unreported ON claim (created_at) WHERE reported_at IS NULL;

COMMENT ON TABLE claim IS '請求。出発日から7年保持し、出発日とともに削除する（S-16-008/D-05012/1）';
COMMENT ON COLUMN claim.claim_id IS '請求ID（システム採番）';
COMMENT ON COLUMN claim.reservation_id IS '予約ID。予約の削除は請求を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN claim.amount IS '請求額（円、正の値）';
COMMENT ON COLUMN claim.reason IS '請求理由。値の意味は S-15-001/D-05005/3・/10';
COMMENT ON COLUMN claim.reported_at IS '帳票出力済み日時（S-16-008/D-05010/1）。未出力の間は空';
COMMENT ON COLUMN claim.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN claim.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN claim.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN claim.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
