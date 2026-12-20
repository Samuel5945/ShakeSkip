package com.dsh.shakeskip;

import java.util.Locale;

/**
 * 纯 Java 的按钮文字匹配逻辑（不依赖 Android，方便在桌面上做单元测试）。
 *
 * 只识别"跳过"类广告按钮：前面的内容只能是倒计时/标点/「点击」等动词，
 * 后面的内容只能是广告/倒计时相关词，避免把「跳过密码」「跳过验证」「跳过绑卡」
 * 「跳过设置」之类的正常流程按钮当成广告按钮。
 */
final class SkipMatcher {
    /** 跳过按钮的标签都很短；超过这个长度基本是正文，避免误点。 */
    private static final int MAX_LABEL_LENGTH = 16;

    /** "跳过"后面允许出现的字符：广告/视频/倒计时/关闭等。 */
    private static final String CJK_SUFFIX_CHARS =
            "广告廣告此本视频視頻秒后後可关闭關閉剩餘余倒计計时時分钟分鐘自自动動"
                    + "|·,，.-:：()（）【】/、。!！?？sSxX";

    private static final String[] LATIN_SUFFIX_TOKENS = {
            "ad", "ads", "in", "s", "sec", "secs", "second", "seconds", "now"
    };

    /** 文件名后缀：文件列表里的 ShakeSkip-*.apk / *.md 不能当成跳过按钮。 */
    private static final String[] DOCUMENT_EXTENSIONS = {
            ".apk", ".apks", ".xapk", ".apkm", ".zip", ".rar", ".7z", ".md",
            ".txt", ".json", ".html", ".htm", ".pdf", ".doc", ".docx", ".xls",
            ".xlsx", ".ppt", ".pptx", ".csv", ".log", ".png", ".jpg", ".jpeg",
            ".webp", ".gif", ".mp4", ".mp3", ".flac", ".wav"
    };

    /** 支付/金融类应用：在这些应用里不做任何自动/手动点击。 */
    private static final String[] PAYMENT_PACKAGES = {
            "com.eg.android.AlipayGphone",
            "com.tencent.mm",
            "com.tencent.mobileqq",
            "com.jd.jrapp",
            "com.unionpay",
            "com.unionpay.tsmservice",
            "com.chinatelecom.bestpay.bestpay",
            "com.icbc",
            "com.chinamworld.main",
            "com.android.bankabc",
            "com.chinamworld.bocmbci",
            "com.cmbchina.ccd.pluto.cmbActivity",
            "com.bankcomm.Bankcomm",
            "com.yitong.mbank.psbc",
            "com.spdb.mobilebank.per",
            "com.cgbchina.xpt",
            "com.cebbank.mobile.cemb",
            "com.pingan.paces.ccms",
            "com.pingan.finance",
            "com.tenpay.android",
            "com.alipay.android.app",
            "com.paypal.android.p2pmobile",
            "com.google.android.apps.walletnfcrel",
            "com.samsung.android.spay"
    };

    /** 支付/收银台/密码/验证等页面特征（包名、Activity 类名、窗口标题）。 */
    private static final String[] PAYMENT_KEYWORDS = {
            "pay", "payment", "cashier", "wallet", "bank", "verify", "verification",
            "password", "passwd", "passcode", "oauth", "authorization", "authorize",
            "authentication", "authactivity", "fingerprint", "captcha",
            "unionpay", "alipay", "tenpay", "bindcard", "bankcard", "checkout",
            "trade", "orderactivity", "orderpay", "orderdetail",
            "faceverify", "faceauth", "smscode", "realname",
            "支付", "付款", "收银台", "密码", "验证码", "绑卡", "绑定", "银行卡",
            "免密", "刷脸", "指纹", "实名", "充值", "转账", "钱包", "账单",
            "结算", "订单", "下单", "扣款", "签约"
    };

    private SkipMatcher() { }

