# 部品の一覧

画面モックと実装は、ここにある部品のクラスだけで組む。各部品の HTML は、そのまま写して使う。
画面全体の見本は `screens/`。色・寸法・`style` 属性は、画面の側に書かない。

色合い・雰囲気の変え方と、部品が足りないときの頼み方は `theme.md`。足りない部品を画面の側で作らない。

<!-- 索引: ここから（tools/build.py が作る。手で直さない） -->
| 部品 | クラス | 使う所 |
| --- | --- | --- |
| 画面の骨組み | `ds-header` `ds-header-name` `ds-nav` `ds-main` `ds-main--wide` | すべての画面。幅は `ds-main` が基本。列の多い表を見る画面だけ `ds-main--wide` |
| 見出しとまとまり | `ds-title` `ds-section` `ds-heading` | 画面の題は `ds-title`（`<h1>`、画面に1つ）。内容の区切りごとに `ds-section` と `ds-heading`（`<h2>`） |
| 進み具合 | `ds-steps` `ds-step` `ds-step--done` | 入力・確認・完了のように、順番に進む画面。題の上に置く |
| 入力欄 | `ds-field` `ds-label` `ds-required` `ds-hint` `ds-input` `ds-input--short` `ds-select` `ds-textarea` | 1項目に1つの `ds-field`。項目名・補足・入力欄の順に、縦に近づけて置く |
| 横に並べる入力欄 | `ds-fields` | 姓と名、開始日と終了日のように、2つで1組の項目だけ |
| 選択肢 | `ds-choices` `ds-choice` | 選択肢が少なく、見比べて選ぶもの（ラジオ）、同意や複数の選択（チェック）。多いときは `ds-select` |
| 項目のエラー | `ds-error` | エラーになった入力欄のすぐ下 |
| エラーの要約 | `ds-error-summary` | 入力の画面でエラーがあるとき、題のすぐ下 |
| 知らせ | `ds-notice` `ds-notice-title` `ds-notice--success` `ds-notice--warning` `ds-notice--danger` | 画面全体にかかわること。案内（印なし）、完了（success）、期限や注意（warning）、業務エラー（danger） |
| 操作のボタン | `ds-actions` `ds-button` `ds-button--primary` `ds-button--danger` | 画面の下に `ds-actions` でまとめる。主な操作は `ds-button--primary`、戻る・やめるは印なし、取り消せない操作は `ds-button--danger` |
| 項目と値の一覧 | `ds-list` `ds-emphasis` `ds-note` | 確認・完了・詳細の画面。優先して見せる値（合計・番号・期限）だけ `ds-emphasis` |
| 状態 | `ds-status` `ds-status--success` `ds-status--warning` `ds-status--danger` | 一覧や詳細で、業務の状態を短い言葉で示す |
| 表 | `ds-table-wrap` `ds-table` `ds-num` | 同じ項目を行どうしで見比べる一覧 |
| カード | `ds-card` `ds-card-title` | 1件ごとに説明を読んで選ぶ一覧（さがす画面の結果など）。値を見比べるなら、カードでなく `ds-table` |
| さがす条件 | `ds-search` | 一覧の上に置く、条件の入力 |
| ページ送り | `ds-pages` | 一覧が1ページに収まらないとき、一覧の下 |
| 模様 | `ds-scene` `ds-scene-view` `ds-scene-stop` `ds-scene--still` | 利用者がさがす・眺める画面の、`ds-header` のすぐ下。模様のない雰囲気では何も出ないので、置いたままでよい |
| 完了の印 | `ds-done` | 利用者の手続きが終わった画面の、題のすぐ上。1画面に1つ |
| 読み上げだけの文字 | `ds-visually-hidden` | 見れば分かるが、読み上げでは分からないことを補うとき（同じ「詳細」というリンクが並ぶときの、対象の名前など） |
<!-- 索引: ここまで -->

## 画面の骨組み

- クラス: `ds-header` `ds-header-name` `ds-nav` `ds-main` `ds-main--wide`
- 使う所: すべての画面。幅は `ds-main` が基本。列の多い表を見る画面だけ `ds-main--wide`
- 決まり: いまいる画面のリンクに `aria-current="page"` を付ける。`<main>` は画面に1つ

```html
<header class="ds-header">
  <a class="ds-header-name" href="#">備品貸出システム</a>
  <nav class="ds-nav" aria-label="画面">
    <a href="#" aria-current="page">備品をさがす</a>
    <a href="#">申請の一覧</a>
  </nav>
</header>
```

