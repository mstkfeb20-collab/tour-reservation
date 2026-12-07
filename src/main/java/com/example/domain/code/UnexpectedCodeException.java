package com.example.domain.code;

/** 想定外の列挙値・欠落値（S-11-001/D-09008/1）。値そのものは個人情報の恐れがあるためメッセージに含めない。 */
public class UnexpectedCodeException extends IllegalArgumentException {

    public UnexpectedCodeException(Class<?> type, boolean missing) {
        super(type.getSimpleName() + (missing ? "の値がありません" : "に想定外の値が指定されました"));
    }
}
