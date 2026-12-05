-- S-16-012 reservation_hold（仮押さえ）。有効な仮押さえは会員につき1件（部分一意索引。S-11-001/D-06003/10）。
CREATE TABLE reservation_hold (
    reservation_hold_id BIGINT GENERATED ALWAYS AS IDENTITY,
    member_id           BIGINT,
    departure_id        BIGINT      NOT NULL,
    adult_seats         SMALLINT    NOT NULL,
    child_seats         SMALLINT    NOT NULL,
    session_hash        CHAR(64),
    status              VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
    in_payment          BOOLEAN     NOT NULL DEFAULT FALSE,
    held_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at          TIMESTAMPTZ NOT NULL,
    ended_at            TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by          VARCHAR(64) NOT NULL,
    updated_by          VARCHAR(64) NOT NULL,
    CONSTRAINT pk_reservation_hold PRIMARY KEY (reservation_hold_id),
    CONSTRAINT fk_reservation_hold_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE SET NULL,
    CONSTRAINT fk_reservation_hold_departure FOREIGN KEY (departure_id) REFERENCES departure (departure_id) ON DELETE RESTRICT,
    CONSTRAINT fk_reservation_hold_session FOREIGN KEY (session_hash) REFERENCES app_session (session_hash) ON DELETE SET NULL,
    CONSTRAINT ck_reservation_hold_seats CHECK (adult_seats >= 1 AND child_seats >= 0 AND adult_seats + child_seats <= 9),
    CONSTRAINT ck_reservation_hold_status CHECK (status IN ('ACTIVE', 'RELEASED', 'CONVERTED')),
    CONSTRAINT ck_reservation_hold_ended CHECK ((status = 'ACTIVE') = (ended_at IS NULL)),
    CONSTRAINT ck_reservation_hold_in_payment CHECK (NOT in_payment OR status = 'ACTIVE')
);

CREATE UNIQUE INDEX uq_reservation_hold_active_member ON reservation_hold (member_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_reservation_hold_departure_active ON reservation_hold (departure_id) WHERE status = 'ACTIVE';
CREATE INDEX ix_reservation_hold_session ON reservation_hold (session_hash);
CREATE INDEX ix_reservation_hold_ended ON reservation_hold (ended_at) WHERE status <> 'ACTIVE';

COMMENT ON TABLE reservation_hold IS '仮押さえ。終了（解放または予約への移行）から1か月以降に月次J160で削除できる（S-20-001/D-05009/8）';
COMMENT ON COLUMN reservation_hold.reservation_hold_id IS '仮押さえID（システム採番）';
COMMENT ON COLUMN reservation_hold.member_id IS '会員ID。退会（会員の物理削除）で空になる（ON DELETE SET NULL。S-20-001/D-05009/12）';
COMMENT ON COLUMN reservation_hold.departure_id IS '出発日ID。出発日の削除は仮押さえを先に削除してから（削除を妨げる。S-16-012/D-05003/1）';
COMMENT ON COLUMN reservation_hold.adult_seats IS '押さえた大人の席数（1以上）。幼児は数えない';
COMMENT ON COLUMN reservation_hold.child_seats IS '押さえた子供の席数。大人との合計は9以下';
COMMENT ON COLUMN reservation_hold.session_hash IS '共有セッションのハッシュ。セッションの削除で空になる（ON DELETE SET NULL）';
COMMENT ON COLUMN reservation_hold.status IS '仮押さえの状態。値の意味は S-15-001/D-05005/12';
COMMENT ON COLUMN reservation_hold.in_payment IS '決済中か。決済中も状態は有効のまま。決済結果が未確定の間は解放・削除しない（S-11-001/D-06003/5）';
COMMENT ON COLUMN reservation_hold.held_at IS '押さえた時刻';
COMMENT ON COLUMN reservation_hold.expires_at IS '期限（無操作30分・絶対12時間に基づく。S-16-019/D-05001/3）';
COMMENT ON COLUMN reservation_hold.ended_at IS '終了時刻（解放または予約への移行）。削除できる最短時期の起点';
COMMENT ON COLUMN reservation_hold.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN reservation_hold.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN reservation_hold.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN reservation_hold.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
