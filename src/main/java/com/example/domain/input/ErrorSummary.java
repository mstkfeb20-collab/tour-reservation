package com.example.domain.input;

import com.example.domain.message.MessageId;
import java.util.List;

/**
 * 画面上部に出すエラーの件数と要約（S-12-001/D-02012/1）。各エラーは該当項目の近くにも出す（項目名つき）。
 * 画面に返すエラーは項目単位でまとめる。文言はメッセージIDから引き、ここでは持たない。
 */
public record ErrorSummary(List<FieldError> errors) {

    public ErrorSummary {
        errors = List.copyOf(errors);
    }

    public static ErrorSummary none() {
        return new ErrorSummary(List.of());
    }

    public int count() {
        return errors.size();
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    public String headline() {
        return "入力内容にエラーが" + count() + "件あります。";
    }

    public record FieldError(String fieldName, MessageId message) {
    }
}
