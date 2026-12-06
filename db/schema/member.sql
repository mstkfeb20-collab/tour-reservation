-- S-16-001 member（会員）。適用順は番号順（外部キーの参照先を先に作る）。
-- 桁数は S-21-001/D-02005/1・/2 のとおり。監査項目は S-11-001/D-05010 のとおり（全テーブル共通）。
CREATE TABLE member (
    member_id          BIGINT GENERATED ALWAYS AS IDENTITY,
    last_name          VARCHAR(50)  NOT NULL,
    first_name         VARCHAR(50)  NOT NULL,
    last_name_kana     VARCHAR(50)  NOT NULL,
    first_name_kana    VARCHAR(50)  NOT NULL,
    birth_date         DATE         NOT NULL,
    gender             VARCHAR(16)  NOT NULL,
    postal_code        CHAR(7)      NOT NULL,
    address            VARCHAR(255) NOT NULL,
    phone              VARCHAR(11)  NOT NULL,
    email              VARCHAR(254) NOT NULL,
    password_hash      VARCHAR(72)  NOT NULL,
    status             VARCHAR(10)  NOT NULL DEFAULT 'ACTIVE',
    failed_login_count SMALLINT     NOT NULL DEFAULT 0,
    locked_until       TIMESTAMPTZ,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
    created_by         VARCHAR(64)  NOT NULL,
    updated_by         VARCHAR(64)  NOT NULL,
    CONSTRAINT pk_member PRIMARY KEY (member_id),
    CONSTRAINT uq_member_email UNIQUE (email),
    CONSTRAINT ck_member_gender CHECK (gender IN ('MALE', 'FEMALE', 'NOT_DISCLOSED')),
    CONSTRAINT ck_member_postal_code CHECK (postal_code ~ '^[0-9]{7}$'),
    CONSTRAINT ck_member_phone CHECK (phone ~ '^[0-9]{10,11}$'),
    CONSTRAINT ck_member_status CHECK (status IN ('ACTIVE', 'LOCKED')),
    CONSTRAINT ck_member_failed_login_count CHECK (failed_login_count >= 0)
);

COMMENT ON TABLE member IS '会員。退会時は行を物理削除する（S-20-001/D-05009/4）';
COMMENT ON COLUMN member.member_id IS '会員ID（システム採番）';
COMMENT ON COLUMN member.last_name IS '氏名（漢字）の姓。1〜50文字（S-21-001/D-02005/2）';
COMMENT ON COLUMN member.first_name IS '氏名（漢字）の名。1〜50文字（S-21-001/D-02005/2）';
COMMENT ON COLUMN member.last_name_kana IS '氏名（カナ）の姓。1〜50文字（S-21-001/D-02005/2）';
COMMENT ON COLUMN member.first_name_kana IS '氏名（カナ）の名。1〜50文字（S-21-001/D-02005/2）';
COMMENT ON COLUMN member.birth_date IS '生年月日';
COMMENT ON COLUMN member.gender IS '性別。値の意味は S-15-001/D-05005/11';
COMMENT ON COLUMN member.postal_code IS '郵便番号。ハイフンなしの半角数字7桁に正規化して保存（S-12-001/D-03012/3）';
COMMENT ON COLUMN member.address IS '住所。1〜255文字（S-21-001/D-02005/2）';
COMMENT ON COLUMN member.phone IS '電話番号。ハイフンなしの半角数字10〜11桁に正規化して保存（S-12-001/D-03012/3）';
COMMENT ON COLUMN member.email IS 'メールアドレス。254文字以下。ドメイン部を小文字にそろえて保存し一意（S-11-001/D-05013/1）';
COMMENT ON COLUMN member.password_hash IS 'パスワードの不可逆ハッシュ（BCrypt。S-14-001）。平文は保存しない';
COMMENT ON COLUMN member.status IS '会員の状態。値の意味は S-15-001/D-05005/4（退会は行を削除するため保存しない）';
COMMENT ON COLUMN member.failed_login_count IS 'ログインの連続失敗回数（S-14-001/D-11009/2）';
COMMENT ON COLUMN member.locked_until IS 'ロックの解除時刻。ロック中でないときは空（S-14-001/D-11009/2）';
COMMENT ON COLUMN member.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN member.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN member.created_by IS '監査項目: 作成者。画面は会員ID、バッチはジョブID（S-11-001/D-05010/2）';
COMMENT ON COLUMN member.updated_by IS '監査項目: 更新者。画面は会員ID、バッチはジョブID（S-11-001/D-05010/2）';
