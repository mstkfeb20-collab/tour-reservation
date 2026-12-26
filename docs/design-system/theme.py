#!/usr/bin/env python3
"""雰囲気の選び方（theme.json）から、値（tokens.css）を計算する。選び方は theme.md。

案件で使う（案件のリポジトリの直下で。標準ライブラリだけで動き、通信しない）:
    python3 docs/design-system/theme.py compare 候補1.json 候補2.json … -o 見比べる.html
    python3 docs/design-system/theme.py apply docs/design/theme.json     # docs/design-system/tokens.css を作り直す

色の明るさはここで計算し、文字が読めることを必ず守る。
"""
import html
import json
import math
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
CHOICES = {"header": ("plain", "band", "ink"), "button": ("key", "ink"), "ground": ("white", "tint"),
           "shape": ("square", "soft", "round"), "density": ("compact", "normal", "relaxed"), "type": ("gothic", "mincho"),
           "pattern": ("none", "sakura", "nami", "momiji", "yuki"), "motion": ("none", "calm", "lively")}
DEFAULTS = {"pattern": "none", "motion": "none"}
MARK = "/* ここから模様と動き */"
SHAPE = {"square": ("0", "0"), "soft": ("0.25rem", "0.25rem"), "round": ("0.75rem", "1.375rem")}
DENSITY = {"compact": ("1rem", "1.5rem", "2rem"), "normal": ("1.5rem", "2rem", "3rem"), "relaxed": ("2rem", "2.5rem", "4rem")}
GOTHIC = '"BIZ UDPGothic", "Hiragino Sans", "Noto Sans JP", "Noto Sans CJK JP", system-ui, sans-serif'
MINCHO = '"BIZ UDPMincho", "Hiragino Mincho ProN", "Yu Mincho", "Noto Serif JP", "Noto Serif CJK JP", serif'
FOCUS = ("#b45309", "#1d4ed8", "#7e22ce", "#0f766e")
NEAR_DANGER = 25   # 赤（危険）と間違える色相の近さ（度）


def tokens(css):
    """[(区分, 名前, 値, 説明)]。:root の中だけを読む"""
    out, group = [], ""
    for line in css.split(":root {", 1)[1].splitlines():
        if line.startswith("}"):
            break
        m = re.match(r"\s*(--[\w-]+):\s*([^;]+);\s*(?:/\*\s*(.*?)\s*\*/)?", line)
        if m:
            out.append((group, m[1], m[2].strip(), m[3] or ""))
        elif g := re.match(r"\s*/\*\s*(.*?)\s*\*/\s*$", line):
            group = g[1]
    return out


def lin(c):
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def to_lch(hex_):
    r, g, b = (lin(int(hex_[i:i + 2], 16) / 255) for i in (1, 3, 5))
    l_, m_, s_ = (v ** (1 / 3) for v in (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b,
                                         0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b,
                                         0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b))
    a = 1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_
    b2 = 0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_
    return (0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_, math.hypot(a, b2), math.degrees(math.atan2(b2, a)) % 360)


def from_lch(l, c, h):
    """OKLCH → #rrggbb。画面で出せない色は、鮮やかさを下げて収める。"""
    while True:
        a, b = c * math.cos(math.radians(h)), c * math.sin(math.radians(h))
        x, y, z = (v ** 3 for v in (l + 0.3963377774 * a + 0.2158037573 * b, l - 0.1055613458 * a - 0.0638541728 * b,
                                    l - 0.0894841775 * a - 1.2914855480 * b))
        rgb = (4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z, -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
               -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z)
        if c <= 0 or all(-0.0005 <= v <= 1.0005 for v in rgb):
            out = [min(1, max(0, v)) for v in rgb]
            return "#" + "".join(f"{round(255 * (12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055)):02x}" for v in out)
        c = max(0, c - 0.004)


def ratio(a, b):
    lum = [0.2126 * lin(int(x[1:3], 16) / 255) + 0.7152 * lin(int(x[3:5], 16) / 255) + 0.0722 * lin(int(x[5:7], 16) / 255) for x in (a, b)]
    return (max(lum) + 0.05) / (min(lum) + 0.05)


def darken(color, grounds, least):
    """色みを保ったまま、すべての地の色に対して least 以上になるまで暗くする。"""
    l, c, h = to_lch(color)
    while min(ratio(color, g) for g in grounds) < least:
        l -= 0.005
        color = from_lch(l, c, h)
    return color


