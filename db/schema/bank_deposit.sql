-- S-16-009 bank_deposit（入金明細）。項目は IF-11（S-24-002/D-07008/1）。
CREATE TABLE bank_deposit (
    bank_deposit_id    BIGINT GENERATED ALWAYS AS IDENTITY,
    inquiry_no         VARCHAR(20)  NOT NULL,
    deposit_date       DATE         NOT NULL,
    account_number     VARCHAR(20)  NOT NULL,
    virtual_account_id BIGINT,
    amount             BIGINT       NOT NULL,
    remitter_name      VARCHAR(100) NOT NULL,
    match_result       VARCHAR(32)  NOT NULL,
    reservation_id     BIGINT,
    import_job_id      VARCHAR(10)  NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by         VARCHAR(64)  NOT NULL,
    updated_by         VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_bank_deposit PRIMARY KEY (bank_deposit_id),
    CONSTRAINT uq_bank_deposit_detail UNIQUE (deposit_date, account_number, inquiry_no),
    CONSTRAINT fk_bank_deposit_virtual_account FOREIGN KEY (virtual_account_id) REFERENCES virtual_account (virtual_account_id) ON DELETE RESTRICT,
    CONSTRAINT fk_bank_deposit_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT ck_bank_deposit_amount CHECK (amount > 0),
    CONSTRAINT ck_bank_deposit_match_result CHECK (match_result IN (
        'MATCHED', 'OVERPAID', 'UNDERPAID', 'MATCH_PAID_ACCOUNT_DEPOSIT', 'MATCH_CANCELLED_DEPOSIT',
        'UNASSIGNED_ACCOUNT', 'REASSIGNMENT_DAY_DEPOSIT'))
);

CREATE INDEX ix_bank_deposit_reservation ON bank_deposit (reservation_id);
CREATE INDEX ix_bank_deposit_deposit_date ON bank_deposit (deposit_date, match_result);

COMMENT ON TABLE bank_deposit IS '入金明細。予約につながる明細は出発日から7年、つながらない明細は入金日から7年保持して削除する（S-20-001/D-05009/2）';
COMMENT ON COLUMN bank_deposit.bank_deposit_id IS '入金明細ID（システム採番）';
COMMENT ON COLUMN bank_deposit.inquiry_no IS '銀行の照会番号（IF-11）。照会番号だけでは一意にならない。入金日・入金先口座番号と合わせて明細を区別し、同じ明細は再取込しない（S-24-002/D-06006/2）。桁数と一意の範囲は銀行との取り決めで確認する';
COMMENT ON COLUMN bank_deposit.deposit_date IS '入金日（銀行ファイルの勘定日。起算日は使わない。S-24-002/D-07002/2）';
COMMENT ON COLUMN bank_deposit.account_number IS '入金先口座番号（銀行ファイルのとおり。割り当てのない口座も記録する）';
COMMENT ON COLUMN bank_deposit.virtual_account_id IS '入金先の振込口座ID。口座番号が登録済みのときだけ入る';
COMMENT ON COLUMN bank_deposit.amount IS '振込金額（円、正の値）';
COMMENT ON COLUMN bank_deposit.remitter_name IS '振込依頼人名（個人情報。ログに出さない）';
COMMENT ON COLUMN bank_deposit.match_result IS '突き合わせの結果。値の意味は S-15-001/D-05005/5';
COMMENT ON COLUMN bank_deposit.reservation_id IS '突き合わせた予約ID。予約につながらない入金は空。予約の削除は入金明細を先に削除してから';
COMMENT ON COLUMN bank_deposit.import_job_id IS '取り込んだジョブID（S-16-009/D-05010/1）';
COMMENT ON COLUMN bank_deposit.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN bank_deposit.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN bank_deposit.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN bank_deposit.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
