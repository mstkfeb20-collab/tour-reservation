#!/usr/bin/env bash
# 画面テンプレートの決まり（DOMAIN-001）。src/main/resources/templates/ の *.html を見る（まだなければ何もしない）。
#   S-12-001/D-02010/1  入力欄にラベルを関連付ける（id と label for）。エラーは読み上げられる形（role="alert" か aria-live）にする。
#   S-14-001/D-11004/1  利用者入力のエスケープを外す th:utext / [(...)] を使わない。
#   S-14-001/D-11006/1  状態を変える form（method="post"）にはCSRFトークンの欄を入れる。method のない form は GET で更新しない。
source "$(dirname "$0")/../lib.sh"

TPL="$TAZUNA_ROOT/src/main/resources/templates"
[ -d "$TPL" ] || lint_finish

while IFS= read -r -d '' f; do
  rel="${f#"$TAZUNA_ROOT"/}"

  if grep -nE 'th:utext|\[\(' "$f" >/dev/null; then
    lint_error "DOMAIN-001" "$rel" "エスケープを外す記法（th:utext・[( )]）があります" \
      "利用者の入力をそのままHTMLに出すと、スクリプトを差し込まれます（XSS）" \
      "th:text か [[...]] を使ってください。HTMLを出す必要があるときは、案件リーダーに相談してください" \
      "docs/tasks/S-14-001_セキュリティ設計書.md（D-11004/1）"
  fi

  python3 - "$f" "$rel" <<'PY' || TAZUNA_LINT_ERRORS=$((TAZUNA_LINT_ERRORS + 1))
import re, sys
path, rel = sys.argv[1], sys.argv[2]
text = open(path, encoding="utf-8").read()
bad = []
labels = set(re.findall(r'<label\b[^>]*?\b(?:th:)?for="([^"]+)"', text))
for tag in re.findall(r'<(?:input|select|textarea)\b[^>]*>', text):
    if re.search(r'type="(hidden|submit|button)"', tag):
        continue
    m = re.search(r'\bid="([^"]+)"', tag)
    if not m or m.group(1) not in labels:
        bad.append("入力欄にラベルが関連付いていません: " + tag[:80])
for form in re.findall(r'<form\b[^>]*>.*?</form>', text, re.S):
    head = re.match(r'<form\b[^>]*>', form).group(0)
    if re.search(r'method="post"', head, re.I) and not re.search(r'_csrf|csrfToken|csrf-token', form):
        bad.append("POSTのformにCSRFトークンの欄がありません: " + head[:80])
if re.search(r'class="[^"]*\berror\b', text) and not re.search(r'role="alert"|aria-live', text):
    bad.append("エラー表示が読み上げられる形（role=\"alert\" か aria-live）になっていません")
if bad:
    for b in bad:
        sys.stderr.write("ERROR [DOMAIN-001] %s\n  内容: %s\n  理由: 画面の共通の決まり（アクセシビリティ・CSRF）を満たしていません\n"
                         "  修正: ラベルの for と入力欄の id をそろえる／CSRFトークンの隠し欄を入れる／エラーに role=\"alert\" を付ける\n"
                         "  参照: docs/tasks/S-12-001_画面共通設計書.md（D-02010/1）、docs/tasks/S-14-001_セキュリティ設計書.md（D-11006/1）\n" % (rel, b))
    sys.exit(1)
PY
done < <(find "$TPL" -name '*.html' -print0)

lint_finish