## 見出しとまとまり

- クラス: `ds-title` `ds-section` `ds-heading`
- 使う所: 画面の題は `ds-title`（`<h1>`、画面に1つ）。内容の区切りごとに `ds-section` と `ds-heading`（`<h2>`）
- 決まり: 見出しの段を飛ばさない（h1 の次は h2）。線や箱で囲まず、余白で区切る

```html
<section class="ds-section" aria-labelledby="use-heading">
  <h2 class="ds-heading" id="use-heading">使う予定</h2>
  <p>貸出の期間は、最長で14日です。</p>
</section>
```

## 進み具合

- クラス: `ds-steps` `ds-step` `ds-step--done`
- 使う所: 入力・確認・完了のように、順番に進む画面。題の上に置く
- 決まり: 済んだ所に `ds-step--done`、いまの所に `aria-current="step"`。押せるようには作らない（戻る操作は画面の下のボタン）

```html
<ol class="ds-steps" aria-label="申請の進み具合">
  <li class="ds-step ds-step--done">入力</li>
  <li class="ds-step" aria-current="step">確認</li>
  <li class="ds-step">完了</li>
</ol>
```

## 入力欄

- クラス: `ds-field` `ds-label` `ds-required` `ds-hint` `ds-input` `ds-input--short` `ds-select` `ds-textarea`
- 使う所: 1項目に1つの `ds-field`。項目名・補足・入力欄の順に、縦に近づけて置く
- 決まり: 項目名は `<label for>` で結ぶ。書式の説明は `placeholder` でなく `ds-hint` に書き、`aria-describedby` で結ぶ（`placeholder` は入力すると消える）。日付や数量など短い値は `ds-input--short`

```html
<div class="ds-field">
  <label class="ds-label" for="purpose">使う目的<span class="ds-required">必須</span></label>
  <span class="ds-hint" id="purpose-hint">100文字まで</span>
  <textarea class="ds-textarea" id="purpose" name="purpose" rows="3" maxlength="100" aria-describedby="purpose-hint" required></textarea>
</div>
<div class="ds-field">
  <label class="ds-label" for="place">受け取る場所<span class="ds-required">必須</span></label>
  <select class="ds-select" id="place" name="place" required>
    <option value="">選んでください</option>
    <option>1階 総務窓口</option>
  </select>
</div>
<div class="ds-field">
  <label class="ds-label" for="quantity">数量<span class="ds-required">必須</span></label>
  <input class="ds-input ds-input--short" id="quantity" name="quantity" type="number" min="1" value="1" required>
</div>
```

## 横に並べる入力欄

- クラス: `ds-fields`
- 使う所: 姓と名、開始日と終了日のように、2つで1組の項目だけ
- 決まり: 関係のない項目を、場所を詰めるために並べない（読む順番が分からなくなる）

```html
<div class="ds-fields">
  <div class="ds-field">
    <label class="ds-label" for="from">借りる日</label>
    <input class="ds-input ds-input--short" id="from" name="from" type="date">
  </div>
  <div class="ds-field">
    <label class="ds-label" for="to">返す日</label>
    <input class="ds-input ds-input--short" id="to" name="to" type="date">
  </div>
</div>
```

## 選択肢

- クラス: `ds-choices` `ds-choice`
- 使う所: 選択肢が少なく、見比べて選ぶもの（ラジオ）、同意や複数の選択（チェック）。多いときは `ds-select`
- 決まり: 入力とラベルを `<label class="ds-choice">` で囲み、文字を押しても選べるようにする。まとまりは `<fieldset>` と `<legend>`

```html
<fieldset class="ds-choices">
  <legend class="ds-label">受け取り方<span class="ds-required">必須</span></legend>
  <label class="ds-choice"><input type="radio" name="receive" value="desk" required> 窓口で受け取る</label>
  <label class="ds-choice"><input type="radio" name="receive" value="mail"> 社内便で受け取る</label>
</fieldset>
<label class="ds-choice"><input type="checkbox" name="agree" value="true" required> 貸出の決まりに同意する</label>
```

## 項目のエラー

- クラス: `ds-error`
- 使う所: エラーになった入力欄のすぐ下
- 決まり: 入力欄に `aria-invalid="true"` を付け、`aria-describedby` でエラーの文と結ぶ。文には、何が違うかと、どう直すかを書く。入力した値は消さない

