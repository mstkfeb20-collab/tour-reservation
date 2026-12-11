# ルール違反の記録

レビューで指摘した人が1行ずつ追記する。月に1回、案件リーダーが見返してハーネスを直す（`harness/GUIDE.md#月次の見直し`）。

- 防ぐ層: `設計`／`Lint`／`テスト`／`実行検証`／`文章`／`hooks` のどれか（`scripts/lint/common/rule-log-format.sh` が検査する）
- 対応: 作ったLint・テスト・変えた設計のパス

| 日付 | 内容 | 原因 | 防ぐ層 | 対応 | 記録者 |
| --- | --- | --- | --- | --- | --- |
| 2026-12-08 | 共通の書類の業務の決まり153行が「候補（判定: 未）」のまま実装側に届かず、セッション切れが素の403になった（PR #72） | 転記が共通の業務の決まりを candidates に置き、誰も判定しなかった。出口判定も数えていなかった | 設計 | tazuna v0.19.0：共通の作業一覧の「全機能で守る決まり」に転記（scripts/design/transcribe.py） | Claude（案内役） |
| 2026-12-11 | 設計書を直した PR が COMMON-011 をすり抜けた（#73・#84） | PR で変えた設計書を見る処理が、git の引用符付きの日本語のファイル名を取りこぼした | Lint | tazuna v0.20.0：scripts/design/review_record.py の design_changed（core.quotepath=off） | Claude（案内役） |
| 2026-12-11 | 出口判定の後に数行直すだけで、設計書の全体の点検し直しを求められた | 点検に「差分だけを見る」手順がなかった | 文章 | tazuna v0.20.0：スキル base-design-review・base-tech-review の「差分の点検」、review_record.py scope・stamp --diff | Claude（案内役） |
| 2026-12-11 | 受付トークンがセッションの削除で連鎖して消えるのに、ロックの順に入っておらず、デッドロックの元になる形だった（#80・#83） | 外部キーの連鎖（親→子）とロックの共通順を突き合わせる仕組みがなかった | Lint | tazuna v0.20.0：scripts/lint/common/lock_order.py（COMMON-013） | Claude（案内役） |
| 2026-12-11 | 未対応の理由が「受付トークン」のように名前だけで、行き先が分からなかった（PR #76） | PR 本文の未対応の理由の書き方を確かめていない | Lint | tazuna v0.20.0：scripts/lint/common/pr_body.py（COMMON-014） | Claude（案内役） |
| 2026-12-11 | 実装の PR が設計書と ID 設計を直接書き換えた（PR #80） | 設計の変更を設計の PR に分ける決まりが文章にもない | Lint | tazuna v0.20.0：scripts/lint/common/pr_body.py（COMMON-014 の警告）・.github/skills/base-task-workflow/SKILL.md | Claude（案内役） |
| 2026-12-11 | 設計書で使うメッセージ ID を一覧に足し忘れやすい（E-00012 を足すとき） | メッセージ ID の参照と一覧（D-10001）を突き合わせていない | Lint | tazuna v0.20.0：scripts/lint/common/design_docs.py（COMMON-007） | Claude（案内役） |
| 2026-12-11 | 入力時に確かめた振込の条件を、確定時に日付が変わったときに確かめ直していなかった（#84） | 技術の点検の「場面を当てる」に、入力から確定までに時刻・日付・在庫・状態が変わる場面がない | 文章 | tazuna v0.20.0：.github/skills/base-tech-review/SKILL.md（場面を当てる） | Claude（案内役） |
| 2026-12-11 | 【土台の残り】#66 が大きすぎて、1回の作業で終わらなかった（PR #76） | issue の大きさを確かめずに Copilot に割り当てた | 文章 | tazuna v0.20.0：scripts/report/next.py（size_note） | Claude（案内役） |
| 2026-12-11 | Copilot の続きの作業（@copilot のコメント）が PR 本文を更新できず、対応・未対応が記録から抜けた（PR #72・#81） | レポートが PR 本文だけを読む | 実行検証 | tazuna v0.20.0：scripts/report/report.py（with_comments）・.github/workflows/verify.yml | Claude（案内役） |
| 2026-12-11 | 決済注文（payment_order）が仮押さえから連鎖するのに、ロックの順にない | COMMON-013 の警告で見つかった | 設計 | docs/design/S-11-001_方式設計書.md（D-06007/7）・S-22-015（D-06007/2） | Claude（案内役） |
