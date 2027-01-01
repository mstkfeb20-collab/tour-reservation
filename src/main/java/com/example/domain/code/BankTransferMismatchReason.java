package com.example.domain.code;

/** R-02 の取消・訂正明細の理由（S-15-001/D-05005/17）。 */
public enum BankTransferMismatchReason implements Coded {
    CANCELLATION_OR_CORRECTION("取消・訂正の明細");

    private final String label;

    BankTransferMismatchReason(String label) {
        this.label = label;
    }

    @Override
    public String label() {
        return label;
    }
}
