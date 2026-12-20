package com.dsh.shakeskip;

import android.content.Context;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 读取 assets/splash_rules.json 里的应用级开屏规则。
 *
 * 规则由 tools/build_gkd_rules.py 从 GKD 订阅的「开屏广告」分组中筛选生成
 * （仅单节点属性匹配、带明确的跳过/关闭/倒计时类 id，不包含复杂关系选择器）。
 * 运行时仍会叠加 Service 层的支付保护、输入法保护、开屏时间窗等安全限制。
 */
final class SplashRuleEngine {
    private static final int MAX_NODES = 2500;

    private final Map<String, List<Rule>> apps;

    private SplashRuleEngine(Map<String, List<Rule>> apps) {
        this.apps = apps;
    }

    static final class Condition {
        final String attr;
        final String op;
        final Object value;

        Condition(String attr, String op, Object value) {
            this.attr = attr;
            this.op = op;
            this.value = value;
        }
    }

    static final class Rule {
        final String className;
        final String[] activities;
        final String[] excludeActivities;
        final Condition[] conditions;

        Rule(String className, String[] activities, String[] excludeActivities,
             Condition[] conditions) {
            this.className = className;
            this.activities = activities;
            this.excludeActivities = excludeActivities;
            this.conditions = conditions;
        }
    }

    static SplashRuleEngine load(Context context) {
        try (InputStream in = context.getAssets().open("splash_rules.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            JSONObject root = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            JSONObject appsJson = root.optJSONObject("apps");
            if (appsJson == null) {
                return empty();
            }
            Map<String, List<Rule>> apps = new HashMap<>();
            Iterator<String> keys = appsJson.keys();
            while (keys.hasNext()) {
                String pkg = keys.next();
                JSONObject appJson = appsJson.optJSONObject(pkg);
                if (appJson == null) {
                    continue;
                }
                JSONArray rulesJson = appJson.optJSONArray("rules");
                if (rulesJson == null) {
                    continue;
                }
                List<Rule> rules = new ArrayList<>();
                for (int i = 0; i < rulesJson.length(); i++) {
                    JSONObject ruleJson = rulesJson.optJSONObject(i);
                    if (ruleJson == null) {
                        continue;
                    }
                    Rule rule = parseRule(ruleJson);
                    if (rule != null) {
                        rules.add(rule);
                    }
                }
                if (!rules.isEmpty()) {
                    apps.put(pkg, Collections.unmodifiableList(rules));
                }
            }
            return new SplashRuleEngine(Collections.unmodifiableMap(apps));
        } catch (Exception e) {
            return empty();
        }
    }

    private static SplashRuleEngine empty() {
        return new SplashRuleEngine(Collections.<String, List<Rule>>emptyMap());
    }

    boolean hasRules() {
        return !apps.isEmpty();
    }

    List<Rule> rulesFor(String pkg) {
        List<Rule> rules = apps.get(pkg);
        return rules == null ? Collections.<Rule>emptyList() : rules;
    }

    private static Rule parseRule(JSONObject json) {
        String className = json.isNull("class") ? null : json.optString("class", null);
        String[] activities = parseStringArray(json.optJSONArray("activities"));
        String[] excludeActivities = parseStringArray(json.optJSONArray("excludeActivities"));
        JSONArray conditionsJson = json.optJSONArray("conditions");
        if (conditionsJson == null) {
            return null;
        }
        Condition[] conditions = new Condition[conditionsJson.length()];
        for (int i = 0; i < conditions.length; i++) {
            JSONObject conditionJson = conditionsJson.optJSONObject(i);
            if (conditionJson == null) {
                return null;
            }
            String attr = conditionJson.optString("attr", null);
            String op = conditionJson.optString("op", null);
            Object value = conditionJson.opt("value");
            if (attr == null || op == null || value == null
                    || !(value instanceof String || value instanceof Number
                    || value instanceof Boolean)) {
                return null;
            }
            conditions[i] = new Condition(attr, op, value);
        }
        return new Rule(className, activities, excludeActivities, conditions);
    }

    private static String[] parseStringArray(JSONArray array) {
        if (array == null) {
            return new String[0];
        }
        List<String> values = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            String value = array.optString(i, null);
            if (value != null && !value.isEmpty()) {
                values.add(value);
            }
        }
        return values.toArray(new String[0]);
    }

