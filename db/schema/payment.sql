-- S-16-006 payment（支払）。
CREATE TABLE payment (
    payment_id           BIGINT GENERATED ALWAYS AS IDENTITY,
    reservation_id       BIGINT      NOT NULL,
    payment_method       VARCHAR(16) NOT NULL,
    amount               INTEGER     NOT NULL,
    paid_amount          INTEGER     NOT NULL DEFAULT 0,
    status               VARCHAR(24) NOT NULL,
    payment_order_no     VARCHAR(64),
    card_payment_no      VARCHAR(64),
    payment_confirmed_at TIMESTAMPTZ,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by           VARCHAR(64) NOT NULL,
    updated_by           VARCHAR(64) NOT NULL,
    CONSTRAINT pk_payment PRIMARY KEY (payment_id),
    CONSTRAINT fk_payment_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT fk_payment_order FOREIGN KEY (payment_order_no) REFERENCES payment_order (payment_order_no) ON DELETE RESTRICT,
    CONSTRAINT ck_payment_method CHECK (payment_method IN ('CARD', 'BANK_TRANSFER')),
    CONSTRAINT ck_payment_amount CHECK (amount >= 0),
    CONSTRAINT ck_payment_paid_amount CHECK (paid_amount >= 0),
    CONSTRAINT ck_payment_status CHECK (status IN ('UNPAID', 'PAID', 'NOT_REQUIRED', 'CLAIMED', 'PARTIALLY_REFUNDED', 'FULLY_REFUNDED')),
    CONSTRAINT ck_payment_card_order CHECK ((payment_method = 'CARD') = (payment_order_no IS NOT NULL))
);

CREATE INDEX ix_payment_reservation ON payment (reservation_id);
CREATE INDEX ix_payment_method_status ON payment (payment_method, status);
CREATE INDEX ix_payment_order_no ON payment (payment_order_no);

COMMENT ON TABLE payment IS '支払。出発日から7年保持し、出発日・予約とともに削除する（S-16-006/D-05012/1）';
COMMENT ON COLUMN payment.payment_id IS '支払ID（システム採番）';
COMMENT ON COLUMN payment.reservation_id IS '予約ID。予約の削除は支払を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN payment.payment_method IS '支払方法。値の意味は S-15-001/D-05005/2';
COMMENT ON COLUMN payment.amount IS '支払うべき金額（旅行代金。円）';
COMMENT ON COLUMN payment.paid_amount IS '入金済みの額の累計（円）。振込の一部入金中は状態が未入金のまま増える。旅行代金に達したら入金済とする（S-16-006/D-05001/1）';
COMMENT ON COLUMN payment.status IS '支払状態。値の意味は S-15-001/D-05005/3';
COMMENT ON COLUMN payment.payment_order_no IS '決済注文番号。カードのときだけ入る。決済注文の削除は支払を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN payment.card_payment_no IS '決済代行の決済番号（カード）';
COMMENT ON COLUMN payment.payment_confirmed_at IS '入金確認日時（S-16-006/D-05010/1）';
COMMENT ON COLUMN payment.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN payment.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN payment.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN payment.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
