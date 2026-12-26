# 色合い・雰囲気を変える

「抹茶っぽい緑で」「もっとやわらかく」のように、画面の雰囲気を言葉で頼まれたときに読む。
選ぶのは `theme.json` の項目だけ。色の明るさは `theme.py` が計算し、文字が読めることを必ず守る。部品と画面の並びは変わらない。

## どこに書くか

- **案件**: `docs/design/theme.json`。この案件の選択で、案件が持つ。`docs/design-system/` の中は直さない
- **tazuna-design**: `themes/<英小文字の名前>/theme.json`。ほかの案件でも使える見本だけ

お客様の名前は、どちらにも書かない（色の番号と、色の名前で書く）。

## 選べるもの

| 項目 | 選べる値 |
| --- | --- |
| `name` `words` `why` | 名前・もとになった言葉・その言葉をどう形にしたか |
| `key` | 鍵になる色（`#rrggbb`）。ブランドの色番号があれば、それを使う |
| `header` | 一番上の帯。`plain` 白 ／ `band` 鍵の色 ／ `ink` 濃い色 |
| `button` | 主な操作。`key` 鍵の色 ／ `ink` 濃い色 |
| `ground` | 画面の地。`white` ／ `tint` ごく薄く色を付ける |
| `shape` | 角。`square` ／ `soft` ／ `round` |
| `density` | 余白。`compact` ／ `normal` ／ `relaxed` |
| `type` | 見出し。`gothic` ／ `mincho` |
| `pattern` | 模様。`none` ／ `sakura` 桜 ／ `nami` 波 ／ `momiji` 紅葉といちょう ／ `yuki` 雪 |
| `motion` | 動き。`none` ／ `calm` 操作に応える動きだけ ／ `lively` 模様も動き、完了で花などが広がる |

`pattern` と `motion` は、書かなければ `none`。社内の人が毎日使う画面では `none` か `calm` にする。`lively` は、お客様がたまに使う画面のもの。

言葉から選ぶときの目安:

| 言葉 | header | button | ground | shape | density | type |
| --- | --- | --- | --- | --- | --- | --- |
| 落ち着いた・信頼できる | plain | key | white | soft | normal | gothic |
| やわらかい・親しみやすい | band | key | tint | round | relaxed | gothic |
| きりっと・プロ向け | ink | ink | white | square | compact | gothic |
| 和風・上品 | band か plain | key | tint | soft | relaxed | mincho |
| 明るい・元気 | band | ink | white | round | normal | gothic |
| すっきり・清潔 | plain か band | key | white | soft | normal | gothic |

## 手順（案件）

1. 候補を3つ作る。作業用の場所（コミットしない）に JSON を3つ書く。1つ目は言葉どおり、2つ目は控えめ、3つ目は思い切ったもの。色の濃さだけでなく、帯・形・余白・見出しも変える
2. 見比べるページを作り、人に開いてもらう: `python3 docs/design-system/theme.py compare a.json b.json c.json -o 見比べる.html`
3. それぞれ1行で、言葉のどこをどう形にしたかを添える。計算が知らせたこと（「暗くした」「濃い色にした」）も必ず伝える
4. 「もう少し」には、1段だけ動かす
5. 決まったら `docs/design/theme.json` に書き、`python3 docs/design-system/theme.py apply docs/design/theme.json` を流す（`docs/design-system/` はエージェントが編集できないパスなので、止められたら人に頼む）

## 変わらないもの

- エラー・注意・完了の色、文字の大きさ、押せるものの大きさ
- 画面全体を黒くする雰囲気は作れない。頼まれたら、そう伝えて `header: ink` を勧める

## 部品が足りないとき

画面の側で部品を作らない。順に確かめる。

1. `components.md` の部品の組み合わせで組めないか
2. 並びや見せ方の話なら、部品でなく画面の構成（S-21/D-02018）を直す
3. それでも足りなければ、tazuna-design への issue の下書きを作り、人に渡す。書くこと: どんな画面か（業務の言葉やお客様の名前は書かない）、何に困るか（見落とされる・迷う・読めない）、今の部品でどう仮に組んだか、いつまでに要るか

待つ間は今の部品で仮に組んで進め、版が上がったら差し替える。
