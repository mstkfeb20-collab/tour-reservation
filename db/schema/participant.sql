-- S-16-005 participant（参加者）。
-- 氏名・カナの桁数は S-21-007/D-02005/2（会員の S-21-001/D-02005/2 にそろえる）。
CREATE TABLE participant (
    participant_id   BIGINT GENERATED ALWAYS AS IDENTITY,
    reservation_id   BIGINT      NOT NULL,
    display_order    SMALLINT    NOT NULL,
    last_name        VARCHAR(50) NOT NULL,
    first_name       VARCHAR(50) NOT NULL,
    last_name_kana   VARCHAR(50) NOT NULL,
    first_name_kana  VARCHAR(50) NOT NULL,
    gender           VARCHAR(16) NOT NULL,
    birth_date       DATE        NOT NULL,
    participant_type VARCHAR(8)  NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by       VARCHAR(64) NOT NULL,
    updated_by       VARCHAR(64) NOT NULL,
    CONSTRAINT pk_participant PRIMARY KEY (participant_id),
    CONSTRAINT uq_participant_order UNIQUE (reservation_id, display_order),
    CONSTRAINT fk_participant_reservation FOREIGN KEY (reservation_id) REFERENCES reservation (reservation_id) ON DELETE RESTRICT,
    CONSTRAINT ck_participant_order CHECK (display_order BETWEEN 1 AND 18),
    CONSTRAINT ck_participant_gender CHECK (gender IN ('MALE', 'FEMALE', 'NOT_DISCLOSED')),
    CONSTRAINT ck_participant_type CHECK (participant_type IN ('ADULT', 'CHILD', 'INFANT'))
);

COMMENT ON TABLE participant IS '参加者。予約1件につき最大18人（S-16-005/D-05011/1）。退会では削除しない';
COMMENT ON COLUMN participant.participant_id IS '参加者ID（システム採番）';
COMMENT ON COLUMN participant.reservation_id IS '予約ID。予約の削除は参加者を先に削除してから（削除を妨げる）';
COMMENT ON COLUMN participant.display_order IS '参加者の表示順（1〜18。1が会員本人）';
COMMENT ON COLUMN participant.last_name IS '氏名（漢字）の姓。1〜50文字（S-21-007/D-02005/2）';
COMMENT ON COLUMN participant.first_name IS '氏名（漢字）の名。1〜50文字（S-21-007/D-02005/2）';
COMMENT ON COLUMN participant.last_name_kana IS '氏名（カナ）の姓。1〜50文字（S-21-007/D-02005/2）';
COMMENT ON COLUMN participant.first_name_kana IS '氏名（カナ）の名。1〜50文字（S-21-007/D-02005/2）';
COMMENT ON COLUMN participant.gender IS '性別。値の意味は S-15-001/D-05005/11';
COMMENT ON COLUMN participant.birth_date IS '生年月日';
COMMENT ON COLUMN participant.participant_type IS '参加者区分（出発日時点の年齢で確定した値）。値の意味は S-15-001/D-05005/4';
COMMENT ON COLUMN participant.created_at IS '監査項目: 作成日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN participant.updated_at IS '監査項目: 更新日時（S-11-001/D-05010/1）';
COMMENT ON COLUMN participant.created_by IS '監査項目: 作成者（S-11-001/D-05010/2）';
COMMENT ON COLUMN participant.updated_by IS '監査項目: 更新者（S-11-001/D-05010/2）';
