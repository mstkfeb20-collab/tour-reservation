-- S-16-018 bank_holiday（銀行休業日）。土日は暦から判定し、祝日・年末年始などだけを持つ。
CREATE TABLE bank_holiday (
    holiday_date DATE         NOT NULL,
    holiday_name VARCHAR(50)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by   VARCHAR(64)  NOT NULL,
    updated_by   VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_bank_holiday PRIMARY KEY (holiday_date)
);

COMMENT ON TABLE bank_holiday IS '銀行休業日。削除しない（S-16-018/D-05012/1）。祝日・年末年始など。土日は暦から判定する。その年の暦が入っているかは、その年の1月1日の行があるかで判定する（S-17-001/D-04006/5）';
COMMENT ON COLUMN bank_holiday.holiday_date IS '休業日（主キー。同じ日付は重複登録できない）';
COMMENT ON COLUMN bank_holiday.holiday_name IS '休業日の名前（50文字まで）';
COMMENT ON COLUMN bank_holiday.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN bank_holiday.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN bank_holiday.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN bank_holiday.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
