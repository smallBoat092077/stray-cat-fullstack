package com.straycat.util;

import com.straycat.entity.Region;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 从地址文本反推省/市/区编码（纯函数，不查库）。
 *
 * <p>为什么需要它：小程序 {@code wx.chooseLocation} 只返回 name/address/经纬度，不返回行政区码，
 * 发布页过去直接把编码置空，导致订单落库后 {@code province_code/city_code/district_code} 为 NULL，
 * 「可接单」按城市/区域筛选永远查不到这单。这里用地址里的行政区名称反推编码，作为兜底。
 *
 * <p>匹配优先级：区县 &gt; 市 &gt; 省。区县名重名时（如「朝阳区」北京/长春），
 * 用上级市名、省名是否同时出现在文本中加分；仍并列则视为歧义，放弃猜测只保留能确定的层级。
 */
public final class RegionMatcher {

    private RegionMatcher() {
    }

    /** 匹配结果，任意字段可能为 null（表示该级未确定） */
    public static final class Codes {
        public final String provinceCode;
        public final String cityCode;
        public final String districtCode;

        public Codes(String provinceCode, String cityCode, String districtCode) {
            this.provinceCode = provinceCode;
            this.cityCode = cityCode;
            this.districtCode = districtCode;
        }

        public boolean isEmpty() {
            return provinceCode == null && cityCode == null && districtCode == null;
        }

        @Override
        public String toString() {
            return provinceCode + "/" + cityCode + "/" + districtCode;
        }
    }

    /**
     * @param text    地址文本，如「湖北省武汉市江夏区光谷宜盛花园」
     * @param regions 全量行政区字典
     * @return 匹配结果；文本为空或无任何匹配时返回 null
     */
    public static Codes match(String text, List<Region> regions) {
        if (text == null || regions == null || regions.isEmpty()) {
            return null;
        }
        String t = compact(text);
        if (t.length() < 2) {
            return null;
        }

        Map<String, Region> byCode = new HashMap<>();
        List<Region> provinces = new ArrayList<>();
        List<Region> cities = new ArrayList<>();
        List<Region> districts = new ArrayList<>();
        for (Region r : regions) {
            if (r == null || r.getCode() == null) {
                continue;
            }
            byCode.put(r.getCode(), r);
            int level = r.getLevel() == null ? 0 : r.getLevel();
            if (level == 1) {
                provinces.add(r);
            } else if (level == 2) {
                cities.add(r);
            } else if (level == 3) {
                districts.add(r);
            }
        }

        // 1) 区县：命中区名后，看上级市/省是否也在文本里，用于消歧
        Codes best = null;
        int bestScore = 0;
        boolean tie = false;
        for (Region d : districts) {
            if (!hit(t, d.getName())) {
                continue;
            }
            int score = 10;
            String provinceCode = null;
            String cityCode = null;
            Region parent = d.getParentCode() == null ? null : byCode.get(d.getParentCode());
            if (parent != null) {
                if (parent.getLevel() != null && parent.getLevel() == 1) {
                    // 直辖市：区直接挂在省级下，省市同码
                    provinceCode = parent.getCode();
                    cityCode = parent.getCode();
                    if (hit(t, parent.getName())) {
                        score += 5;
                    }
                } else {
                    cityCode = parent.getCode();
                    if (hit(t, parent.getName())) {
                        score += 5;
                    }
                    Region grand = parent.getParentCode() == null ? null : byCode.get(parent.getParentCode());
                    if (grand != null) {
                        provinceCode = grand.getCode();
                        if (hit(t, grand.getName())) {
                            score += 3;
                        }
                    }
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = new Codes(provinceCode, cityCode, d.getCode());
                tie = false;
            } else if (score == bestScore) {
                tie = true;
            }
        }
        if (best != null && !tie) {
            return best;
        }

        // 2) 市级：区县没定下来时退一级，市名唯一才采用
        best = null;
        bestScore = 0;
        tie = false;
        for (Region c : cities) {
            if (!hit(t, c.getName())) {
                continue;
            }
            int score = 5;
            String provinceCode = null;
            Region parent = c.getParentCode() == null ? null : byCode.get(c.getParentCode());
            if (parent != null) {
                provinceCode = parent.getCode();
                if (hit(t, parent.getName())) {
                    score += 3;
                }
            }
            if (score > bestScore) {
                bestScore = score;
                best = new Codes(provinceCode, c.getCode(), null);
                tie = false;
            } else if (score == bestScore) {
                tie = true;
            }
        }
        if (best != null && !tie) {
            return best;
        }

        // 3) 省级：省名唯一即可确定；此时市与省同码，保证「全省」筛选能命中
        Region onlyProvince = null;
        for (Region p : provinces) {
            if (hit(t, p.getName())) {
                if (onlyProvince != null) {
                    return null; // 文本同时提到两个省，无法判断
                }
                onlyProvince = p;
            }
        }
        if (onlyProvince != null) {
            return new Codes(onlyProvince.getCode(), onlyProvince.getCode(), null);
        }
        return null;
    }

    /** 名称命中：全称优先，同时兼容去掉省/市/自治区等后缀的简称（「湖北」「武汉」） */
    private static boolean hit(String text, String name) {
        if (name == null || name.length() < 2) {
            return false;
        }
        if (text.contains(name)) {
            return true;
        }
        String shortName = shortName(name);
        return shortName != null && shortName.length() >= 2 && !shortName.equals(name) && text.contains(shortName);
    }

    static String shortName(String name) {
        if (name == null) {
            return null;
        }
        String s = name
                .replace("特别行政区", "")
                .replace("自治区", "")
                .replace("壮族", "")
                .replace("回族", "")
                .replace("维吾尔", "")
                .replace("省", "")
                .replace("市", "");
        return s.length() >= 2 ? s : name;
    }

    /** 去掉空白与全角空格，避免「湖北省 武汉市」这类文本匹配失败 */
    private static String compact(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u3000') {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
