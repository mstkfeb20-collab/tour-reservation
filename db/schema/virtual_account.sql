-- S-16-011 virtual_account（振込口座。マスタ。銀行から払い出された番号を投入し、割り当て状態は本システムが更新する）。
CREATE TABLE virtual_account (
    virtual_account_id BIGINT GENERATED ALWAYS AS IDENTITY,
    account_number     VARCHAR(20) NOT NULL,
    status             VARCHAR(16) NOT NULL DEFAULT 'AVAILABLE',
    reservation_id     BIGINT,
    released_on        DATE,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by         VARCHAR(64) NOT NULL,
    updated_by         VARCHAR(64) NOT NULL,
    CONSTRAINT pk_virtual_account PRIMARY KEY (virtual_account_id),
    CONSTRAINT uq_virtual_account_number UNIQUE (account_number),
    CONSTRAINT fk_virtual_account_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE SET NULL,
    CONSTRAINT ck_virtual_account_number CHECK (account_number ~ '^[0-9]{1,20}$'),
    CONSTRAINT ck_virtual_account_status CHECK (status IN ('AVAILABLE', 'ASSIGNED', 'REUSE_PENDING')),
    CONSTRAINT ck_virtual_account_state CHECK (
        (status = 'AVAILABLE' AND reservation_id IS NULL AND released_on IS NULL)
        OR (status = 'ASSIGNED' AND released_on IS NULL)
        OR (status = 'REUSE_PENDING' AND released_on IS NOT NULL))
);

CREATE UNIQUE INDEX uq_virtual_account_assigned_reservation ON virtual_account (reservation_id) WHERE status = 'ASSIGNED';
-- 予約の削除（月次J160）で外部キー（ON DELETE SET NULL）の検査が全件走査にならないよう、部分索引ではなく全行の索引を張る（S-16-011/D-05008/2）。
CREATE INDEX ix_virtual_account_reservation ON virtual_account (reservation_id);
CREATE INDEX ix_virtual_account_status ON virtual_account (status, released_on);

COMMENT ON TABLE virtual_account IS '振込口座（仮想口座）。銀行との契約が続く間は削除しない（S-16-011/D-05012/1）';
COMMENT ON COLUMN virtual_account.virtual_account_id IS '振込口座ID（システム採番）';
COMMENT ON COLUMN virtual_account.account_number IS '仮想口座番号（半角数字。銀行から払い出された番号。桁数は銀行との取り決めで確認する）。一意';
COMMENT ON COLUMN virtual_account.status IS '割り当て状態。値の意味は S-15-001/D-05005/8';
COMMENT ON COLUMN virtual_account.reservation_id IS '現在（使用中）または直前（使い回し待ち）の割り当て先の予約ID。予約の削除で空になる（ON DELETE SET NULL）';
COMMENT ON COLUMN virtual_account.released_on IS '割り当てを解いた日。使い回し待ちのときだけ入る（解いてから1年で空きに戻す。上流04 2.4）';
COMMENT ON COLUMN virtual_account.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN virtual_account.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN virtual_account.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN virtual_account.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
