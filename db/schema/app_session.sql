-- S-16-019 app_session（共有DBセッション）。主キーはセッションIDのSHA-256（16進64文字）。平文は保存しない（S-16-019/D-05002/2）。
CREATE TABLE app_session (
    session_hash     CHAR(64)    NOT NULL,
    member_id        BIGINT,
    status           VARCHAR(8)  NOT NULL DEFAULT 'ACTIVE',
    end_reason       VARCHAR(24),
    last_activity_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    ended_at         TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_by       VARCHAR(64) NOT NULL,
    updated_by       VARCHAR(64) NOT NULL,
    CONSTRAINT pk_app_session PRIMARY KEY (session_hash),
    CONSTRAINT fk_app_session_member FOREIGN KEY (member_id) REFERENCES member (member_id) ON DELETE SET NULL,
    CONSTRAINT ck_app_session_hash CHECK (session_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_app_session_status CHECK (status IN ('ACTIVE', 'ENDED')),
    CONSTRAINT ck_app_session_end_reason CHECK (end_reason IN (
        'IDLE_TIMEOUT', 'ABSOLUTE_TIMEOUT', 'LOGOUT', 'WITHDRAWAL', 'BROWSER_CLOSED')),
    CONSTRAINT ck_app_session_ended CHECK (
        (status = 'ACTIVE' AND ended_at IS NULL AND end_reason IS NULL)
        OR (status = 'ENDED' AND ended_at IS NOT NULL AND end_reason IS NOT NULL))
);

CREATE INDEX ix_app_session_active ON app_session (last_activity_at) WHERE status = 'ACTIVE';
CREATE INDEX ix_app_session_ended ON app_session (ended_at) WHERE status = 'ENDED';

COMMENT ON TABLE app_session IS '共有DBセッション（アプリ2台で共有）。終了翌日以降に月次J160で削除できる。次の要求が来ないまま失効（無操作30分・絶対12時間）した状態がACTIVEの行も、失効の翌日以降に同じく削除できる（S-16-019/D-05012/2、S-20-001/D-05009/8）';
COMMENT ON COLUMN app_session.session_hash IS 'セッションIDのSHA-256（16進64文字の小文字）。ログに出さない（S-14-001/D-11011/5）';
COMMENT ON COLUMN app_session.member_id IS 'ログイン中の会員ID。退会（会員の物理削除）で空になる（ON DELETE SET NULL）';
COMMENT ON COLUMN app_session.status IS '共有セッションの状態。値の意味は S-15-001/D-05005/12';
COMMENT ON COLUMN app_session.end_reason IS '終了理由。終了のときだけ入る。値の意味は S-15-001/D-05005/13';
COMMENT ON COLUMN app_session.last_activity_at IS '最終活動時刻（DB時刻を1分単位で切り上げた値。後退させない。S-16-019/D-05001/2）';
COMMENT ON COLUMN app_session.ended_at IS '終了時刻。削除できる最短時期の起点';
COMMENT ON COLUMN app_session.created_at IS '監査項目: 作成日時。絶対期限12時間の起点（DB時刻。S-16-019/D-05001/2）';
COMMENT ON COLUMN app_session.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN app_session.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN app_session.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
