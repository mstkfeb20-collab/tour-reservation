package com.example.domain.outbound;

import com.example.domain.code.OutboundRequestType;
import java.util.regex.Pattern;

/**
 * 業務更新と同じトランザクションで作る送信要求（S-11-001/D-06001/3）。
 * 種別ごとの対象の持ち方は DDL の ck_outbound_request_target と同じ（メール=対象なし、返金=返金ID、全額取消=決済注文番号）。
 * 内容には決済トークン・カード情報を入れない（S-14-001/D-11009/1）。
 */
public record NewOutboundRequest(
    String requestKey, OutboundRequestType type, Long refundId, String paymentOrderNo, String payload) {

    private static final int KEY_MAX = 200;
    private static final Pattern JSON_CONTAINER = Pattern.compile("^\\s*[\\[{].*[\\]}]\\s*$", Pattern.DOTALL);

    public NewOutboundRequest {
        if (requestKey == null || requestKey.isBlank() || requestKey.length() > KEY_MAX) {
            throw new IllegalArgumentException("要求キーは1〜" + KEY_MAX + "文字で指定してください");
        }
        if (type == null) {
            throw new IllegalArgumentException("送信要求の種別がありません");
        }
        if (payload == null || !JSON_CONTAINER.matcher(payload).matches()) {
            throw new IllegalArgumentException("要求の内容は JSON のオブジェクトまたは配列で指定してください");
        }
        boolean hasRefund = refundId != null;
        boolean hasOrder = paymentOrderNo != null;
        boolean valid = switch (type) {
            case MAIL -> !hasRefund && !hasOrder;
            case REFUND -> hasRefund && !hasOrder;
            case FULL_CANCEL -> !hasRefund && hasOrder;
        };
        if (!valid) {
            throw new IllegalArgumentException("送信要求の種別と対象（返金ID・決済注文番号）が合いません");
        }
    }

    public static NewOutboundRequest mail(String requestKey, String payload) {
        return new NewOutboundRequest(requestKey, OutboundRequestType.MAIL, null, null, payload);
    }

    public static NewOutboundRequest refund(String requestKey, long refundId, String payload) {
        return new NewOutboundRequest(requestKey, OutboundRequestType.REFUND, refundId, null, payload);
    }

    public static NewOutboundRequest fullCancel(String requestKey, String paymentOrderNo, String payload) {
        return new NewOutboundRequest(requestKey, OutboundRequestType.FULL_CANCEL, null, paymentOrderNo, payload);
    }
}