def hue_gap(a, b):
    d = abs(to_lch(a)[2] - to_lch(b)[2]) % 360
    return min(d, 360 - d)


def looks_like_danger(color, danger):
    return to_lch(color)[1] > 0.06 and hue_gap(color, danger) < NEAR_DANGER


def compute(t, base):
    """(変える値, 知らせること)"""
    t = {**DEFAULTS, **t}
    for k, options in CHOICES.items():
        if t.get(k) not in options:
            raise ValueError(f"{k} は {'・'.join(options)} のどれか: {t.get(k)}")
    if not re.fullmatch(r"#[0-9a-fA-F]{6}", t.get("key", "")):
        raise ValueError(f"key は #rrggbb で書く: {t.get('key')}")
    key, notes, v = t["key"].lower(), [], {}
    _, c, h = to_lch(key)
    tint = min(c, 0.1)
    v["color-text"] = from_lch(0.25, tint * 0.25, h)
    v["color-bg"] = "#ffffff"
    v["color-page"] = from_lch(0.985, tint * 0.1, h) if t["ground"] == "tint" else "#ffffff"
    v["color-surface"] = from_lch(0.955, tint * 0.16, h)
    grounds = [v["color-bg"], v["color-page"], v["color-surface"]]
    v["color-text-subtle"] = darken(from_lch(0.48, tint * 0.25, h), grounds, 5)
    v["color-border"] = from_lch(0.86, tint * 0.2, h)
    v["color-border-strong"] = darken(from_lch(0.6, tint * 0.25, h), grounds, 3.3)
    ink = from_lch(0.32, min(c, 0.02 if 50 < h < 120 else 0.07), h)   # 黄色は暗くすると濁るので、色みを抑える

    danger = base["color-danger"]
    if t["button"] == "key":
        primary = darken(key, grounds, 4.6)
        if looks_like_danger(primary, danger):
            primary = ink = from_lch(0.32, 0.03, h)
            notes.append("鍵の色が赤に近いので、主な操作は濃い色にした（取り消せない操作の赤と間違えるため）")
        elif ratio(key, primary) > 1.02:
            notes.append(f"主な操作の色は、白い文字が読めるように {key} から {primary} まで暗くした")
    else:
        primary = ink
        if looks_like_danger(primary, danger):
            primary = ink = from_lch(0.32, 0.03, h)
    pl, pc, ph = to_lch(primary)
    v["color-primary"], v["color-on-primary"] = primary, "#ffffff"
    v["color-primary-hover"] = from_lch(max(pl - 0.09, 0.12), pc, ph)
    v["color-accent"] = darken(key, grounds, 3.1)
    v["color-focus"] = max((f for f in FOCUS if min(ratio(f, g) for g in grounds) >= 3),
                           key=lambda f: min(hue_gap(f, primary) if pc > 0.03 else 90, hue_gap(f, danger) * 2))

    if t["header"] == "plain":
        v["color-header"], v["color-on-header"] = "#ffffff", v["color-text"]
    else:
        band = key if t["header"] == "band" else ink
        on = max(("#ffffff", v["color-text"]), key=lambda x: ratio(x, band))
        if ratio(on, band) < 4.6:
            on, band = "#ffffff", darken(band, ["#ffffff"], 4.6)
            notes.append(f"帯の色は、文字が読めるように {band} まで暗くした")
        v["color-header"], v["color-on-header"] = band, on

    v["radius"], v["radius-button"] = SHAPE[t["shape"]]
    v["space-6"], v["space-8"], v["space-12"] = DENSITY[t["density"]]
    v["font-family-heading"] = MINCHO if t["type"] == "mincho" else GOTHIC
    return v, notes


# ---- 模様と動き ----
PETAL = "M0 0C-7-5-8-14-3-19L0-16L3-19C8-14 7-5 0 0Z"
GINKGO = "M0 14C0 6-1 2-2 0C-8-2-15-3-17-8C-13-16-6-19-1-17L0-9L1-17C6-19 13-16 17-8C15-3 8-2 2 0C1 2 1 6 1 14Z"
COUNT, BURST, HEIGHT = 20, 16, 132


def flower(c, d):
    return "".join(f'<path d="{PETAL}" fill="{c}" transform="rotate({i * 72})"/>' for i in range(5)) + f'<circle r="2.6" fill="{d}"/>'


