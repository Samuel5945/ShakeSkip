#!/usr/bin/env python3
"""
Generate assets/splash_rules.json from the GKD subscription.

Source:
  @gkd-kit/subscription 1.186.0 (MIT License), bundled as
  tools/gkd-subscription-1.186.0.json5

Only a deliberately small and safe subset is imported:
  * enabled groups whose name contains "开屏广告";
  * single-node selectors only (no parent/sibling relations, no logical OR
    inside an attribute block, no regex, no methods);
  * at least one positive, non-generic view id condition (id / vid);
  * the view id / text suggests skip / close / jump / countdown / splash button;
  * ids and labels related to payment, password, verification, login, settings,
    updates, guidance, orders, etc. are rejected;
  * rules pointing at payment/bank/wallet packages are skipped.

The app keeps its own safety gates (payment pages, keyboard, 10 second launch
window, max one automatic click per launch) at runtime.

Requires: pip install json5
Run:      python3 tools/build_gkd_rules.py
"""
import json
import json5
import re
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
SRC = HERE / "gkd-subscription-1.186.0.json5"
OUT = ROOT / "assets" / "splash_rules.json"
VERSION = "1.186.0"

PAYMENT_PKG_EXACT = {
    "com.eg.android.AlipayGphone", "com.tencent.mm", "com.tencent.mobileqq",
    "com.jd.jrapp", "com.unionpay", "com.unionpay.tsmservice",
    "com.chinatelecom.bestpay.bestpay", "com.icbc", "com.chinamworld.main",
    "com.android.bankabc", "com.chinamworld.bocmbci",
    "com.cmbchina.ccd.pluto.cmbActivity", "com.bankcomm.Bankcomm",
    "com.yitong.mbank.psbc", "com.spdb.mobilebank.per", "com.cgbchina.xpt",
    "com.cebbank.mobile.cemb", "com.pingan.paces.ccms", "com.pingan.finance",
    "com.tenpay.android", "com.alipay.android.app", "com.paypal.android.p2pmobile",
    "com.google.android.apps.walletnfcrel", "com.samsung.android.spay",
}
PKG_BLOCK_WORDS = ("pay", "wallet", "bank", "unionpay", "tenpay", "alipay", "bestpay")
ID_BLOCK_WORDS = (
    "wrong", "fail", "fake", "invalid", "password", "passwd", "passcode",
    "pay", "payment", "wallet", "bank", "verify", "verification", "auth",
    "captcha", "sms", "bind", "login", "register", "setting", "update",
    "upgrade", "guide", "tutorial", "order", "checkout", "trade", "code",
    "realname", "identity",
)
TEXT_BLOCK_WORDS = (
    "密码", "验证码", "绑卡", "绑定", "支付", "付款", "收银台", "银行卡",
    "免密", "刷脸", "指纹", "实名", "登录", "注册", "设置", "更新", "升级",
    "步骤", "流程", "授权", "协议", "隐私", "删除", "注销",
)
SAFE_ID_TOKENS = (
    "skip", "jump", "close", "dismiss", "count", "timer", "time",
    "progress", "splash_tv",
)
SAFE_TEXT_TOKENS = ("跳过", "跳過", "skip", "关闭", "關閉", "close", "×")

ALLOWED_STR_ATTRS = {"id", "vid", "text", "desc", "name"}
ALLOWED_INT_ATTRS = {"text.length", "desc.length", "childCount"}
ALLOWED_BOOL_ATTRS = {
    "clickable", "visibleToUser", "enabled", "focusable", "checkable",
    "checked", "editable", "longClickable", "selected",
}
STR_OPS = {"=", "!=", "^=", "$=", "*="}
INT_OPS = {"=", "!=", "<", "<=", ">", ">="}
BOOL_OPS = {"=", "!="}


class SkipRule(Exception):
    pass


def parse_quote(s, i):
    q = s[i]
    buf = []
    i += 1
    while i < len(s):
        c = s[i]
        if c == "\\" and i + 1 < len(s):
            n = s[i + 1]
            if n == "u" and i + 5 < len(s):
                try:
                    buf.append(chr(int(s[i + 2:i + 6], 16)))
                    i += 6
                    continue
                except ValueError:
                    pass
            mapping = {"n": "\n", "t": "\t", "r": "\r", "\\": "\\",
                       "'": "'", '"': '"', "`": "`"}
            buf.append(mapping.get(n, n))
            i += 2
            continue
        if c == q:
            return "".join(buf), i + 1
        buf.append(c)
        i += 1
    raise SkipRule("unterminated quote")