    static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace('\u00A0', ' ')
                .replace('\u3000', ' ')
                .replace('\n', ' ')
                .replace('\r', ' ')
                .trim();
    }

    /** 明确的"跳过"类广告按钮：跳过 / 跳過 / Skip / Skip Ad / 跳过 04 等。 */
    static boolean isSkip(String raw) {
        String s = normalize(raw);
        if (s.isEmpty() || s.length() > MAX_LABEL_LENGTH) {
            return false;
        }
        int cn = s.indexOf("跳过");
        if (cn < 0) {
            cn = s.indexOf("跳過");
        }
        if (cn >= 0) {
            return skipPrefixAllowed(s.substring(0, cn))
                    && skipSuffixAllowedCjk(s.substring(cn + 2));
        }
        String lower = s.toLowerCase(Locale.ROOT);
        int en = lower.indexOf("skip");
        if (en < 0) {
            return false;
        }
        return skipPrefixAllowed(s.substring(0, en))
                && skipSuffixAllowedLatin(lower.substring(en + 4));
    }

    /** 文字/描述里是否包含文件名（如 ShakeSkip-0.3.apk、ShakeSkip-README.md）。 */
    static boolean isFileName(String raw) {
        String s = normalize(raw).toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return false;
        }
        for (String ext : DOCUMENT_EXTENSIONS) {
            int from = 0;
            while (true) {
                int idx = s.indexOf(ext, from);
                if (idx < 0) {
                    break;
                }
                int end = idx + ext.length();
                boolean before = idx > 0 && (Character.isLetterOrDigit(s.charAt(idx - 1))
                        || s.charAt(idx - 1) == '_' || s.charAt(idx - 1) == '-');
                boolean after = end >= s.length() || !Character.isLetterOrDigit(s.charAt(end));
                if (before && after) {
                    return true;
                }
                from = idx + 1;
            }
        }
        return false;
    }

    /** 只有明确写着「关闭广告 / Close Ad」的按钮才算广告关闭。 */
    static boolean isAdClose(String raw) {
        String s = normalize(raw);
        if (s.isEmpty()) {
            return false;
        }
        if (s.contains("关闭广告") || s.contains("關閉廣告")) {
            return true;
        }
        String lower = s.toLowerCase(Locale.ROOT);
        return lower.equals("close ad") || lower.equals("closead")
                || lower.equals("close_ad");
    }

    /** 节点类名 / 资源 id 是否带有广告容器或开屏页面的上下文标记。 */
    static boolean isAdContext(String raw) {
        String s = normalize(raw).toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return false;
        }
        String[] tokens = {
                "ad_container", "adcontainer", "ad_view", "adview", "ad_layout",
                "ad_layer", "adlayer", "advert", "splash", "open_ad", "openad",
                "native_ad", "nativead", "ads_container", "adscontainer",
                "ad_close", "adclose", "close_ad"
        };
        for (String token : tokens) {
            if (s.contains(token)) {
                return true;
            }
        }
        return false;
    }

    /**
     * contentDescription 里偶尔会直接写广告 SDK 的控件名/资源 id（例如 GDT 的
     * GdtCountDownView）。不能把随便含 "skip" 的描述（如 ShakeSkip-0.3.apk）当成跳过；
     * 这类文件名和普通文本交给 isSkip() 的严格规则处理。
     */
    static boolean isSkipDesc(String raw) {
        String s = normalize(raw);
        if (s.isEmpty()) {
            return false;
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (isFileName(lower)) {
            return false;
        }
        if (lower.contains(":id/")) {
            return isSkipId(lower);
        }
        return lower.equals("gdtcountdownview");
    }

    /**
     * "跳过"前面的内容只允许是倒计时、标点或"点击/立即"这类动词，
     * 避免把"摇一摇"（本应用在桌面上的名字）、"自动跳过"等标签
     * 当成广告按钮点击。
     */
    private static boolean skipPrefixAllowed(String prefix) {
        String p = prefix == null ? "" : prefix.trim();
        if (p.isEmpty()) {
            return true;
        }
        String[] verbs = {"点击", "點擊", "点按", "點按", "轻触", "輕觸", "一键", "一鍵", "立即", "直接"};
        for (String verb : verbs) {
            p = p.replace(verb, "");
        }
        p = p.replaceAll("[\\d\\s.sS秒|·,，\\-:：后後可剩餘余倒计計时時]", "");
        return p.isEmpty();
    }

    /**
     * "跳过"后面的内容只允许广告/倒计时相关词。
     * 这样"跳过密码"、"跳过绑卡"、"跳过验证"、"跳过设置"、"跳过此步骤"等都会被拒绝。
     */
    private static boolean skipSuffixAllowedCjk(String suffix) {
        String s = normalize(suffix);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (Character.isWhitespace(ch) || Character.isDigit(ch)) {
                continue;
            }
            if (CJK_SUFFIX_CHARS.indexOf(ch) >= 0) {
                continue;
            }
            return false;
        }
        return true;
    }

    /** English suffix only allows ad/countdown words: Skip Ad, Skip in 5, Skip 5s, Skip now. */
    private static boolean skipSuffixAllowedLatin(String suffix) {
        String s = normalize(suffix);
        StringBuilder token = new StringBuilder();
        for (int i = 0; i <= s.length(); i++) {
            char ch = i < s.length() ? s.charAt(i) : ' ';
            if (Character.isLetter(ch)) {
                token.append(Character.toLowerCase(ch));
            } else if (token.length() > 0) {
                String word = token.toString();
                boolean allowed = false;
                for (String item : LATIN_SUFFIX_TOKENS) {
                    if (item.equals(word)) {
                        allowed = true;
                        break;
                    }
                }
                if (!allowed) {
                    return false;
                }
                token.setLength(0);
            }
        }
        return true;
    }

    /** 右上角"关闭 / ×"类按钮，需要配合位置判断再点击。 */
    static boolean isClose(String raw) {
        String s = normalize(raw);
        if (s.isEmpty() || s.length() > MAX_LABEL_LENGTH) {
            return false;
        }
        if (s.contains("关闭广告") || s.contains("關閉廣告")) {
            return true;
        }
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.equals("close") || lower.equals("close ad") || lower.equals("closead")) {
            return true;
        }
        return s.equals("关闭") || s.equals("關閉")
                || s.equals("×") || s.equals("✕") || s.equals("✖")
                || s.equals("╳") || s.equals("✗") || s.equals("✘")
                || lower.equals("x");
    }

    /**
     * 按控件 id 识别"跳过"按钮。很多广告按钮没有文字或 contentDescription，
     * 例如穿山甲的 {@code com.byted.pangle:id/tt_splash_skip_btn}，
     * 或者倒计时控件 {@code xxx_count_down}。
     */
    static boolean isSkipId(String raw) {
        String s = normalize(raw).toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return false;
        }
        if (isFileName(s)) {
            return false;
        }
        // 这些 id 往往属于密码/验证/支付/设置等流程，不点
        String[] blocked = {
                "wrong", "fail", "fake", "invalid", "password", "passwd", "passcode",
                "pay", "payment", "wallet", "bank", "verify", "verification", "auth",
                "captcha", "sms", "bind", "login", "register", "setting", "update",
                "upgrade", "guide", "tutorial", "order", "checkout", "trade", "code",
                "realname", "identity"
        };
        for (String word : blocked) {
            if (s.contains(word)) {
                return false;
            }
        }
        if (s.contains("skip")) {
            return true;
        }
        // GKD 全局开屏规则同样把 count+down（且不是 download）当作跳过控件
        return s.contains("count") && s.contains("down") && !s.contains("download");
    }

    /** 按控件 id 识别"关闭"按钮；调用方还会额外限制在屏幕右上区域。 */
    static boolean isCloseId(String raw) {
        String s = normalize(raw).toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return false;
        }
        if (s.contains("dismiss")) {
            return true;
        }
        // 排除 closed_caption 这类含 "closed" 而非关闭按钮的控件
        return s.contains("close") && !s.contains("closed");
    }

    /**
     * 支付/收银台/密码等敏感场景判断：命中任一包名、Activity 或窗口标题特征
     * 就完全跳过，不做任何点击。宁可不跳广告，也不碰支付流程。
     */
    static boolean isPaymentContext(String packageName, String activity, String windowTitle) {
        String pkg = packageName == null ? "" : packageName;
        if (!pkg.isEmpty()) {
            for (String item : PAYMENT_PACKAGES) {
                if (item.equalsIgnoreCase(pkg)) {
                    return true;
                }
            }
            String lowerPkg = pkg.toLowerCase(Locale.ROOT);
            if (lowerPkg.contains("pay") || lowerPkg.contains("wallet")
                    || lowerPkg.contains("bank") || lowerPkg.contains("unionpay")
                    || lowerPkg.contains("tenpay") || lowerPkg.contains("alipay")
                    || lowerPkg.contains("bestpay")) {
                return true;
            }
        }
        return containsPaymentKeyword(activity) || containsPaymentKeyword(windowTitle);
    }

    private static boolean containsPaymentKeyword(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        String lower = value.toLowerCase(Locale.ROOT);
        for (String keyword : PAYMENT_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
