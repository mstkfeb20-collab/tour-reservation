-- S-16-013 payment_order（決済注文）。予約成立前から存在し、成立後も照会・取消に必要な情報を残す。決済トークンは保持しない。
CREATE TABLE payment_order (
    payment_order_no    VARCHAR(64) NOT NULL,
    operation_key       VARCHAR(64) NOT NULL,
    reservation_hold_id BIGINT,
    reservation_id      BIGINT,
    amount              INTEGER     NOT NULL,
    status              VARCHAR(10) NOT NULL DEFAULT 'PENDING',
    card_payment_no     VARCHAR(64),
    reservation_input   JSONB       NOT NULL,
    settled_at          TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by          VARCHAR(64) NOT NULL,
    updated_by          VARCHAR(64) NOT NULL,
    CONSTRAINT pk_payment_order PRIMARY KEY (payment_order_no),
    CONSTRAINT fk_payment_order_hold FOREIGN KEY (reservation_hold_id) REFERENCES reservation_hold (reservation_hold_id) ON DELETE SET NULL,
    CONSTRAINT fk_payment_order_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT ck_payment_order_amount CHECK (amount > 0),
    CONSTRAINT ck_payment_order_status CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'UNKNOWN', 'CANCELLED'))
);

CREATE INDEX ix_payment_order_operation ON payment_order (operation_key);
CREATE INDEX ix_payment_order_hold ON payment_order (reservation_hold_id);
CREATE INDEX ix_payment_order_reservation ON payment_order (reservation_id);

COMMENT ON TABLE payment_order IS '決済注文。成立した予約は予約と同じ期間、不成立は決済日（定まらなければ作成日）から7年保持して削除する（S-20-001/D-05009/9・/17）';
COMMENT ON COLUMN payment_order.payment_order_no IS '決済注文番号（UUIDを元にシステムが採番。予約番号とは別。S-16-013/D-05002/1）。照会・再送に同じ番号を使う';
COMMENT ON COLUMN payment_order.operation_key IS '予約操作の識別子。同じ操作の決済やり直し（最大3回）は同じ値で、注文番号だけが変わる';
COMMENT ON COLUMN payment_order.reservation_hold_id IS '仮押さえID。仮押さえの削除で空になる（ON DELETE SET NULL。S-20-001/D-05009/12）';
COMMENT ON COLUMN payment_order.reservation_id IS '予約ID。予約成立後に設定する。成立時は予約より先に決済注文を削除する（削除を妨げる）';
COMMENT ON COLUMN payment_order.amount IS '決済金額（円、正の値）。照会・取消のため自分の列に持つ';
COMMENT ON COLUMN payment_order.status IS '決済注文の状態。値の意味は S-15-001/D-05005/12。結果が未確定（決済中・結果不明）の間は削除しない';
COMMENT ON COLUMN payment_order.card_payment_no IS '決済代行の決済番号。決済結果の受領後に入る（S-24-001/D-07008/1）';
COMMENT ON COLUMN payment_order.reservation_input IS '予約成立に要る入力（決済トークンは含めない。S-14-001/D-11009/1）';
COMMENT ON COLUMN payment_order.settled_at IS '決済日時。決済日が定まらない不成立の注文は空で、作成日時を7年の起点とする（S-20-001/D-05009/17）';
COMMENT ON COLUMN payment_order.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN payment_order.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN payment_order.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN payment_order.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
