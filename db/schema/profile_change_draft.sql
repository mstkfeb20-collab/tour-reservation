-- S-16-022 会員情報変更の確認待ち。受付トークンのハッシュで確認画面の世代を識別する。
CREATE TABLE profile_change_draft (
    session_hash CHAR(64) PRIMARY KEY REFERENCES app_session (session_hash) ON DELETE CASCADE,
    member_id BIGINT NOT NULL REFERENCES member (member_id) ON DELETE CASCADE,
    token_hash CHAR(64) NOT NULL,
    last_name VARCHAR(50) NOT NULL,
    first_name VARCHAR(50) NOT NULL,
    last_name_kana VARCHAR(50) NOT NULL,
    first_name_kana VARCHAR(50) NOT NULL,
    birth_date DATE NOT NULL,
    gender VARCHAR(16) NOT NULL,
    postal_code CHAR(7) NOT NULL,
    address VARCHAR(255) NOT NULL,
    phone VARCHAR(11) NOT NULL,
    email VARCHAR(254) NOT NULL,
    expected_password_hash VARCHAR(72),
    new_password_hash VARCHAR(72),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_by VARCHAR(64) NOT NULL,
    updated_by VARCHAR(64) NOT NULL,
    CONSTRAINT ck_profile_change_draft_session_hash CHECK (session_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_profile_change_draft_token_hash CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_profile_change_draft_gender CHECK (gender IN ('MALE', 'FEMALE', 'NOT_DISCLOSED')),
    CONSTRAINT ck_profile_change_draft_postal_code CHECK (postal_code ~ '^[0-9]{7}$'),
    CONSTRAINT ck_profile_change_draft_phone CHECK (phone ~ '^[0-9]{10,11}$'),
    CONSTRAINT ck_profile_change_draft_password_hashes CHECK (
        (expected_password_hash IS NULL AND new_password_hash IS NULL)
        OR (expected_password_hash IS NOT NULL AND new_password_hash IS NOT NULL)
    )
);

CREATE INDEX ix_profile_change_draft_expiry ON profile_change_draft (expires_at);

COMMENT ON TABLE profile_change_draft IS '会員情報変更の確認待ち。確定または期限切れで削除する';
COMMENT ON COLUMN profile_change_draft.session_hash IS '共有セッションのハッシュ';
COMMENT ON COLUMN profile_change_draft.member_id IS '変更対象の会員ID';
COMMENT ON COLUMN profile_change_draft.token_hash IS '確認画面の受付トークンのハッシュ';
COMMENT ON COLUMN profile_change_draft.last_name IS '氏名の姓';
COMMENT ON COLUMN profile_change_draft.first_name IS '氏名の名';
COMMENT ON COLUMN profile_change_draft.last_name_kana IS '氏名カナの姓';
COMMENT ON COLUMN profile_change_draft.first_name_kana IS '氏名カナの名';
COMMENT ON COLUMN profile_change_draft.birth_date IS '生年月日';
COMMENT ON COLUMN profile_change_draft.gender IS '性別。値の意味は S-15-001/D-05005/11';
COMMENT ON COLUMN profile_change_draft.postal_code IS '郵便番号';
COMMENT ON COLUMN profile_change_draft.address IS '住所';
COMMENT ON COLUMN profile_change_draft.phone IS '電話番号';
COMMENT ON COLUMN profile_change_draft.email IS 'メールアドレス';
COMMENT ON COLUMN profile_change_draft.expected_password_hash IS '確認時点の現在のパスワードのハッシュ';
COMMENT ON COLUMN profile_change_draft.new_password_hash IS '変更する新しいパスワードのハッシュ';
COMMENT ON COLUMN profile_change_draft.expires_at IS '確認から30分の期限';
COMMENT ON COLUMN profile_change_draft.created_at IS '作成日時';
COMMENT ON COLUMN profile_change_draft.updated_at IS '更新日時';
COMMENT ON COLUMN profile_change_draft.created_by IS '作成者';
COMMENT ON COLUMN profile_change_draft.updated_by IS '更新者';
