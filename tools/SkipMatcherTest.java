package com.dsh.shakeskip;

/** 桌面上直接运行：javac -d out tools/SkipMatcherTest.java src/com/dsh/shakeskip/SkipMatcher.java */
public class SkipMatcherTest {
    private static int failures;

    private static void expect(boolean condition, String message) {
        if (!condition) {
            failures++;
            System.out.println("FAIL: " + message);
        }
    }

    public static void main(String[] args) {
        String[] skip = {
                "跳过", "跳过广告", "跳过 5s", "跳过广告 3s", "5s 跳过",
                "跳過", "Skip", "Skip Ad", "SKIP AD", "skip ad 5", "跳过广告，2秒后可关闭",
                " 跳过 \n", "点击跳过", "一键跳过", "剩余 3 秒 跳过", "5s 跳过广告",
                "跳过 04", "跳过此广告", "跳過廣告", "跳过视频广告，5秒后自动关闭",
                "Skip in 5", "Skip 5s", "Skip ads"
        };
        for (String label : skip) {
            expect(SkipMatcher.isSkip(label), "should skip: [" + label + "]");
        }
        String[] notSkip = {
                "", "   ", "广告", "关闭", "继续观看", "进入应用", "了解更多",
                "请跳过此步骤后继续，这是一段很长的正文文字不应被当作按钮",
                "This is a very long paragraph that mentions skip somewhere inside",
                // 本应用在桌面上的名字，之前被自动跳过误当成按钮
                "摇一摇跳过广告", "自动跳过", "SuperSkip", "广告跳过",
                // DSH Go 文件卡片里的安装包/说明文件，不能识别成跳过
                "ShakeSkip", "ShakeSkip-0.3.apk", "ShakeSkip-README.md",
                // 支付/密码/验证等正常流程按钮
                "跳过密码", "跳过验证", "跳过绑卡", "跳过设置", "跳过登录",
                "跳过支付", "跳过此步骤", "跳过更新", "跳过流程", "跳过下一步",
                "跳过广告后进入应用", "skip password", "skip verification",
                "Skip to content", "skip setup", "skip login",
                null
        };
        for (String label : notSkip) {
            expect(!SkipMatcher.isSkip(label), "should not skip: [" + label + "]");
        }

        String[] close = {
                "关闭", "關閉", "关闭广告", "關閉廣告", "关闭广告 5s",
                "×", "✕", "✖", "╳", "✗", "✘", "x", "X", "Close", "CLOSE", "close ad"
        };
        for (String label : close) {
            expect(SkipMatcher.isClose(label), "should close: [" + label + "]");
        }
        String[] notClose = {
                "", "广告", "跳过", "关闭设置", "x5", "1x", "关闭提醒",
                "close to the edge of the screen which is a very long text label",
                null
        };
        for (String label : notClose) {
            expect(!SkipMatcher.isClose(label), "should not close: [" + label + "]");
        }

        String[] skipIds = {
                "com.byted.pangle:id/tt_splash_skip_btn",
                "com.MobileTicket:id/tv_skip",
                "com.baidu.netdisk:id/ad_skip",
                "com.qq.e.ads:id/ksad_splash_skip",
                "com.example:id/skip_btn",
                "com.example:id/tv_count_down",
                "com.example:id/countdown",
                "com.coolapk.market:id/sdm_myoffer_splash_skip_area",
                "GdtCountDownView"
        };
        for (String id : skipIds) {
            expect(SkipMatcher.isSkipId(id), "should skip by id: [" + id + "]");
        }
        String[] notSkipIds = {
                "", "com.example:id/download_progress", "com.example:id/count",
                "com.byted.pangle:id/tt_splash_ad_btn", "com.example:id/close_ad",
                "com.MobileTicket:id/fl_skip_wrong", "com.example:id/skip_failed",
                "com.example:id/fake_skip", "com.example:id/skip_invalid",
                "com.example:id/skip_password", "com.example:id/pay_skip",
                "com.example:id/skip_verify", "com.example:id/skip_login",
                "com.example:id/sms_count_down", "ShakeSkip-0.3.apk",
                "ShakeSkip-README.md", null
        };
        for (String id : notSkipIds) {
            expect(!SkipMatcher.isSkipId(id), "should not skip by id: [" + id + "]");
        }

        String[] skipDescs = {
                "GdtCountDownView", "GdtCountDownView ",
                "com.byted.pangle:id/tt_splash_skip_btn"
        };
        for (String desc : skipDescs) {
            expect(SkipMatcher.isSkipDesc(desc), "should skip by desc: [" + desc + "]");
        }
        String[] notSkipDescs = {
                "", "ShakeSkip", "ShakeSkip-0.3.apk", "ShakeSkip-README.md",
                "v0.3：更新下载优先走 GitHub", "Skip", "跳过", null
        };
        for (String desc : notSkipDescs) {
            expect(!SkipMatcher.isSkipDesc(desc), "should not skip by desc: [" + desc + "]");
        }

        String[] fileNames = {
                "ShakeSkip-0.3.apk", "ShakeSkip-README.md", "v0.3 更新说明.md",
                "download/app.apk", "a.zip", "123.apk"
        };
        for (String name : fileNames) {
            expect(SkipMatcher.isFileName(name), "should be file name: [" + name + "]");
        }
        String[] notFileNames = {"", "ShakeSkip", "跳过", "Skip Ad",
                "com.byted.pangle:id/tt_splash_skip_btn", "GdtCountDownView", null};
        for (String name : notFileNames) {
            expect(!SkipMatcher.isFileName(name), "should not be file name: [" + name + "]");
        }

        String[] adCloses = {
                "关闭广告", "关闭广告 5s", "關閉廣告", "Close Ad", "CLOSE AD",
                "closead", "close_ad"
        };
        for (String label : adCloses) {
            expect(SkipMatcher.isAdClose(label), "should be ad close: [" + label + "]");
        }
        String[] notAdCloses = {"", "关闭", "×", "✕", "Close", "关闭提醒", "广告", null};
        for (String label : notAdCloses) {
            expect(!SkipMatcher.isAdClose(label), "should not be ad close: [" + label + "]");
        }

        String[] adContexts = {
                "com.byted.pangle:id/ad_container", "com.example:id/splash_container",
                "SplashAdActivity", "com.example:id/ad_close_btn",
                "com.example:id/ads_container", "com.example:id/tt_splash_container"
        };
        for (String value : adContexts) {
            expect(SkipMatcher.isAdContext(value), "should be ad context: [" + value + "]");
        }
        String[] notAdContexts = {
                "com.android.intentresolver:id/close", "ShareSheetActivity",
                "com.hihonor.android.share", "com.example:id/iv_close",
                "com.example:id/header", "分享 2 项", null
        };
        for (String value : notAdContexts) {
            expect(!SkipMatcher.isAdContext(value), "should not be ad context: [" + value + "]");
        }

        String[] closeIds = {
                "com.example:id/iv_close", "com.example:id/ad_close_btn",
                "com.baidu.netdisk:id/banner_item_close", "com.example:id/dismiss"
        };
        for (String id : closeIds) {
            expect(SkipMatcher.isCloseId(id), "should close by id: [" + id + "]");
        }
        String[] notCloseIds = {"", "com.example:id/closed_caption", "com.example:id/ad_btn", null};
        for (String id : notCloseIds) {
            expect(!SkipMatcher.isCloseId(id), "should not close by id: [" + id + "]");
        }

        // 支付/金融场景保护
        expect(SkipMatcher.isPaymentContext("com.jingdong.app.mall",
                "com.jingdong.app.mall.pay.JDPayActivity", ""), "JD pay activity must be protected");
        expect(SkipMatcher.isPaymentContext("com.jingdong.app.mall",
                "com.jingdong.app.mall.WebActivity", "收银台"), "JD cashier title must be protected");
        expect(SkipMatcher.isPaymentContext("com.example.shop",
                "com.example.shop.PayActivity", ""), "PayActivity must be protected");
        expect(SkipMatcher.isPaymentContext("com.example.app",
                "com.example.app.MainActivity", "确认订单"), "order title must be protected");
        expect(SkipMatcher.isPaymentContext("com.eg.android.AlipayGphone", "", ""),
                "Alipay must be protected");
        expect(SkipMatcher.isPaymentContext("com.tencent.mm", "", ""),
                "WeChat must be protected");
        expect(SkipMatcher.isPaymentContext("com.icbc", "", ""),
                "ICBC must be protected");
        expect(SkipMatcher.isPaymentContext("com.example.payapp", "", ""),
                "package containing pay must be protected");
        expect(!SkipMatcher.isPaymentContext("com.jingdong.app.mall",
                "com.jingdong.app.mall.MainActivity", "京东"), "JD main page is not a payment page");
        expect(!SkipMatcher.isPaymentContext("com.MobileTicket",
                "com.MobileTicket.ui.dialog.SplashAdDialog", "铁路12306"),
                "12306 splash is not a payment page");
        expect(!SkipMatcher.isPaymentContext("com.coolapk.market",
                "com.coolapk.market.view.main.MainActivity", "酷安"),
                "CoolApk main page is not a payment page");

        if (failures == 0) {
            System.out.println("All SkipMatcher tests passed.");
        } else {
            System.out.println(failures + " test(s) failed.");
            System.exit(1);
        }
    }
}
