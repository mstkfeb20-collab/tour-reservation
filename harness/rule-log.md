# ルール違反の記録

レビューで指摘した人が1行ずつ追記する。月に1回、案件リーダーが見返してハーネスを直す（`harness/GUIDE.md#月次の見直し`）。

- 防ぐ層: `設計`／`Lint`／`テスト`／`実行検証`／`文章`／`hooks` のどれか（`scripts/lint/common/rule-log-format.sh` が検査する）
- 直す場所: `案件`（案件のファイルで直せる。`scripts/lint/domain/`・`proj-*` スキル・設計書・不変条件・コード）／`型`（tazuna のファイル。`base-*` スキル・共通の Lint・転記・レポート・CI・hooks。案件では直さず、標準化チームに渡す）
- 対応: 作ったLint・テスト・変えた設計のパス。型の行は、渡したら「標準化チームへ: <tazuna の issue の URL>」、直った版を取り込んだら「tazuna vX.Y.Z: 直したファイル」

| 日付 | 内容 | 原因 | 防ぐ層 | 直す場所 | 対応 | 記録者 |
| --- | --- | --- | --- | --- | --- | --- |
| 2026-12-08 | 共通の書類の業務の決まり153行が「候補（判定: 未）」のまま実装側に届かず、セッション切れが素の403になった（PR #72） | 転記が共通の業務の決まりを candidates に置き、誰も判定しなかった。出口判定も数えていなかった | 設計 | 型 | tazuna v0.19.0：共通の作業一覧の「全機能で守る決まり」に転記（scripts/design/transcribe.py） | Claude（案内役） |
| 2026-12-11 | 設計書を直した PR が COMMON-011 をすり抜けた（#73・#84） | PR で変えた設計書を見る処理が、git の引用符付きの日本語のファイル名を取りこぼした | Lint | 型 | tazuna v0.20.0：scripts/design/review_record.py の design_changed（core.quotepath=off） | Claude（案内役） |
| 2026-12-11 | 出口判定の後に数行直すだけで、設計書の全体の点検し直しを求められた | 点検に「差分だけを見る」手順がなかった | 文章 | 型 | tazuna v0.20.0：スキル base-design-review・base-tech-review の「差分の点検」、review_record.py scope・stamp --diff | Claude（案内役） |
| 2026-12-11 | 受付トークンがセッションの削除で連鎖して消えるのに、ロックの順に入っておらず、デッドロックの元になる形だった（#80・#83） | 外部キーの連鎖（親→子）とロックの共通順を突き合わせる仕組みがなかった | Lint | 型 | tazuna v0.20.0：scripts/lint/common/lock_order.py（COMMON-013） | Claude（案内役） |
| 2026-12-11 | 未対応の理由が「受付トークン」のように名前だけで、行き先が分からなかった（PR #76） | PR 本文の未対応の理由の書き方を確かめていない | Lint | 型 | tazuna v0.20.0：scripts/lint/common/pr_body.py（COMMON-014） | Claude（案内役） |
| 2026-12-11 | 実装の PR が設計書と ID 設計を直接書き換えた（PR #80） | 設計の変更を設計の PR に分ける決まりが文章にもない | Lint | 型 | tazuna v0.20.0：scripts/lint/common/pr_body.py（COMMON-014 の警告）・.github/skills/base-task-workflow/SKILL.md | Claude（案内役） |
| 2026-12-11 | 設計書で使うメッセージ ID を一覧に足し忘れやすい（E-00012 を足すとき） | メッセージ ID の参照と一覧（D-10001）を突き合わせていない | Lint | 型 | tazuna v0.20.0：scripts/lint/common/design_docs.py（COMMON-007） | Claude（案内役） |
| 2026-12-11 | 入力時に確かめた振込の条件を、確定時に日付が変わったときに確かめ直していなかった（#84） | 技術の点検の「場面を当てる」に、入力から確定までに時刻・日付・在庫・状態が変わる場面がない | 文章 | 型 | tazuna v0.20.0：.github/skills/base-tech-review/SKILL.md（場面を当てる） | Claude（案内役） |
| 2026-12-11 | 【土台の残り】#66 が大きすぎて、1回の作業で終わらなかった（PR #76） | issue の大きさを確かめずに Copilot に割り当てた | 文章 | 型 | tazuna v0.20.0：scripts/report/next.py（size_note） | Claude（案内役） |
| 2026-12-11 | Copilot の続きの作業（@copilot のコメント）が PR 本文を更新できず、対応・未対応が記録から抜けた（PR #72・#81） | レポートが PR 本文だけを読む | 実行検証 | 型 | tazuna v0.20.0：scripts/report/report.py（with_comments）・.github/workflows/verify.yml | Claude（案内役） |
| 2026-12-11 | 決済注文（payment_order）が仮押さえから連鎖するのに、ロックの順にない | COMMON-013 の警告で見つかった | 設計 | 案件 | docs/design/S-11-001_方式設計書.md（D-06007/7）・S-22-015（D-06007/2） | Claude（案内役） |
| 2026-12-12 | 開いている PR への続きの指示（設計の質問に答えた後）を出す手順が、案内役（この場の Claude）にしかなかった（PR #82） | 設計の相棒の手順に、実装からの質問に答える流れがなかった | 文章 | 型 | tazuna v0.21.0: .github/agents/design-partner.agent.md | Claude（案内役） |
| 2026-12-12 | PR のドラフトを外しただけで、同じコミットのビルドとテスト（約13分）が走り直した（PR #82） | CI が ready_for_review・edited でもビルドしていた | 設計 | 型 | tazuna v0.22.0: .github/workflows/verify.yml | Claude（案内役） |
| 2026-12-12 | 案件で見つかった型の穴を標準化チームに渡す道筋がなかった（案内役がその場で tazuna を直していた） | rule-log に直す場所がなく、型の行を拾う仕組みがなかった | 実行検証 | 型 | tazuna v0.23.0: scripts/report/next.py（--issue 型へ）・scripts/lint/common/rule-log-format.sh | Claude（案内役） |
| 2026-12-12 | #96 で Copilot がテストを選んで流しただけで、土台の DB のテスト27件の起動失敗に気づかず「mvn verify 失敗（原因は未確認）」で止まった | 作業の手順に、全体で verify を通すことと失敗の原因の読み方がなかった | 文章 | 型 | tazuna v0.24.0: .github/skills/base-task-workflow/SKILL.md | Claude（案内役） |
| 2026-12-12 | #97 で未対応の理由が指示文の見本の文字「行き先: 機能名の範囲」のまま書かれ、Lint を通った（実際はこの機能の画面の行） | COMMON-014 が「機能」という言葉だけで行き先ありと判定した | Lint | 型 | tazuna v0.24.0: scripts/lint/common/pr_body.py（見本の文字を止める） | Claude（案内役） |
| 2026-12-12 | #72 で「ツアー検索の機能の範囲」として未対応にした行が、#94 の issue の下書きの「ほかの PR から回された行」に載らなかった | 下書きが S-xx-xxx・REQ-xxxxx のある理由しか拾わなかった | 実行検証 | 型 | tazuna v0.24.0: scripts/report/next.py（機能の名前でも拾う） | Claude（案内役） |
| 2026-12-13 | #101（退会）で、仮押さえの解放（S-11-001/D-06003/5）が「土台の範囲」で未対応にされた。#80 で仕組みは仮押さえの片付けの機能（S-22-015）で作ると決めていたが、その判断が退会の issue に届かなかった | 前の PR が決めた共通の行の行き先を、ほかの機能の issue に引き継ぐ仕組みがなく、作業の手順も「仕組みが土台になければ土台の範囲」と粗かった | 実行検証 | 型 | tazuna v0.26.0: scripts/report/next.py（ほかの機能に回してある決まり）・base-task-workflow（共通化の方針と共通部品の一覧で行き先を決める） | Claude（案内役） |
| 2026-12-13 | tazuna の型に、見本の業務（ツアー予約）の言葉がロジックとして入っていた（業務の判断の網の「会員・予約担当・添乗員」、案内役の main 決め打ち） | 型と案件の境目を見直す機会がなかった | 設計 | 型 | tazuna v0.26.0: scripts/design/business_net.py（harness/business-words.txt で足す）・scripts/report/next.py（既定のブランチ） | Claude（案内役） |
| 2026-12-14 | #109 で、この PR が閉じる issue（#105）に15行を回した未対応が Lint を通った。「口座管理の機能の範囲」のような ID 設計にない機能や、issue を作り終えた機能（分けた予約登録）への回しも通る形だった | COMMON-014 が行き先らしい言葉と #n の有無しか見ず、回した行が実際に拾われるかを見ていなかった。どれも単体工程の出口まで誰の目にも入らない | Lint | 型 | tazuna v0.27.0: scripts/lint/common/pr_body.py（拾われずに消える行き先を止める）・scripts/design/catalog.py（ジョブのIDでも機能を引く） | Claude（案内役） |
| 2026-12-14 | #69 で、SpotBugs の SPRING_ENDPOINT（Controller を外から呼べるという情報だけの指摘）を案件の config/spotbugs-exclude.xml で除いた。画面を作るどの案件でも必ず出る | 型の SpotBugs の設定が、情報だけの指摘を除いていなかった | Lint | 型 | tazuna v0.28.0: scripts/lint/common/spotbugs-exclude.xml（案件は config/spotbugs-exclude.xml のまま） | Claude（案内役） |
| 2026-12-14 | #109・#113 で、未対応の行き先の書き方の誤りが、ドラフトの間は警告だけで、レビュー準備完了にした後に Lint で見つかった。Copilot は警告を読まずに作業を終え、案内役が毎回拾った | ドラフトの間の COMMON-014 は警告だけで、PR レポートにも出ない | Lint | 型 | tazuna v0.28.0: scripts/report/report.py・.github/workflows/verify.yml（レビュー準備完了にすると止まるもの） | Claude（案内役） |
| 2026-12-14 | #113 で、Copilot が全体の mvn -B verify を流し直さずに作業を終え、分岐カバレッジの不足（77%）が CI で見つかった。#96 と同じ形 | 手順（v0.24.0）に書いただけで、作業の終わりに確かめる仕組みがない | 実行検証 | 型 | tazuna v0.28.0: .github/skills/base-task-workflow/SKILL.md（先にコミット・手元はミューテーションを飛ばす・最後にコメント）。#119・#122 では守られた | Claude（案内役） |
| 2026-12-15 | 会員登録の確認待ちを2台で共有する置き場所を決める段になって、システム構成（アプリ2台・DB1台・手前の振り分けの層・DBの冗長化）が設計のどこにも書かれていないと分かった。実行基盤（VM＋LBか、コンテナの基盤か）で、接続本数・ログの出し先・バッチの動かし方・止め方・死活監視など、アプリの設計が変わる | 型の方式設計書（S-11）にアプリの作り方の項目しかなく、システム構成と、アプリと基盤の境目（実行基盤・負荷分散・冗長化・スケール・ログの出し先・死活監視）を書く項目がない。実行基盤を先に決める工程もない | 設計 | 型 | 案件では S-19-001/D-16009/5〜9 に書いた。型には方式設計にシステム構成と基盤との境目の項目を足す。標準化チームへ: https://github.com/mstkfeb20-collab/tazuna/issues/35 | Claude（案内役） |
| 2026-12-18 | #141（技術の点検の指摘を直す設計 PR）で、案内役が記録に名指しされた行だけを直し、変えた決まり（入金明細のキー・送信は J140）と同じ書き方の行が他の書類に残った。点検し直しで11行、整合の点検でさらに12行が見つかり、#142・#143 に後回しになった | 直す前に、変える前の言い回しを全部の書類から探す手順がなかった | 文章 | tazuna | tazuna #43 で how-to-develop の「点検の指摘を直す」と design-partner に水平展開（grep で探し、言葉と件数を PR に書く）を足した。繰り返したら Lint を考える | 案内役 |
