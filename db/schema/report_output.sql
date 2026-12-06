-- S-16-017 report_output（帳票出力履歴）。1回の出力（RUN）と、その出力対象（TARGET）を同じテーブルに持つ。外部キーは張らない（S-16-017/D-05003/1）。
CREATE TABLE report_output (
    report_output_id BIGINT GENERATED ALWAYS AS IDENTITY,
    row_kind         VARCHAR(6)  NOT NULL,
    report_id        VARCHAR(5)  NOT NULL,
    business_date    DATE        NOT NULL,
    output_no        SMALLINT    NOT NULL,
    destination      VARCHAR(100),
    target_count     INTEGER,
    target_type      VARCHAR(6),
    target_id        BIGINT,
    status           VARCHAR(6),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by       VARCHAR(64) NOT NULL,
    updated_by       VARCHAR(64) NOT NULL,
    CONSTRAINT pk_report_output PRIMARY KEY (report_output_id),
    CONSTRAINT ck_report_output_kind CHECK (row_kind IN ('RUN', 'TARGET')),
    CONSTRAINT ck_report_output_output_no CHECK (output_no >= 1),
    CONSTRAINT ck_report_output_target_count CHECK (target_count IS NULL OR target_count >= 0),
    CONSTRAINT ck_report_output_target_type CHECK (target_type IN ('REFUND', 'CLAIM')),
    CONSTRAINT ck_report_output_status CHECK (status IN ('OUTPUT')),
    CONSTRAINT ck_report_output_run CHECK (
        row_kind <> 'RUN'
        OR (destination IS NOT NULL AND target_count IS NOT NULL
            AND target_type IS NULL AND target_id IS NULL AND status IS NULL)),
    CONSTRAINT ck_report_output_target CHECK (
        row_kind <> 'TARGET'
        OR (target_type IS NOT NULL AND target_id IS NOT NULL AND status IS NOT NULL
            AND destination IS NULL AND target_count IS NULL))
);

CREATE UNIQUE INDEX uq_report_output_run ON report_output (report_id, business_date, output_no) WHERE row_kind = 'RUN';
CREATE UNIQUE INDEX uq_report_output_target ON report_output (report_id, target_type, target_id) WHERE row_kind = 'TARGET';
CREATE INDEX ix_report_output_target_id ON report_output (target_type, target_id) WHERE row_kind = 'TARGET';
CREATE INDEX ix_report_output_business_date ON report_output (business_date, report_id);

COMMENT ON TABLE report_output IS '帳票出力履歴。出力対象の行は対象の返金・請求と同じ出発日から7年、出力の行は出発日を持たないため業務日付から7年で月次J160が削除する（S-16-017/D-05012/2）';
COMMENT ON COLUMN report_output.report_output_id IS '出力履歴ID（システム採番）';
COMMENT ON COLUMN report_output.row_kind IS '行の種別。RUN（1回の出力）・TARGET（出力対象）。値の意味は S-15-001/D-05005/16';
COMMENT ON COLUMN report_output.report_id IS '帳票ID（R-03・R-04）';
COMMENT ON COLUMN report_output.business_date IS '業務日付';
COMMENT ON COLUMN report_output.output_no IS '出力回（同じ業務日付・帳票の再実行で増やす。1以上）';
COMMENT ON COLUMN report_output.destination IS '出力先。出力（RUN）の行だけ';
COMMENT ON COLUMN report_output.target_count IS '対象件数。出力（RUN）の行だけ。0件の出力も記録する';
COMMENT ON COLUMN report_output.target_type IS '対象種別。値の意味は S-15-001/D-05005/16。出力対象（TARGET）の行だけ。対象はIDで指し外部キーは張らない';
COMMENT ON COLUMN report_output.target_id IS '対象ID（返金ID・請求ID）。出力対象（TARGET）の行だけ';
COMMENT ON COLUMN report_output.status IS '出力対象の状態。値の意味は S-15-001/D-05005/12。出力対象（TARGET）の行だけ';
COMMENT ON COLUMN report_output.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN report_output.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN report_output.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN report_output.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