```html
<div class="ds-field">
  <label class="ds-label" for="return-date">返す日<span class="ds-required">必須</span></label>
  <input class="ds-input ds-input--short" id="return-date" name="returnDate" type="date" value="2026-04-01" aria-invalid="true" aria-describedby="return-date-error" required>
  <span class="ds-error" id="return-date-error">返す日が借りる日より前です。借りる日以降の日付を入力してください。</span>
</div>
```

## エラーの要約

- クラス: `ds-error-summary`
- 使う所: 入力の画面でエラーがあるとき、題のすぐ下
- 決まり: `role="alert"` を付け、件数を書く。各行は該当する入力欄へのリンクにする

```html
<div class="ds-error-summary" role="alert">
  <p class="ds-notice-title">入力内容にエラーが1件あります。</p>
  <ul>
    <li><a href="#return-date">返す日：借りる日以降の日付を入力してください</a></li>
  </ul>
</div>
```

## 知らせ

- クラス: `ds-notice` `ds-notice-title` `ds-notice--success` `ds-notice--warning` `ds-notice--danger`
- 使う所: 画面全体にかかわること。案内（印なし）、完了（success）、期限や注意（warning）、業務エラー（danger）
- 決まり: 色だけで伝えず、1行目に何の知らせかを文字で書く。1画面に2つまで。操作の結果で出すものには `role="status"`、エラーには `role="alert"`

```html
<div class="ds-notice ds-notice--success" role="status">
  <p class="ds-notice-title">申請を受け付けました</p>
</div>
<div class="ds-notice ds-notice--warning">
  <p class="ds-notice-title">返す日を過ぎています</p>
  <p>4月10日までに、総務窓口へ返してください。</p>
</div>
<div class="ds-notice ds-notice--danger" role="alert">
  <p class="ds-notice-title">この備品は、ほかの人が先に借りました</p>
  <p>日にちを変えるか、別の備品を選んでください。</p>
</div>
```

## 操作のボタン

- クラス: `ds-actions` `ds-button` `ds-button--primary` `ds-button--danger`
- 使う所: 画面の下に `ds-actions` でまとめる。主な操作は `ds-button--primary`、戻る・やめるは印なし、取り消せない操作は `ds-button--danger`
- 決まり: 目立つボタン（primary か danger）は、画面に1つ。ボタンの文字は「はい」「送信」でなく、押すと起きることを書く（「申請する」）。HTML では副・主の順に置く（スマートフォンでは主な操作が上に来る）。画面を移るだけなら `<a class="ds-button">`、処理をするなら `<button>`

```html
<div class="ds-actions">
  <a class="ds-button" href="#">入力に戻る</a>
  <button class="ds-button ds-button--primary" type="submit">申請する</button>
</div>
```

```html
<div class="ds-actions">
  <a class="ds-button" href="#">申請の詳細に戻る</a>
  <button class="ds-button ds-button--danger" type="submit">申請を取り消す</button>
</div>
```

```html
<button class="ds-button ds-button--primary" type="submit" disabled>申請する</button>
```

## 項目と値の一覧

- クラス: `ds-list` `ds-emphasis` `ds-note`
- 使う所: 確認・完了・詳細の画面。優先して見せる値（合計・番号・期限）だけ `ds-emphasis`
- 決まり: `ds-emphasis` は1画面に2つまで（増やすと、どれも目立たなくなる）。補足は値のすぐ下に `ds-note`

```html
<dl class="ds-list">
  <dt>備品</dt><dd>プロジェクター（小型）</dd>
  <dt>借りる期間</dt><dd>2026年4月6日 から 2026年4月10日</dd>
  <dt>利用料</dt><dd><span class="ds-emphasis">1,500円</span><br><span class="ds-note">部門の予算から引き落とします</span></dd>
</dl>
```

## 状態

- クラス: `ds-status` `ds-status--success` `ds-status--warning` `ds-status--danger`
- 使う所: 一覧や詳細で、業務の状態を短い言葉で示す
- 決まり: 状態の名前を必ず文字で書く。色の割り当ては、人が次に動く必要があるかで決める（不要: 印なし、うまくいっている: success、期限が近い・待っている: warning、止まっている: danger）

```html
<span class="ds-status">返却済み</span>
<span class="ds-status ds-status--success">貸出中</span>
<span class="ds-status ds-status--warning">承認待ち</span>
<span class="ds-status ds-status--danger">返却遅れ</span>
```

## 表

