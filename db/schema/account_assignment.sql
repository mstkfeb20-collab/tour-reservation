-- S-16-015 account_assignment（口座割当履歴）。履歴同士の外部キーは持たない（S-16-015/D-05003/1）。
CREATE TABLE account_assignment (
    account_assignment_id BIGINT GENERATED ALWAYS AS IDENTITY,
    virtual_account_id    BIGINT      NOT NULL,
    reservation_id        BIGINT      NOT NULL,
    assigned_at           TIMESTAMPTZ NOT NULL,
    released_on           DATE,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by            VARCHAR(64) NOT NULL,
    updated_by            VARCHAR(64) NOT NULL,
    CONSTRAINT pk_account_assignment PRIMARY KEY (account_assignment_id),
    CONSTRAINT fk_account_assignment_account FOREIGN KEY (virtual_account_id) REFERENCES virtual_account (virtual_account_id) ON DELETE RESTRICT,
    CONSTRAINT fk_account_assignment_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT
);

CREATE UNIQUE INDEX uq_account_assignment_current ON account_assignment (virtual_account_id) WHERE released_on IS NULL;
CREATE INDEX ix_account_assignment_account_assigned ON account_assignment (virtual_account_id, assigned_at);
CREATE INDEX ix_account_assignment_assigned_at ON account_assignment (assigned_at);
CREATE INDEX ix_account_assignment_reservation ON account_assignment (reservation_id);

COMMENT ON TABLE account_assignment IS '口座割当履歴。予約と同じ出発日で削除する。予約の削除前にその予約の履歴を削除する（S-20-001/D-05009/11）';
COMMENT ON COLUMN account_assignment.account_assignment_id IS '履歴ID（システム採番）';
COMMENT ON COLUMN account_assignment.virtual_account_id IS '振込口座ID（削除を妨げる設定）';
COMMENT ON COLUMN account_assignment.reservation_id IS '割当先の予約ID（削除を妨げる設定。予約より先に履歴を削除する）';
COMMENT ON COLUMN account_assignment.assigned_at IS '割当日時';
COMMENT ON COLUMN account_assignment.released_on IS '割当解除日。現行の割当は空で、口座につき1件まで';
COMMENT ON COLUMN account_assignment.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN account_assignment.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN account_assignment.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN account_assignment.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
