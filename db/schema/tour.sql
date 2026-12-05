-- S-16-002 tour（ツアー。マスタ）。
CREATE TABLE tour (
    tour_id     BIGINT GENERATED ALWAYS AS IDENTITY,
    tour_name   VARCHAR(200) NOT NULL,
    destination VARCHAR(20)  NOT NULL,
    days        SMALLINT     NOT NULL,
    tour_type   VARCHAR(16)  NOT NULL,
    itinerary   TEXT         NOT NULL,
    inclusions  TEXT         NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by  VARCHAR(64)  NOT NULL,
    updated_by  VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_tour PRIMARY KEY (tour_id),
    CONSTRAINT ck_tour_days CHECK (days >= 1),
    CONSTRAINT ck_tour_type CHECK (tour_type IN ('OVERNIGHT', 'DAY_TRIP'))
);

CREATE INDEX ix_tour_destination_type ON tour (destination, tour_type);

COMMENT ON TABLE tour IS 'ツアー（内容）。削除しない（S-20-001/D-05009/3）';
COMMENT ON COLUMN tour.tour_id IS 'ツアーID（システム採番）';
COMMENT ON COLUMN tour.tour_name IS 'ツアー名';
COMMENT ON COLUMN tour.destination IS '目的地（都道府県）';
COMMENT ON COLUMN tour.days IS '日数（1以上）';
COMMENT ON COLUMN tour.tour_type IS 'ツアー区分。値の意味は S-15-001/D-05005/1';
COMMENT ON COLUMN tour.itinerary IS '行程';
COMMENT ON COLUMN tour.inclusions IS '含まれるもの';
COMMENT ON COLUMN tour.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN tour.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN tour.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN tour.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
