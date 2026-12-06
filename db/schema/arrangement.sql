-- S-16-010 arrangement（手配連携）。連携番号の書式は UUID（S-22-012/D-04003/2 付近）。
-- 名簿とその対象予約の対応は、後続連携（追加・取消）から先行連携を指す列で表す（S-20-001/D-05018/3）。
CREATE TABLE arrangement (
    arrangement_id           BIGINT GENERATED ALWAYS AS IDENTITY,
    arrangement_no           UUID        NOT NULL,
    departure_id             BIGINT      NOT NULL,
    reservation_id           BIGINT,
    operation                VARCHAR(8)  NOT NULL,
    preceding_arrangement_id BIGINT,
    status                   VARCHAR(8)  NOT NULL DEFAULT 'UNSENT',
    attempt_count            SMALLINT    NOT NULL DEFAULT 0,
    next_attempt_at          TIMESTAMPTZ,
    last_sent_at             TIMESTAMPTZ,
    occurred_at              TIMESTAMPTZ NOT NULL,
    created_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at               TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by               VARCHAR(64) NOT NULL,
    updated_by               VARCHAR(64) NOT NULL,
    CONSTRAINT pk_arrangement PRIMARY KEY (arrangement_id),
    CONSTRAINT uq_arrangement_no UNIQUE (arrangement_no),
    CONSTRAINT fk_arrangement_departure FOREIGN KEY (departure_id) REFERENCES departure (departure_id) ON DELETE RESTRICT,
    CONSTRAINT fk_arrangement_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT fk_arrangement_preceding FOREIGN KEY (preceding_arrangement_id) REFERENCES arrangement (arrangement_id) ON DELETE SET NULL,
    CONSTRAINT ck_arrangement_operation CHECK (operation IN ('ROSTER', 'ADD', 'CANCEL')),
    CONSTRAINT ck_arrangement_status CHECK (status IN ('UNSENT', 'SENT', 'RETRY', 'FAILED')),
    CONSTRAINT ck_arrangement_attempt_count CHECK (attempt_count >= 0),
    CONSTRAINT ck_arrangement_target CHECK ((operation = 'ROSTER') = (reservation_id IS NULL))
);

CREATE UNIQUE INDEX uq_arrangement_roster ON arrangement (departure_id) WHERE operation = 'ROSTER';
CREATE UNIQUE INDEX uq_arrangement_reservation_operation ON arrangement (reservation_id, operation) WHERE operation IN ('ADD', 'CANCEL');
CREATE INDEX ix_arrangement_resend ON arrangement (status, next_attempt_at);
CREATE INDEX ix_arrangement_departure ON arrangement (departure_id);
-- 予約・手配連携の削除（月次J160）で外部キーの検査が全件走査にならないよう、部分索引ではなく全行の索引を張る（S-16-010/D-05008/2）。
CREATE INDEX ix_arrangement_reservation ON arrangement (reservation_id);
CREATE INDEX ix_arrangement_preceding ON arrangement (preceding_arrangement_id);

COMMENT ON TABLE arrangement IS '手配連携（手配会社への名簿・追加・取消の送信）。出発日から7年で出発日とともに削除する（S-16-010/D-05012/1）';
COMMENT ON COLUMN arrangement.arrangement_id IS '手配連携ID（システム採番）';
COMMENT ON COLUMN arrangement.arrangement_no IS '連携番号（UUID）。再送でも同じ番号を使う（S-24-003/D-06006/1）。一意';
COMMENT ON COLUMN arrangement.departure_id IS '出発日ID。出発日の削除は手配連携を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN arrangement.reservation_id IS '対象の予約ID。追加・取消のときだけ入り、名簿は空';
COMMENT ON COLUMN arrangement.operation IS '操作。値の意味は S-15-001/D-05005/6';
COMMENT ON COLUMN arrangement.preceding_arrangement_id IS '先行連携（追加・取消が待つ名簿または追加）の手配連携ID。先行連携の削除で空になる（ON DELETE SET NULL）';
COMMENT ON COLUMN arrangement.status IS '送信状態。値の意味は S-15-001/D-05005/6';
COMMENT ON COLUMN arrangement.attempt_count IS '送った回数（S-22-012/D-04004/2）';
COMMENT ON COLUMN arrangement.next_attempt_at IS '次に送る予定の日時';
COMMENT ON COLUMN arrangement.last_sent_at IS '最終送信日時（S-16-010/D-05010/1）';
COMMENT ON COLUMN arrangement.occurred_at IS '業務が起きた時刻（発生日時）。再送でも変えない（S-24-003/D-07002/3）';
COMMENT ON COLUMN arrangement.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN arrangement.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN arrangement.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN arrangement.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
