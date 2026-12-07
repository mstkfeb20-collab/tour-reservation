package com.example.domain.code;

/** 性別（S-15-001/D-05005/11） */
public enum Gender implements Coded {
    MALE("男性"), FEMALE("女性"), NOT_DISCLOSED("回答しない");

    private final String label;

    Gender(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
