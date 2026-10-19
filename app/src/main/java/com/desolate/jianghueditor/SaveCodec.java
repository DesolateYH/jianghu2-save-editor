package com.desolate.jianghueditor;

import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Iterator;

public final class SaveCodec {
    public static final String[] NAMES = {
        "气血","真气","当前血量","当前真气","元气","根骨","力道","内力","体魄","精神",
        "身法","专注","福气","容貌","口才","商道","胆识","修养","坚韧","豪爽",
        "外攻","内攻","外防","内防","诛心","御心","要害","化解","阴","阳","刚","柔","毒",
        "轻功值","刀法","剑术","搏击","枪棍","暗器","奇术","医道","毒技","道学","佛学",
        "儒学","兵道","墨学","诡辞","魔学","农学","炼丹","炼器","巧手","缝纫","酿酒",
        "烹饪","辨矿","农识","琴艺","棋艺","书法","画道","酒量","垂钓","打猎","种植",
        "威望","道德","铜钱","修为","感悟","正邪","等级（含义未确认）","悟性","命中","闪避",
        "会心","反击","连击","追击","连斩","血量恢复比","真气恢复比","精力","最大精力",
        "技能威力","外攻技能威力","内功技能威力","轻功","轻功值最大值","加速",
        "不夜京贡献值","轻功回复量","精力恢复量","捕快"
    };
    public record Span(int start, int end) {}

    private static int ws(String s, int i) {
        while (i < s.length() && (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == '\uFEFF')) i++;
        return i;
    }
    private static int stringEnd(String s, int i) {
        if (s.charAt(i) != '"') throw new IllegalArgumentException("Expected JSON string");
        for (int j = i + 1; j < s.length(); j++) {
            if (s.charAt(j) == '\\') j++;
            else if (s.charAt(j) == '"') return j + 1;
        }
        throw new IllegalArgumentException("Unterminated JSON string");
    }
    private static int valueEnd(String s, int i) {
        i = ws(s, i);
        char first = s.charAt(i);
        if (first == '"') return stringEnd(s, i);
        if (first == '{' || first == '[') {
            int depth = 0;
            for (int j = i; j < s.length(); j++) {
                char c = s.charAt(j);
                if (c == '"') j = stringEnd(s, j) - 1;
                else if (c == '{' || c == '[') depth++;
                else if (c == '}' || c == ']') {
                    if (--depth == 0) return j + 1;
                }
            }
            throw new IllegalArgumentException("Unterminated JSON container");
        }
        int j = i;
        while (j < s.length() && ",}] \r\n\t".indexOf(s.charAt(j)) < 0) j++;
        return j;
    }
    public static Span property(String s, int objectStart, String wanted) throws Exception {
        int i = ws(s, objectStart);
        if (s.charAt(i++) != '{') throw new IllegalArgumentException("Expected JSON object");
        Span found = null;
        while ((i = ws(s, i)) < s.length() && s.charAt(i) != '}') {
            int keyEnd = stringEnd(s, i);
            String key = new JSONObject("{\"k\":" + s.substring(i, keyEnd) + "}").getString("k");
            i = ws(s, keyEnd);
            if (s.charAt(i++) != ':') throw new IllegalArgumentException("Expected colon");
            int start = ws(s, i);
            int end = valueEnd(s, start);
            if (key.equals(wanted)) {
                if (found != null) throw new IllegalArgumentException("Duplicate property: " + wanted);
                found = new Span(start, end);
            }
            i = ws(s, end);
            if (s.charAt(i) == '}') break;
            if (s.charAt(i++) != ',') throw new IllegalArgumentException("Expected comma");
        }
        if (found == null) throw new IllegalArgumentException("Missing property: " + wanted);
        return found;
    }
    private static String stringAt(String text, Span span) throws Exception {
        return new JSONObject("{\"v\":" + text.substring(span.start, span.end) + "}").getString("v");
    }
    public static Span attributeSpan(String text) throws Exception {
        Span entities = property(text, 0, "playerentity");
        Span player = property(text, entities.start, "1");
        return property(text, player.start, "m_valueBase");
    }
    public static JSONObject attributes(String text) throws Exception {
        return new JSONObject(stringAt(text, attributeSpan(text)));
    }
    public static String meta(String text, String key) {
        try {
            Span p = property(text, 0, key);
            return stringAt(text, p);
        } catch (Exception ignored) { return ""; }
    }
    public static String patch(String text, JSONObject changes) throws Exception {
        Span span = attributeSpan(text);
        String inner = stringAt(text, span);
        JSONObject before = new JSONObject(inner);
        Iterator<String> keys = changes.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            int id = Integer.parseInt(key);
            if (!key.equals(Integer.toString(id)) || id < 0 || id >= NAMES.length || id == 72)
                throw new IllegalArgumentException("Unknown or locked attribute: " + key);
            if (!before.has(key) || !(before.get(key) instanceof Number))
                throw new IllegalArgumentException("Attribute absent or nonnumeric: " + key);
            Object value = changes.get(key);
            if (!(value instanceof Number)) throw new IllegalArgumentException("Numeric value required");
            double number = ((Number) value).doubleValue();
            if (!Double.isFinite(number) || number < 0 || number > 1_000_000_000)
                throw new IllegalArgumentException("Value outside 0..1000000000");
            Span valueSpan = property(inner, 0, key);
            inner = inner.substring(0, valueSpan.start) + JSONObject.numberToString((Number)value)
                + inner.substring(valueSpan.end);
        }
        JSONObject after = new JSONObject(inner);
        for (Iterator<String> it = before.keys(); it.hasNext();) {
            String key = it.next();
            Number expected = (Number)(changes.has(key) ? changes.get(key) : before.get(key));
            if (Double.compare(expected.doubleValue(), after.getDouble(key)) != 0)
                throw new IllegalStateException("Attribute verification failed");
        }
        String encoded = JSONObject.quote(inner);
        String result = text.substring(0, span.start) + encoded + text.substring(span.end);
        if (!attributes(result).toString().equals(after.toString()))
            throw new IllegalStateException("Nested JSON verification failed");
        return result;
    }
    public static String hash(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder result = new StringBuilder();
        for (byte b : digest) result.append(String.format("%02x", b & 255));
        return result.toString();
    }
}
