-- S-16-003 departure（出発日。マスタ。残席と催行状態は本システムが更新する）。
CREATE TABLE departure (
    departure_id     BIGINT GENERATED ALWAYS AS IDENTITY,
    tour_id          BIGINT      NOT NULL,
    departure_date   DATE        NOT NULL,
    capacity         SMALLINT    NOT NULL,
    remaining_seats  SMALLINT    NOT NULL,
    adult_price      INTEGER     NOT NULL,
    child_price      INTEGER     NOT NULL,
    min_participants SMALLINT    NOT NULL,
    status           VARCHAR(24) NOT NULL DEFAULT 'RECRUITING',
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by       VARCHAR(64) NOT NULL,
    updated_by       VARCHAR(64) NOT NULL,
    CONSTRAINT pk_departure PRIMARY KEY (departure_id),
    CONSTRAINT fk_departure_tour FOREIGN KEY (tour_id) REFERENCES tour (tour_id) ON DELETE RESTRICT,
    CONSTRAINT ck_departure_capacity CHECK (capacity >= 1),
    CONSTRAINT ck_departure_remaining_seats CHECK (remaining_seats >= 0 AND remaining_seats <= capacity),
    CONSTRAINT ck_departure_adult_price CHECK (adult_price >= 0),
    CONSTRAINT ck_departure_child_price CHECK (child_price >= 0),
    CONSTRAINT ck_departure_min_participants CHECK (min_participants >= 1 AND min_participants <= capacity),
    CONSTRAINT ck_departure_status CHECK (status IN ('RECRUITING', 'CONFIRMED', 'DEPARTURE_CANCELLED'))
);

CREATE INDEX ix_departure_tour_date ON departure (tour_id, departure_date);
CREATE INDEX ix_departure_status_date ON departure (status, departure_date);

COMMENT ON TABLE departure IS '出発日（開催データ）。出発日から7年で予約等とともに削除する（S-20-001/D-05009/3・/7）';
COMMENT ON COLUMN departure.departure_id IS '出発日ID（システム採番）';
COMMENT ON COLUMN departure.tour_id IS 'ツアーID。ツアーは削除しない（削除を妨げる）';
COMMENT ON COLUMN departure.departure_date IS '出発日';
COMMENT ON COLUMN departure.capacity IS '定員（1以上）';
COMMENT ON COLUMN departure.remaining_seats IS '残席。0以上、定員以下（S-20-001/D-05019/3）';
COMMENT ON COLUMN departure.adult_price IS '大人料金（円、0以上）';
COMMENT ON COLUMN departure.child_price IS '子供料金（円、0以上）';
COMMENT ON COLUMN departure.min_participants IS '最少催行人数（1以上、定員以下）';
COMMENT ON COLUMN departure.status IS '催行状態。値の意味は S-15-001/D-05005/1';
COMMENT ON COLUMN departure.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN departure.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN departure.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN departure.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