- クラス: `ds-table-wrap` `ds-table` `ds-num`
- 使う所: 同じ項目を行どうしで見比べる一覧
- 決まり: 数と金額は `ds-num` で右にそろえる（桁を見比べられる）。見出しは `<th scope>`。狭い画面では表の中だけが横に動くので、`ds-table-wrap` に `role="region"`・`aria-label`・`tabindex="0"` を付ける。行を識別する列を先頭に置く

```html
<div class="ds-table-wrap" role="region" aria-label="申請の一覧" tabindex="0">
  <table class="ds-table">
    <thead>
      <tr><th scope="col">申請番号</th><th scope="col">備品</th><th scope="col">返す日</th><th scope="col">状態</th><th scope="col" class="ds-num">利用料</th></tr>
    </thead>
    <tbody>
      <tr><th scope="row"><a href="#">A-00012</a></th><td>プロジェクター（小型）</td><td>2026年4月10日</td><td><span class="ds-status ds-status--warning">承認待ち</span></td><td class="ds-num">1,500円</td></tr>
      <tr><th scope="row"><a href="#">A-00009</a></th><td>会議用マイク</td><td>2026年3月19日</td><td><span class="ds-status">返却済み</span></td><td class="ds-num">800円</td></tr>
    </tbody>
  </table>
</div>
```

## カード

- クラス: `ds-card` `ds-card-title`
- 使う所: 1件ごとに説明を読んで選ぶ一覧（さがす画面の結果など）。値を見比べるなら、カードでなく `ds-table`
- 決まり: リンクは題の1か所だけにする。入力や確認の区切りには使わない（`ds-section` を使う）

```html
<article class="ds-card">
  <h3 class="ds-card-title"><a href="#">プロジェクター（小型）</a></h3>
  <p>会議室への持ち込み用。HDMI と USB-C につなげます。</p>
  <span class="ds-status ds-status--success">貸出できます</span>
</article>
```

## さがす条件

- クラス: `ds-search`
- 使う所: 一覧の上に置く、条件の入力
- 決まり: 結果より上に置き、検索した後も入力した条件を残す。さがす画面では、検索ボタンが主な操作になる

```html
<form class="ds-search" role="search" aria-label="備品">
  <div class="ds-field">
    <label class="ds-label" for="keyword">備品の名前</label>
    <input class="ds-input" id="keyword" name="keyword" type="search">
  </div>
  <button class="ds-button ds-button--primary" type="submit">検索する</button>
</form>
```

## ページ送り

- クラス: `ds-pages`
- 使う所: 一覧が1ページに収まらないとき、一覧の下
- 決まり: 全体の件数と、いま見ている範囲を書く。前後がないときは、そのボタンを出さない

```html
<nav class="ds-pages" aria-label="ページ">
  <span>48件中 21から40件</span>
  <span><a class="ds-button" href="#">前の20件</a> <a class="ds-button" href="#">次の20件</a></span>
</nav>
```

## 模様

- クラス: `ds-scene` `ds-scene-view` `ds-scene-stop` `ds-scene--still`
- 使う所: 利用者がさがす・眺める画面の、`ds-header` のすぐ下。模様のない雰囲気では何も出ないので、置いたままでよい
- 決まり: `<i>` は20個。「模様を止める」を必ず一緒に置く（ないと動かない）。進み具合（`ds-steps`）のある画面では自動で細くなり、止まる。金額や契約を読む画面で進み具合がないときは `ds-scene--still` を付ける

```html
<div class="ds-scene">
  <div class="ds-scene-view" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i></div>
  <label class="ds-choice ds-scene-stop"><input type="checkbox"> 模様を止める</label>
</div>
```

## 完了の印

- クラス: `ds-done`
- 使う所: 利用者の手続きが終わった画面の、題のすぐ上。1画面に1つ
- 決まり: 飾りなので `aria-hidden="true"` を付け、終わったことは題の文字で伝える。`<i>` は16個。社内の人が何度も繰り返す処理には使わない（毎回待たせることになる）

```html
<div class="ds-done" aria-hidden="true">
  <svg viewBox="0 0 72 72"><circle cx="36" cy="36" r="33"/><path d="M21 37L32 48L52 26"/></svg>
  <i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i>
</div>
```

## 読み上げだけの文字

- クラス: `ds-visually-hidden`
- 使う所: 見れば分かるが、読み上げでは分からないことを補うとき（同じ「詳細」というリンクが並ぶときの、対象の名前など）
- 決まり: 見える人にも要る情報を、ここに隠さない

```html
<a href="#">詳細<span class="ds-visually-hidden">（申請 A-00012）</span></a>
```
