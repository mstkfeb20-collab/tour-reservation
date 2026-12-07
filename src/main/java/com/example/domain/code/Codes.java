package com.example.domain.code;

/** 物理値から列挙型を引く。想定外・欠落は拒否する（S-11-001/D-09008/1）。 */
public final class Codes {

    private Codes() {
    }

    public static <E extends Enum<E> & Coded> E of(Class<E> type, String code) {
        if (code == null) {
            throw new UnexpectedCodeException(type, true);
        }
        for (E value : type.getEnumConstants()) {
            if (value.persisted() && value.code().equals(code)) {
                return value;
            }
        }
        throw new UnexpectedCodeException(type, false);
    }
}
