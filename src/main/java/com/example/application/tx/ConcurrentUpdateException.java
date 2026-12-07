package com.example.application.tx;

/** 読み取り時から対象が変わっていて、やり直しの回数を使い切った。 */
public class ConcurrentUpdateException extends RuntimeException {

    public ConcurrentUpdateException(int attempts) {
        super("同時に更新されたため処理を完了できませんでした（" + attempts + "回試行）");
    }
}