def petal(c):
    return f'<path d="{PETAL}" fill="{c}" transform="translate(0 9)"/>'


def maple(c):
    pts = []
    for a, l in ((0, 19), (48, 17), (98, 14), (142, 8), (218, 8), (262, 14), (312, 17)):
        for da, k in ((-17, .42), (-7, .7), (0, 1), (7, .7), (17, .42)):
            t = math.radians(a + da - 90)
            pts.append(f"{l * k * math.cos(t):.1f} {l * k * math.sin(t):.1f}")
    return f'<path d="M{"L".join(pts)}Z" fill="{c}"/><path d="M0 0V16" stroke="{c}" stroke-width="1.6"/>'


def leaf(c):
    return f'<path d="{GINKGO}" fill="{c}"/>'


def crystal(c):
    arm = "M0 0V-17M0-7L-4.5-11M0-7L4.5-11M0-12L-3.5-15.5M0-12L3.5-15.5"
    return (f'<g stroke="{c}" stroke-width="1.5" stroke-linecap="round" fill="none">'
            + "".join(f'<path d="{arm}" transform="rotate({i * 60})"/>' for i in range(6)) + "</g>")


def dot(c, r, line=False):
    return f'<circle r="{r}" fill="none" stroke="{c}" stroke-width="2.5"/>' if line else f'<circle r="{r}" fill="{c}"/>'


# 地・落ちるもの5種・完了で広がるもの・落ちる秒数・横に流れる幅・回る角度
SCENES = {
    "sakura": ("#fbdfe6", [flower("#f3a9bd", "#c65b7c"), petal("#e893ab"), flower("#ffffff", "#e58aa3"), petal("#f3a9bd"), petal("#ffffff")],
               [flower("#f3a9bd", "#c65b7c"), petal("#e893ab"), flower("#e893ab", "#c65b7c"), petal("#f3a9bd")], (9, 14), 60, 220),
    "momiji": ("#f8e6cc", [maple("#b8371b"), leaf("#e3a11f"), maple("#cf6a1e"), leaf("#c98413"), maple("#8f2a1a")],
               [maple("#b8371b"), leaf("#e3a11f"), maple("#cf6a1e"), leaf("#c98413")], (8, 12), 70, 300),
    "yuki": ("#33507f", [crystal("#ffffff"), dot("#dbe6f7", 2.6), crystal("#b9cdec"), dot("#ffffff", 1.8), dot("#ffffff", 3.2)],
             [crystal("#7d9cd0"), dot("#7d9cd0", 2.6), crystal("#5577b3"), dot("#5577b3", 1.8)], (12, 20), -24, 50),
    "nami": ("#d9effa", None, [dot("#0b72b5", 7, True), dot("#3f9bd3", 7, True), dot("#8cc9ea", 7, True)], None, 0, 0),
}


def uri(body, box="-20 -20 40 40", w=40, h=40):
    svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{box}" width="{w}" height="{h}">{body}</svg>'
    for a, b in (("%", "%25"), ("#", "%23"), ('"', "'"), ("<", "%3C"), (">", "%3E")):
        svg = svg.replace(a, b)
    return f'url("data:image/svg+xml,{svg}")'


def scatter(rnd, n):
    """いちばん空いている所に順に置く（横は 0〜100%、縦は帯の上下に少しはみ出す所まで）"""
    pts = []
    gap = lambda a, b, size: min(abs(a - b), size - abs(a - b))
    while len(pts) < n:
        cand = [(390 * rnd.random(), (HEIGHT + 56) * rnd.random()) for _ in range(60)]
        pts.append(max(cand, key=lambda q: min([math.hypot(gap(q[0], a, 390), gap(q[1], b, HEIGHT + 56)) for a, b in pts] or [0])))
    return [pts[i * 7 % n] for i in range(n)]


