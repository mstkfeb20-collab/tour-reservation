package com.example.domain.input;

/**
 * 文字列入力の検査（S-12-001/D-03007/1）。UTF-8 で扱い、制御文字と不正な符号列を拒否する。
 * 氏名・住所などの文字範囲は項目ごとの要件で決める（ここでは見ない）。サーバ側で必ず再実行する（D-03006/1）。
 */
public final class TextInput {

    private TextInput() {
    }

    public static boolean isValid(String value) {
        if (value == null) {
            return false;
        }
        for (int i = 0; i < value.length(); ) {
            int c = value.codePointAt(i);
            if (Character.isISOControl(c) || c == 0xFFFD || !Character.isDefined(c)
                || (c >= 0xD800 && c <= 0xDFFF)
                || (c & 0xFFFE) == 0xFFFE || (c >= 0xFDD0 && c <= 0xFDEF)) {
                return false;
            }
            i += Character.charCount(c);
        }
        return true;
    }

    /** 受け取ったバイト列が正しい UTF-8 でなければ null（不正な符号列の拒否）。 */
    public static String decodeUtf8(byte[] bytes) {
        try {
            return java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return null;
        }
    }
}
