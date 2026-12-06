-- S-16-016 job_execution（ジョブ実行状態）。ジョブIDごとの実行権の行（LEASE）と、業務日付別の実行記録（RUN）を同じテーブルに持つ。
-- 外部キーは張らない（S-16-016/D-05003/1）。
CREATE TABLE job_execution (
    job_execution_id  BIGINT GENERATED ALWAYS AS IDENTITY,
    row_kind          VARCHAR(5)   NOT NULL,
    job_id            VARCHAR(10)  NOT NULL,
    lease_owner       VARCHAR(100),
    lease_generation  BIGINT,
    lease_expires_at  TIMESTAMPTZ,
    business_date     DATE,
    run_no            SMALLINT,
    status            VARCHAR(16),
    resume_point      JSONB,
    deleted_count     INTEGER,
    started_at        TIMESTAMPTZ,
    finished_at       TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    created_by        VARCHAR(64)  NOT NULL,
    updated_by        VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_job_execution PRIMARY KEY (job_execution_id),
    CONSTRAINT ck_job_execution_kind CHECK (row_kind IN ('LEASE', 'RUN')),
    CONSTRAINT ck_job_execution_status CHECK (status IN ('RUNNING', 'SUCCEEDED', 'NEEDS_CHECK', 'RETRYABLE', 'ABNORMAL')),
    CONSTRAINT ck_job_execution_deleted_count CHECK (deleted_count IS NULL OR deleted_count >= 0),
    CONSTRAINT ck_job_execution_lease CHECK (
        row_kind <> 'LEASE'
        OR (lease_generation IS NOT NULL AND lease_expires_at IS NOT NULL
            AND business_date IS NULL AND run_no IS NULL AND status IS NULL)),
    CONSTRAINT ck_job_execution_run CHECK (
        row_kind <> 'RUN'
        OR (business_date IS NOT NULL AND run_no IS NOT NULL AND run_no >= 1 AND status IS NOT NULL
            AND lease_owner IS NULL AND lease_generation IS NULL AND lease_expires_at IS NULL))
);

CREATE UNIQUE INDEX uq_job_execution_lease ON job_execution (job_id) WHERE row_kind = 'LEASE';
CREATE UNIQUE INDEX uq_job_execution_run ON job_execution (job_id, business_date, run_no) WHERE row_kind = 'RUN';
CREATE INDEX ix_job_execution_run_status ON job_execution (job_id, business_date, status) WHERE row_kind = 'RUN';
CREATE INDEX ix_job_execution_run_finished ON job_execution (finished_at) WHERE row_kind = 'RUN';

COMMENT ON TABLE job_execution IS 'ジョブ実行状態。行の種別は実行権（LEASE）と実行記録（RUN）。実行記録は完了から1年、実行権の行は削除しない（S-20-001/D-05009/14）';
COMMENT ON COLUMN job_execution.job_execution_id IS '行ID（システム採番）';
COMMENT ON COLUMN job_execution.row_kind IS '行の種別。LEASE（ジョブIDごとの実行権）・RUN（業務日付別の実行記録）（S-16-016/D-05002/1。値は S-15-001/D-05005/16）';
COMMENT ON COLUMN job_execution.job_id IS 'ジョブID（J110など）';
COMMENT ON COLUMN job_execution.lease_owner IS '実行権の所有者。実行権の行だけ。解放後は空（S-18-001/D-08009）';
COMMENT ON COLUMN job_execution.lease_generation IS '実行権の世代。取得ごとに増やす（S-18-001/D-08009）';
COMMENT ON COLUMN job_execution.lease_expires_at IS '実行権の期限（DB時刻で判定する）';
COMMENT ON COLUMN job_execution.business_date IS '元の業務日付。実行記録の行だけ。日付をまたぐ再実行でも変えない（S-16-016/D-05002/1。値は S-15-001/D-05005/16）';
COMMENT ON COLUMN job_execution.run_no IS '実行回数。同じ業務日付の再実行で増やす（1以上）';
COMMENT ON COLUMN job_execution.status IS 'ジョブ実行の状態。実行記録の行だけ。値の意味は S-15-001/D-05005/12';
COMMENT ON COLUMN job_execution.resume_point IS '再開点（処理の続きを示す値）';
COMMENT ON COLUMN job_execution.deleted_count IS 'J160の削除件数（S-16-016/D-05001/1）';
COMMENT ON COLUMN job_execution.started_at IS '開始日時';
COMMENT ON COLUMN job_execution.finished_at IS '完了日時。保持期間1年の起点';
COMMENT ON COLUMN job_execution.created_at IS '監査項目: 作成日時（DB時刻。S-11-001/D-05010/1）';
COMMENT ON COLUMN job_execution.updated_at IS '監査項目: 更新日時（DB時刻。S-11-001/D-05010/1）';
COMMENT ON COLUMN job_execution.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN job_execution.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