def scene_css(pattern, motion):
    """模様と動きの CSS。動きはすべて「動きを減らす」の設定が無いときだけ。"""
    if pattern == motion == "none":
        return ""
    import random
    rnd, out, moves = random.Random(7), [], []
    between = lambda a, b: a + (b - a) * rnd.random()
    if pattern != "none":
        ground, things, burst, secs, dx, turn = SCENES[pattern]
        out += [".ds-scene { display: block; }", f".ds-scene-view {{ position: relative; height: {HEIGHT}px; overflow: hidden; background: {ground}; }}",
                ".ds-scene-view i { position: absolute; display: block; }"]
        if pattern == "nami":
            rings = "".join(f'<circle cx="32" cy="33" r="{r}" fill="{c}"/>' for r, c in
                            ((32, "#ffffff"), (28.5, "#0b72b5"), (22, "#ffffff"), (18.5, "#3f9bd3"), (12, "#ffffff"), (8.5, "#8cc9ea")))
            out.append(f".ds-scene-view i {{ left: -64px; right: -64px; height: 66px; background: {uri(rings, '0 0 64 66', 64, 66)} 0 0 / 64px 66px repeat-x; }}")
            out.append(".ds-scene-view i:nth-child(n+7) { display: none; }")
            for i in range(6):
                out.append(f".ds-scene-view i:nth-child({i + 1}) {{ top: {30 + i * 17}px; background-position-x: {i % 2 * 32}px; }}")
                moves.append(f".ds-scene-view i:nth-child({i + 1}) {{ --dir: {1 if i % 2 else -1}; animation: ds-roll {5 + i * .6:.1f}s ease-in-out {-i * .9:.1f}s infinite alternate,"
                             f" ds-bob 3.4s ease-in-out {-i * .55:.2f}s infinite alternate; }}")
        else:
            out.append(".ds-scene-view i { top: 0; margin-left: -20px; background: center / contain no-repeat; translate: 0 var(--y); transform: rotate(var(--r)); }")
            for i, body in enumerate(things):
                out.append(f".ds-scene-view i:nth-child(5n+{i + 1}) {{ background-image: {uri(body)}; }}")
            out.append(".ds-scene-view i:nth-child(3n) { opacity: 0.55; }")
            for i, (x, y) in enumerate(scatter(rnd, COUNT)):
                size, d, r = between(30, 46), between(*secs), between(0, 360)
                way = 1 if pattern == "sakura" or rnd.random() < .5 else -1
                out.append(f".ds-scene-view i:nth-child({i + 1}) {{ left: {x / 3.9:.1f}%; width: {size:.0f}px; height: {size:.0f}px; --y: {y - 46:.0f}px; --r: {r:.0f}deg; "
                           f"--to: {r + way * turn:.0f}deg; --dx: {dx * between(.6, 1.2):.0f}px; --d: {d:.1f}s; --t: {-y / (HEIGHT + 56) * d:.1f}s; }}")
            moves.append(".ds-scene-view i { animation: ds-fall var(--d) linear var(--t) infinite, ds-turn calc(var(--d) * 0.42) ease-in-out infinite alternate; }")
        # 帯を細くして止める画面（進み具合のある画面と、ds-scene--still）
        still = ("body:has(.ds-steps) .ds-scene", ".ds-scene--still")
        out.append(", ".join(f"{q} .ds-scene-view" for q in still) + " { height: 28px; }")
        out.append(", ".join(f"{q} .ds-scene-view i" for q in still) + " { margin-top: -52px; }")
        # 完了の印のまわり
        out += [".ds-done { height: 190px; }", ".ds-done i { display: block; position: absolute; left: 50%; top: 50%; width: 30px; height: 30px; margin: -15px; "
                "background: center / contain no-repeat; transform: translate(var(--x), var(--y)) rotate(var(--r)); }"]
        for i, body in enumerate(burst):
            out.append(f".ds-done i:nth-of-type({len(burst)}n+{i + 1}) {{ background-image: {uri(body)}; }}")
        for i in range(BURST):
            a, l = math.radians(i * 360 / BURST + between(-7, 7)), between(95, 165)
            out.append(f".ds-done i:nth-of-type({i + 1}) {{ --x: {l * math.cos(a):.0f}px; --y: {l * .5 * math.sin(a):.0f}px; --r: {between(-200, 200):.0f}deg; }}")
    calm = [".ds-step--done::before, .ds-step[aria-current=\"step\"]::before { animation: ds-draw 0.35s ease-out both; }",
            ".ds-step:nth-child(2)::before { animation-delay: 0.3s; }", ".ds-step:nth-child(n+3)::before { animation-delay: 0.6s; }",
            ".ds-done circle { stroke-dasharray: 208; animation: ds-ink 0.6s ease-out 0.8s both; }",
            ".ds-done path { stroke-dasharray: 46; animation: ds-ink-mark 0.3s ease-out 1.3s both; }",
            ".ds-button { transition: background 0.15s, transform 0.1s; }", ".ds-button:active { transform: translateY(2px) scale(0.98); }"]
    lively = [".ds-card { animation: ds-arrive 0.4s ease-out both; }", ".ds-card:nth-of-type(2) { animation-delay: 0.1s; }", ".ds-card:nth-of-type(n+3) { animation-delay: 0.2s; }"]
    if pattern != "none":
        lively += moves + [f".ds-done i {{ animation: ds-pop 1.5s cubic-bezier(0.12, 0.75, 0.25, 1) 1.45s both; }}",
                           ".ds-scene-stop { display: flex; }",
                           ".ds-scene:has(.ds-scene-stop input:checked) i { animation-play-state: paused; }",
                           "body:has(.ds-steps) .ds-scene i, .ds-scene--still i, .ds-scene:not(:has(.ds-scene-stop input)) i { animation: none !important; }",
                           "body:has(.ds-steps) .ds-scene-stop, .ds-scene--still .ds-scene-stop { display: none; }"]
    # tokens.css は components.css より先に読まれるので、:root を付けて優先させる
    strong = lambda line: re.sub(r"^[^{]+", lambda m: ", ".join(":root " + x.strip().removeprefix(":root ") for x in re.split(r",(?![^(]*\))", m[0])) + " ", line)
    out, calm, lively = ([strong(x) for x in xs] for xs in (out, calm, lively))
    if motion != "none":
        rules = calm + (lively if motion == "lively" else [])
        out += ["@media (prefers-reduced-motion: no-preference) {", *("  " + x for x in rules), "}",
                "@keyframes ds-draw { from { transform: scaleX(0); } }",
                "@keyframes ds-ink { from { stroke-dashoffset: 208; } to { stroke-dashoffset: 0; } }",
                "@keyframes ds-ink-mark { from { stroke-dashoffset: 46; opacity: 0; } to { stroke-dashoffset: 0; opacity: 1; } }"]
        if motion == "lively":
            out += ["@keyframes ds-arrive { from { opacity: 0; transform: translateY(10px); } }"]
        if motion == "lively" and pattern != "none":
            out += [f"@keyframes ds-fall {{ from {{ translate: calc(var(--dx) * -0.5) -46px; }} to {{ translate: calc(var(--dx) * 0.5) {HEIGHT + 10}px; }} }}",
                    "@keyframes ds-turn { from { transform: translateX(-9px) rotate(var(--r)); } to { transform: translateX(9px) rotate(var(--to)); } }",
                    "@keyframes ds-roll { from { translate: calc(var(--dir) * -18px) 0; } to { translate: calc(var(--dir) * 18px) 0; } }",
                    "@keyframes ds-bob { from { transform: translateY(-4px); } to { transform: translateY(5px); } }",
                    "@keyframes ds-pop { 0% { transform: translate(0, 0) scale(0); opacity: 0; } 25% { opacity: 1; } 100% { transform: translate(var(--x), var(--y)) rotate(var(--r)); } }"]
    return "\n" + MARK + "\n" + "\n".join(out) + "\n"


