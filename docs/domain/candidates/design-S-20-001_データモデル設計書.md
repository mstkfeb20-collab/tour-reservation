# 不変条件の候補：データモデル設計書

> ID 設計から転記した、システム共通の業務ルールの候補。正本ではない。

<!-- tazuna:design S-20-001 begin src=20c1df51056e（scripts/design/transcribe.py が作る。手で直さない） -->
## S-20-001 データモデル設計書：データモデル設計書

社員が各行の判定（承認・却下・保留）を決め、承認したものを invariants.md に「防ぐ層」「担保」付きで移す。

- エンティティと関連の多重度は次のとおりとする。（S-20-001/D-05018/1・エンティティと関連）　判定: 未
  ```mermaid
  erDiagram
    member o|--o{ reservation : makes
    tour ||--o{ departure : has
    departure ||--o{ reservation : receives
    reservation ||--|{ participant : includes
    reservation ||--o{ payment : paid_by
    payment ||--o{ refund : refunded_by
    reservation ||--o{ claim : billed_by
    bank_deposit }o--o| reservation : matched_to
    virtual_account ||--o{ account_assignment : has
    reservation ||--o{ account_assignment : assigned
    virtual_account o|--o{ bank_deposit : receives
    reservation }o--o{ arrangement : sent_to
    departure ||--o{ arrangement : roster_for
    member ||--o{ reservation_hold : holds
    departure ||--o{ reservation_hold : held_for
    payment_order
    outbound_request
    job_execution
    report_output
    app_session
    bank_holiday
  ```
- 予約は予約時点の代表者連絡先・旅行代金・参加者情報を保持し、会員・ツアー・出発日の後日の変更によって予約時の内容を変えない。（S-20-001/D-05018/2・エンティティと関連）　判定: 未
- 名簿の手配連携とその対象予約は複数対複数で対応し、その対応から後続連携の先行名簿を特定する（S-22-012/D-01010/3）。（S-20-001/D-05018/3・エンティティと関連）　判定: 未
- 口座割当履歴は割当日・解除日と予約を記録し、使い回し待ちの前予約および再割当前後を識別する。入金日の振り分けと同日不一致は S-22-009/D-04003/6 に従う。（S-20-001/D-05018/4・エンティティと関連）　判定: 未
- 仮押さえは共有セッションに連動するが、決済中はセッション終了後も結果確認まで保持する。決済注文は予約成立前から存在し、予約成立後も照会・取消に必要な情報を参照できる（S-11-001/D-06001/4・D-06003/5）。（S-20-001/D-05018/5・エンティティと関連）　判定: 未
- メール・返金等の送信要求、ジョブ実行状態、帳票出力履歴、銀行休業日、共有セッションを管理する。手配連携は既存の arrangement とし、外部要求の永続化は S-11-001/D-06001/3 に従う。（S-20-001/D-05018/6・エンティティと関連）　判定: 未
- 【一部未決】次の図は対応が必要なデータを示し、線は外部キーや多重度を決めるものではない。予約・仮押さえ・決済注文、共有セッションと仮押さえ、送信要求と決済・返金・決済注文、帳票出力履歴と返金・請求の具体的な関連と多重度は未決。ジョブ実行状態と銀行休業日の他のエンティティとの関連も未決。（S-20-001/D-05018/7・エンティティと関連）　判定: 未
  ```mermaid
  flowchart LR
    reservation --- payment_order
    reservation_hold --- payment_order
    app_session --- reservation_hold
    outbound_request --- payment
    outbound_request --- refund
    outbound_request --- payment_order
    report_output --- refund
    report_output --- claim
    job_execution
    bank_holiday
  ```
- 振込予約は一部入金中も支払状態を「未入金」のままとし、入金済みの額の累計を別に持つ。全額そろったら「入金済」にする（S-22-009/D-04004/1・D-04011/1）。（S-20-001/D-05018/8・エンティティと関連）　判定: 未
<!-- tazuna:design S-20-001 end -->
