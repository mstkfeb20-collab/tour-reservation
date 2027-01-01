-- S-16-004 reservation（予約）。
-- 代表者の電話・メールの桁数は S-21-007/D-02005/2 のとおり。
CREATE TABLE reservation (
    reservation_id   BIGINT GENERATED ALWAYS AS IDENTITY,
    reservation_no   CHAR(12)    NOT NULL,
    member_id        BIGINT,
    departure_id     BIGINT      NOT NULL,
    adult_count      SMALLINT    NOT NULL,
    child_count      SMALLINT    NOT NULL,
    infant_count     SMALLINT    NOT NULL,
    total_price      INTEGER     NOT NULL,
    exclusive_price  INTEGER     NOT NULL,
    tax_amount       INTEGER     NOT NULL,
    tax_rate         NUMERIC     NOT NULL,
    status           VARCHAR(24) NOT NULL DEFAULT 'RESERVED',
    cancel_reason    VARCHAR(24),
    cancel_fee       INTEGER,
    cancelled_at     TIMESTAMPTZ,
    cancelled_by     VARCHAR(64),
    contact_phone    VARCHAR(11) NOT NULL,
    contact_email    VARCHAR(254) NOT NULL,
    representative_name        VARCHAR(100),
    representative_postal_code CHAR(7),
    representative_address     VARCHAR(255),
    payment_method   VARCHAR(16) NOT NULL,
    payment_due_date DATE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by       VARCHAR(64) NOT NULL,
    updated_by       VARCHAR(64) NOT NULL,
    CONSTRAINT pk_reservation PRIMARY KEY (reservation_id),
    CONSTRAINT uq_reservation_no UNIQUE (reservation_no),
    CONSTRAINT fk_reservation_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE SET NULL,
    CONSTRAINT fk_reservation_departure FOREIGN KEY (departure_id) REFERENCES departure (departure_id) ON DELETE RESTRICT,
    CONSTRAINT ck_reservation_no_format CHECK (reservation_no ~ '^[A-HJKMNP-Z2-9]{12}$'),
    CONSTRAINT ck_reservation_adult_count CHECK (adult_count BETWEEN 1 AND 9),
    CONSTRAINT ck_reservation_child_count CHECK (child_count >= 0 AND adult_count + child_count <= 9),
    CONSTRAINT ck_reservation_infant_count CHECK (infant_count >= 0 AND infant_count <= adult_count),
    CONSTRAINT ck_reservation_total_price CHECK (total_price >= 0),
    CONSTRAINT ck_reservation_tax_breakdown CHECK (exclusive_price >= 0 AND tax_amount >= 0
        AND tax_rate >= 0 AND total_price::BIGINT = exclusive_price::BIGINT + tax_amount::BIGINT),
    CONSTRAINT ck_reservation_status CHECK (status IN ('RESERVED', 'RESERVATION_CANCELLED')),
    CONSTRAINT ck_reservation_cancel_reason CHECK (cancel_reason IN ('CUSTOMER_CANCEL', 'CANCEL_PAYMENT_EXPIRED', 'CANCEL_TOUR_CANCELLED')),
    CONSTRAINT ck_reservation_cancel_fee CHECK (cancel_fee IS NULL OR cancel_fee >= 0),
    CONSTRAINT ck_reservation_cancel_set CHECK (
        (status = 'RESERVED' AND cancel_reason IS NULL AND cancelled_at IS NULL)
        OR (status = 'RESERVATION_CANCELLED' AND cancel_reason IS NOT NULL AND cancelled_at IS NOT NULL)),
    CONSTRAINT ck_reservation_contact_phone CHECK (contact_phone ~ '^[0-9]{10,11}$'),
    CONSTRAINT ck_reservation_payment_method CHECK (payment_method IN ('CARD', 'BANK_TRANSFER')),
    CONSTRAINT ck_reservation_due_date CHECK ((payment_method = 'BANK_TRANSFER') = (payment_due_date IS NOT NULL))
);

CREATE INDEX ix_reservation_member_departure ON reservation (member_id, departure_id);
CREATE INDEX ix_reservation_departure_status ON reservation (departure_id, status);

COMMENT ON TABLE reservation IS '予約。予約時点の代表者連絡先・旅行代金を保持する（S-20-001/D-05018/2）。出発日から7年で出発日とともに削除する';
COMMENT ON COLUMN reservation.reservation_id IS '予約ID（システム採番）';
COMMENT ON COLUMN reservation.reservation_no IS '予約番号。英数字12桁（O・I・L・0・1を除く。S-17-001/D-04012/2）。一意';
COMMENT ON COLUMN reservation.member_id IS '会員ID。退会（会員の物理削除）で空になる（ON DELETE SET NULL。S-20-001/D-05009/12）';
COMMENT ON COLUMN reservation.departure_id IS '出発日ID。出発日の削除は予約を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN reservation.adult_count IS '大人の人数（1〜9）';
COMMENT ON COLUMN reservation.child_count IS '子供の人数。大人との合計は9以下';
COMMENT ON COLUMN reservation.infant_count IS '幼児の人数。大人の人数以下。席数・料金に数えない（上流01 5.2）';
COMMENT ON COLUMN reservation.total_price IS '旅行代金（円）。予約時点の値';
COMMENT ON COLUMN reservation.exclusive_price IS '税抜合計（円）。予約時点の値';
COMMENT ON COLUMN reservation.tax_amount IS '消費税額（円）。予約時点の値';
COMMENT ON COLUMN reservation.tax_rate IS '出発日に適用した税率。予約時点の値';
COMMENT ON COLUMN reservation.status IS '予約状態。値の意味は S-15-001/D-05005/1';
COMMENT ON COLUMN reservation.cancel_reason IS '取消理由。取消済のときだけ入る。値の意味は S-15-001/D-05005/2';
COMMENT ON COLUMN reservation.cancel_fee IS '取消料（円）。取消済のとき';
COMMENT ON COLUMN reservation.cancelled_at IS '取消日時（S-16-004/D-05010/1）';
COMMENT ON COLUMN reservation.cancelled_by IS '取消主体（会員ID またはジョブID。S-16-004/D-05010/1）';
COMMENT ON COLUMN reservation.contact_phone IS '代表者の電話番号。予約時点の値。ハイフンなしの半角数字10〜11桁（S-21-007/D-02005/2）';
COMMENT ON COLUMN reservation.contact_email IS '代表者のメールアドレス。予約時点の値。254文字以下（S-21-007/D-02005/2）';
COMMENT ON COLUMN reservation.payment_method IS '支払方法。値の意味は S-15-001/D-05005/2';
COMMENT ON COLUMN reservation.payment_due_date IS '支払期限。振込のときだけ入る（S-17-001/D-04006）';
COMMENT ON COLUMN reservation.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN reservation.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN reservation.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN reservation.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
COMMENT ON COLUMN reservation.representative_name IS '代表者の氏名（予約時点の値。請求の R-04 に出す。退会・会員情報の変更で変えない。S-20-001/D-05018/10）。個人情報';
COMMENT ON COLUMN reservation.representative_postal_code IS '代表者の郵便番号（予約時点の値。S-20-001/D-05018/10）';
COMMENT ON COLUMN reservation.representative_address IS '代表者の住所（予約時点の値。S-20-001/D-05018/10）。個人情報';