def load(path):
    try:
        t = json.loads(Path(path).read_text(encoding="utf-8"))
    except json.JSONDecodeError as x:
        raise ValueError(f"{path} が JSON として読めない: {x}")
    if unknown := set(t) - set(CHOICES) - {"name", "words", "why", "key"}:
        raise ValueError(f"{path} に知らない項目がある: {'・'.join(sorted(unknown))}")
    if not t.get("name"):
        raise ValueError(f"{path} に name がない")
    return {**DEFAULTS, **t}


def render(css, t, origin):
    """(tokens.css の中身, 知らせること)。css は今の tokens.css（どの雰囲気のものでも結果は同じ）"""
    values, notes = compute(t, {n[2:]: v for _, n, v, _ in tokens(css)})
    css = css.split(":root {", 1)[1].split("\n}", 1)[0] + "\n}\n"
    for name, value in values.items():
        css, n = re.subn(rf"(?m)^(  --{re.escape(name)}:) [^;]+;", lambda m: f"{m[1]} {value};", css)
        assert n == 1, name
    head = (f"/* デザインシステムの値（トークン）。雰囲気: {t['name']}（{origin}）。\n"
            "   画面の CSS は、色・寸法をここの変数だけで書く。theme.py が作るので、手で直さない。 */\n")
    return head + ":root {" + css + scene_css(t["pattern"], t["motion"]), notes