def extract_blocks(s):
    outside = []
    blocks = []
    i = 0
    while i < len(s):
        c = s[i]
        if c == "[":
            depth = 1
            j = i + 1
            buf = []
            while j < len(s) and depth > 0:
                ch = s[j]
                if ch in "'\"`":
                    q = ch
                    buf.append(ch)
                    j += 1
                    while j < len(s):
                        buf.append(s[j])
                        if s[j] == "\\" and j + 1 < len(s):
                            buf.append(s[j + 1])
                            j += 2
                            continue
                        if s[j] == q:
                            j += 1
                            break
                        j += 1
                    continue
                if ch == "[":
                    depth += 1
                elif ch == "]":
                    depth -= 1
                    if depth == 0:
                        j += 1
                        break
                buf.append(ch)
                j += 1
            if depth != 0:
                raise SkipRule("unbalanced []")
            blocks.append("".join(buf))
            i = j
            continue
        outside.append(c)
        i += 1
    return "".join(outside), blocks


def split_outside_quotes(s, sep):
    parts = []
    start = 0
    i = 0
    while i < len(s):
        c = s[i]
        if c in "'\"`":
            _, i = parse_quote(s, i)
            continue
        if s.startswith(sep, i):
            parts.append(s[start:i])
            i += len(sep)
            start = i
            continue
        if c in "()|!":
            raise SkipRule("logical expression")
        i += 1
    parts.append(s[start:])
    return parts


def parse_literal(s):
    s = s.strip()
    if not s:
        raise SkipRule("empty value")
    if s[0] in "'\"`":
        val, end = parse_quote(s, 0)
        if end != len(s):
            raise SkipRule("trailing value")
        return val
    if s == "true":
        return True
    if s == "false":
        return False
    if s == "null":
        return None
    if re.fullmatch(r"-?\d+", s):
        return int(s)
    raise SkipRule("unsupported value")


def find_op(part):
    i = 0
    while i < len(part):
        c = part[i]
        if c in "'\"`":
            _, i = parse_quote(part, i)
            continue
        for op in ("!=", ">=", "<=", "^=", "$=", "*=", "~=", "==", "=", ">", "<"):
            if part.startswith(op, i):
                return i, op
        i += 1
    return -1, None


def parse_condition(part):
    pos, op = find_op(part)
    if pos < 0:
        raise SkipRule("no operator")
    left = part[:pos].strip()
    right = part[pos + len(op):].strip()
    if not re.fullmatch(r"[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)?", left):
        raise SkipRule("unsupported left side")
    if op == "~=":
        raise SkipRule("regex")
    if op == "==":
        op = "="
    val = parse_literal(right)
    if val is None:
        raise SkipRule("null comparison")
    if left in ALLOWED_STR_ATTRS:
        if op not in STR_OPS or not isinstance(val, str):
            raise SkipRule("bad string condition")
        return left, op, val
    if left in ALLOWED_INT_ATTRS:
        if op not in INT_OPS or not isinstance(val, int) or isinstance(val, bool):
            raise SkipRule("bad int condition")
        return left, op, val
    if left in ALLOWED_BOOL_ATTRS:
        if op not in BOOL_OPS or not isinstance(val, bool):
            raise SkipRule("bad bool condition")
        return left, op, val
    raise SkipRule("unsupported attribute " + left)


def parse_selector(s):
    outside, blocks = extract_blocks(s)
    outside = outside.replace("@", "").strip()
    if outside in ("", "*"):
        cls = None
    elif re.fullmatch(r"[A-Za-z_][A-Za-z0-9_.$]*", outside):
        cls = outside
    else:
        raise SkipRule("relational or multi-node selector")
    conds = []
    for block in blocks:
        if not block.strip():
            raise SkipRule("empty block")
        for part in split_outside_quotes(block, "&&"):
            if not part.strip():
                raise SkipRule("empty condition")
            conds.append(parse_condition(part))
    return cls, conds