    static boolean activityAllowed(Rule rule, String activity) {
        String current = activity == null ? "" : activity;
        for (String excluded : rule.excludeActivities) {
            if (matchesActivity(excluded, current)) {
                return false;
            }
        }
        if (rule.activities.length > 0) {
            for (String wanted : rule.activities) {
                if (matchesActivity(wanted, current)) {
                    return true;
                }
            }
            return false;
        }
        return true;
    }

    private static boolean matchesActivity(String wanted, String activity) {
        if (wanted == null || wanted.isEmpty()) {
            return false;
        }
        if (wanted.endsWith(".")) {
            return activity.startsWith(wanted);
        }
        return activity.equals(wanted);
    }

    /** 在 root 的子树里按规则条件找第一个可见节点。 */
    AccessibilityNodeInfo findMatch(AccessibilityNodeInfo root, Rule rule, long deadline) {
        if (root == null || rule == null) {
            return null;
        }
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_NODES) {
            if ((visited & 63) == 0 && SystemClock.uptimeMillis() > deadline) {
                return null;
            }
            AccessibilityNodeInfo node = queue.poll();
            if (node == null) {
                continue;
            }
            visited++;
            try {
                if (node.isVisibleToUser()
                        && (rule.className == null || classMatches(rule.className, node))
                        && conditionsMatch(node, rule.conditions)) {
                    return node;
                }
                int count = node.getChildCount();
                for (int i = 0; i < count; i++) {
                    AccessibilityNodeInfo child = null;
                    try {
                        child = node.getChild(i);
                    } catch (Exception ignored) {
                        // 节点失效
                    }
                    if (child != null) {
                        queue.add(child);
                    }
                }
            } catch (Exception ignored) {
                // 节点失效，继续下一个
            }
        }
        return null;
    }

    private static boolean classMatches(String selector, AccessibilityNodeInfo node) {
        CharSequence cls = node.getClassName();
        if (cls == null) {
            return false;
        }
        String name = cls.toString();
        return name.equals(selector) || name.endsWith("." + selector);
    }

    private static boolean conditionsMatch(AccessibilityNodeInfo node, Condition[] conditions) {
        String fullId = null;
        String shortId = null;
        boolean idLoaded = false;
        String text = null;
        boolean textLoaded = false;
        String desc = null;
        boolean descLoaded = false;
        String className = null;
        boolean classLoaded = false;

        for (Condition condition : conditions) {
            String attr = condition.attr;
            if ("id".equals(attr) || "vid".equals(attr)) {
                if (!idLoaded) {
                    try {
                        fullId = node.getViewIdResourceName();
                    } catch (Exception ignored) {
                        // 节点失效
                    }
                    shortId = shortId(fullId);
                    idLoaded = true;
                }
                if (!(condition.value instanceof String)) {
                    return false;
                }
                String value = (String) condition.value;
                boolean useShort = "vid".equals(attr) && !value.contains(":")
                        && !value.contains("/");
                if (useShort) {
                    if (!compareString(shortId, condition.op, value)) {
                        return false;
                    }
                } else {
                    boolean matched = compareString(fullId, condition.op, value);
                    // 兼容个别规则把短 id 写在 id 属性里的情况（仅正向匹配时）
                    if (!matched && !"!=".equals(condition.op)
                            && !value.contains(":") && !value.contains("/")) {
                        matched = compareString(shortId, condition.op, value);
                    }
                    if (!matched) {
                        return false;
                    }
                }
            } else if ("text".equals(attr) || "desc".equals(attr)) {
                String value = (String) condition.value;
                String actual;
                if ("text".equals(attr)) {
                    if (!textLoaded) {
                        try {
                            CharSequence cs = node.getText();
                            text = cs == null ? null : cs.toString();
                        } catch (Exception ignored) {
                            // 节点失效
                        }
                        textLoaded = true;
                    }
                    actual = text;
                } else {
                    if (!descLoaded) {
                        try {
                            CharSequence cs = node.getContentDescription();
                            desc = cs == null ? null : cs.toString();
                        } catch (Exception ignored) {
                            // 节点失效
                        }
                        descLoaded = true;
                    }
                    actual = desc;
                }
                if (!compareString(actual, condition.op, value)) {
                    return false;
                }
            } else if ("text.length".equals(attr) || "desc.length".equals(attr)) {
                String actual;
                if ("text.length".equals(attr)) {
                    if (!textLoaded) {
                        try {
                            CharSequence cs = node.getText();
                            text = cs == null ? null : cs.toString();
                        } catch (Exception ignored) {
                            // 节点失效
                        }
                        textLoaded = true;
                    }
                    actual = text;
                } else {
                    if (!descLoaded) {
                        try {
                            CharSequence cs = node.getContentDescription();
                            desc = cs == null ? null : cs.toString();
                        } catch (Exception ignored) {
                            // 节点失效
                        }
                        descLoaded = true;
                    }
                    actual = desc;
                }
                if (actual == null || !(condition.value instanceof Number)) {
                    return false;
                }
                if (!compareInt(actual.length(), condition.op,
                        ((Number) condition.value).intValue())) {
                    return false;
                }
            } else if ("childCount".equals(attr)) {
                if (!(condition.value instanceof Number)) {
                    return false;
                }
                int count;
                try {
                    count = node.getChildCount();
                } catch (Exception e) {
                    return false;
                }
                if (!compareInt(count, condition.op,
                        ((Number) condition.value).intValue())) {
                    return false;
                }
            } else if ("name".equals(attr)) {
                if (!(condition.value instanceof String)) {
                    return false;
                }
                if (!classLoaded) {
                    try {
                        CharSequence cs = node.getClassName();
                        className = cs == null ? null : cs.toString();
                    } catch (Exception ignored) {
                        // 节点失效
                    }
                    classLoaded = true;
                }
                if (!compareString(className, condition.op, (String) condition.value)) {
                    return false;
                }
            } else {
                Boolean actual = boolAttribute(node, attr);
                if (actual == null || !(condition.value instanceof Boolean)) {
                    return false;
                }
                boolean expected = (Boolean) condition.value;
                switch (condition.op) {
                    case "=":
                        if (actual != expected) {
                            return false;
                        }
                        break;
                    case "!=":
                        if (actual == expected) {
                            return false;
                        }
                        break;
                    default:
                        return false;
                }
            }
        }
        return true;
    }

    private static Boolean boolAttribute(AccessibilityNodeInfo node, String attr) {
        try {
            switch (attr) {
                case "clickable":
                    return node.isClickable();
                case "visibleToUser":
                    return node.isVisibleToUser();
                case "enabled":
                    return node.isEnabled();
                case "focusable":
                    return node.isFocusable();
                case "checkable":
                    return node.isCheckable();
                case "checked":
                    return node.isChecked();
                case "editable":
                    return node.isEditable();
                case "longClickable":
                    return node.isLongClickable();
                case "selected":
                    return node.isSelected();
                default:
                    return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean compareString(String actual, String op, String expected) {
        if (actual == null) {
            return false;
        }
        switch (op) {
            case "=":
                return actual.equals(expected);
            case "!=":
                return !actual.equals(expected);
            case "^=":
                return actual.startsWith(expected);
            case "$=":
                return actual.endsWith(expected);
            case "*=":
                return actual.contains(expected);
            default:
                return false;
        }
    }

    private static boolean compareInt(int actual, String op, int expected) {
        switch (op) {
            case "=":
                return actual == expected;
            case "!=":
                return actual != expected;
            case "<":
                return actual < expected;
            case "<=":
                return actual <= expected;
            case ">":
                return actual > expected;
            case ">=":
                return actual >= expected;
            default:
                return false;
        }
    }

    private static String shortId(String fullId) {
        if (fullId == null) {
            return null;
        }
        int slash = fullId.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < fullId.length()) {
            return fullId.substring(slash + 1);
        }
        int colon = fullId.lastIndexOf(':');
        if (colon >= 0 && colon + 1 < fullId.length()) {
            return fullId.substring(colon + 1);
        }
        return fullId;
    }
}