SCENE_HTML = ('<div class="ds-scene">\n  <div class="ds-scene-view" aria-hidden="true">' + "<i></i>" * COUNT + "</div>\n"
              '  <label class="ds-choice ds-scene-stop"><input type="checkbox"> 模様を止める</label>\n</div>')


def preview(t, styles):
    return f"""<!DOCTYPE html>
<html lang="ja">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>{html.escape(t['name'])}</title>
  {styles}
</head>
<body>
<header class="ds-header">
  <a class="ds-header-name" href="#top">備品貸出システム</a>
  <nav class="ds-nav" aria-label="画面"><a href="#top" aria-current="page">さがす</a><a href="#top">申請</a></nav>
</header>
{SCENE_HTML}
<main class="ds-main" id="top">
  <h1 class="ds-title">備品をさがす</h1>
  <form class="ds-search" role="search" aria-label="備品">
    <div class="ds-field">
      <label class="ds-label" for="keyword">備品の名前</label>
      <input class="ds-input" id="keyword" name="keyword" type="search" value="プロジェクター">
    </div>
    <button class="ds-button ds-button--primary" type="button">検索する</button>
  </form>
  <section class="ds-section" aria-labelledby="result">
    <h2 class="ds-heading" id="result">検索結果</h2>
    <article class="ds-card">
      <h3 class="ds-card-title"><a href="#top">プロジェクター（小型）</a></h3>
      <p>会議室への持ち込み用。利用料は <strong>1日300円</strong> です。</p>
      <span class="ds-status ds-status--warning">残り1台</span>
    </article>
  </section>
  <div class="ds-notice"><p class="ds-notice-title">受け取りは総務窓口です</p><p>平日の9時から17時まで開いています。</p></div>
  <div class="ds-actions"><a class="ds-button" href="#top">申請の一覧へ</a></div>
</main>
</body>
</html>
"""


def compare(paths):
    """候補を横に並べた、1ファイルで開けるページ"""
    css, parts = (HERE / "tokens.css").read_text(encoding="utf-8"), (HERE / "components.css").read_text(encoding="utf-8")
    cards, all_notes = "", []
    for p in paths:
        t = load(p)
        own, notes = render(css, t, Path(p).name)
        all_notes += [f"{t['name']}: {n}" for n in notes]
        page = preview(t, f"<style>{own}\n{parts}</style>")
        cards += (f"<figure><figcaption>{html.escape(t['name'])}</figcaption><iframe title=\"{html.escape(t['name'])}\" srcdoc=\"{html.escape(page)}\"></iframe>"
                  f"<p>{html.escape(t.get('why', ''))}</p></figure>\n")
    return f"""<!DOCTYPE html>
<html lang="ja"><head><meta charset="UTF-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>雰囲気の見比べ</title>
<style>body {{ margin: 16px; font-family: system-ui, sans-serif; line-height: 1.7; }} div {{ display: flex; gap: 24px; overflow-x: auto; }}
figure {{ flex: none; width: 390px; max-width: 85vw; margin: 0; }} figcaption {{ font-weight: bold; }} iframe {{ width: 100%; height: 75vh; border: 1px solid #6f7c8a; }}</style></head>
<body><h1>雰囲気の見比べ</h1><div>
{cards}</div></body></html>
""", all_notes


def main(argv):
    usage = "使い方: theme.py apply theme.json ／ theme.py compare 候補.json … -o 出力.html"
    try:
        if len(argv) == 2 and argv[0] == "apply":
            t, out = load(argv[1]), HERE / "tokens.css"
            css, notes = render(out.read_text(encoding="utf-8"), t, Path(argv[1]).as_posix())
            out.write_text(css, encoding="utf-8")
            print(f"作りました: {out}（{t['name']}）")
        elif len(argv) >= 4 and argv[0] == "compare" and argv[-2] == "-o":
            page, notes = compare(argv[1:-2])
            Path(argv[-1]).write_text(page, encoding="utf-8")
            print("作りました:", argv[-1])
        else:
            sys.exit(usage)
    except (ValueError, OSError) as x:
        sys.exit(f"作れません: {x}")
    for n in notes:
        print("  -", n)


if __name__ == "__main__":
    main(sys.argv[1:])