def as_list(v):
    if v is None:
        return []
    if isinstance(v, str):
        return [v]
    if isinstance(v, list):
        return [x for x in v if isinstance(x, str)]
    return []


def collect_rule_items(group):
    out = []
    rules = group.get("rules")

    def add(item, matches):
        out.append({"item": item, "matches": matches})

    if isinstance(rules, str):
        add({}, [rules])
    elif isinstance(rules, dict):
        m = rules.get("matches")
        add(rules, [m] if isinstance(m, str) else [x for x in (m or []) if isinstance(x, str)])
    elif isinstance(rules, list):
        for r in rules:
            if isinstance(r, str):
                add({}, [r])
            elif isinstance(r, dict):
                m = r.get("matches")
                add(r, [m] if isinstance(m, str) else [x for x in (m or []) if isinstance(x, str)])
    return out


def generic_id(value):
    v = value.lower()
    if "skip" in v or "tt_splash_skip_btn" in v:
        return True
    return "count" in v and "down" in v and "download" not in v


def convertible_rule(item, matches, group):
    if item.get("enable") is False:
        return None
    if item.get("preKeys") or item.get("excludeMatches"):
        return None
    if item.get("action") not in (None, "click", "clickNode", "clickCenter"):
        return None
    try:
        cls, conds = parse_selector(matches)
    except SkipRule:
        return None
    id_conds = [
        c for c in conds
        if c[0] in ("id", "vid") and c[1] in ("=", "^=", "$=", "*=") and isinstance(c[2], str)
    ]
    if not id_conds:
        return None
    if all(generic_id(c[2]) for c in id_conds):
        return None
    safe = False
    for attr, _op, value in conds:
        if not isinstance(value, str):
            continue
        low = value.lower()
        if attr in ("id", "vid") and any(w in low for w in ID_BLOCK_WORDS):
            return None
        if attr in ("text", "desc") and any(w in value for w in TEXT_BLOCK_WORDS):
            return None
        if attr in ("id", "vid") and any(t in low for t in SAFE_ID_TOKENS):
            safe = True
        if attr in ("text", "desc") and any(t in value for t in SAFE_TEXT_TOKENS):
            safe = True
    if not safe:
        return None
    acts = as_list(item.get("activityIds")) or as_list(group.get("activityIds"))
    excl = as_list(group.get("excludeActivityIds")) + as_list(item.get("excludeActivityIds"))
    return {
        "class": cls,
        "conditions": [
            {"attr": a, "op": o, "value": v} for a, o, v in conds
        ],
        "activities": acts,
        "excludeActivities": excl,
    }


def main():
    data = json5.loads(SRC.read_text(encoding="utf-8"))
    apps_out = {}
    for app in data.get("apps", []):
        pkg = app.get("id")
        if not pkg:
            continue
        if pkg in PAYMENT_PKG_EXACT or any(w in pkg.lower() for w in PKG_BLOCK_WORDS):
            continue
        deprecated = set(app.get("deprecatedKeys") or [])
        app_rules = []
        for group in app.get("groups", []):
            if "开屏广告" not in group.get("name", ""):
                continue
            if group.get("enable") is False or group.get("key") in deprecated:
                continue
            for rec in collect_rule_items(group):
                for match in rec["matches"]:
                    rule = convertible_rule(rec["item"], match, group)
                    if not rule:
                        continue
                    key = json.dumps(rule, sort_keys=True, ensure_ascii=False)
                    if any(json.dumps(x, sort_keys=True, ensure_ascii=False) == key
                           for x in app_rules):
                        continue
                    app_rules.append(rule)
        if app_rules:
            apps_out[pkg] = {"rules": app_rules}

    result = {
        "source": "@gkd-kit/subscription %s (MIT License)" % VERSION,
        "apps": apps_out,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(result, ensure_ascii=False, indent=1) + "\n",
                   encoding="utf-8")
    total = sum(len(v["rules"]) for v in apps_out.values())
    print("apps=%d rules=%d -> %s" % (len(apps_out), total, OUT))
    for pkg in sorted(apps_out):
        print(" ", pkg, len(apps_out[pkg]["rules"]))


if __name__ == "__main__":
    main()
