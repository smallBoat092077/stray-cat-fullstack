package com.straycat.util;

import com.straycat.entity.Region;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 地址反推区域编码。样例按真实国标码与层级构造（直辖市无市级行，区的父级直接是省级）。
 */
class RegionMatcherTest {

    private static Region region(String code, String name, String parent, int level) {
        Region r = new Region();
        r.setCode(code);
        r.setName(name);
        r.setParentCode(parent);
        r.setLevel(level);
        return r;
    }

    private static List<Region> regions() {
        return new ArrayList<>(Arrays.asList(
                region("110000", "北京市", null, 1),
                region("110105", "朝阳区", "110000", 3),
                region("310000", "上海市", null, 1),
                region("310104", "徐汇区", "310000", 3),
                region("420000", "湖北省", null, 1),
                region("420100", "武汉市", "420000", 2),
                region("420115", "江夏区", "420100", 3),
                region("220000", "吉林省", null, 1),
                region("220100", "长春市", "220000", 2),
                region("220104", "朝阳区", "220100", 3)
        ));
    }

    @Test
    void 全称地址能解析出三级编码() {
        RegionMatcher.Codes c = RegionMatcher.match("湖北省武汉市江夏区光谷宜盛花园(湖新路西)", regions());
        assertNotNull(c);
        assertEquals("420000", c.provinceCode);
        assertEquals("420100", c.cityCode);
        assertEquals("420115", c.districtCode);
    }

    @Test
    void 只有简称也能命中() {
        RegionMatcher.Codes c = RegionMatcher.match("武汉江夏区光谷宜盛花园", regions());
        assertNotNull(c);
        assertEquals("420100", c.cityCode);
        assertEquals("420115", c.districtCode);
    }

    @Test
    void 直辖市省市同码() {
        RegionMatcher.Codes c = RegionMatcher.match("上海市徐汇区某小区", regions());
        assertNotNull(c);
        assertEquals("310000", c.provinceCode);
        assertEquals("310000", c.cityCode);
        assertEquals("310104", c.districtCode);
    }

    @Test
    void 区县重名且无上级佐证时不做猜测() {
        // 北京与长春都有朝阳区，只给区名无法判断
        RegionMatcher.Codes c = RegionMatcher.match("朝阳区某小区", regions());
        assertNull(c);
    }

    @Test
    void 有市级佐证时能消除重名歧义() {
        RegionMatcher.Codes c = RegionMatcher.match("吉林省长春市朝阳区某小区", regions());
        assertNotNull(c);
        assertEquals("220100", c.cityCode);
        assertEquals("220104", c.districtCode);

        RegionMatcher.Codes bj = RegionMatcher.match("北京市朝阳区某小区", regions());
        assertNotNull(bj);
        assertEquals("110105", bj.districtCode);
    }

    @Test
    void 只提到省时给出省级() {
        RegionMatcher.Codes c = RegionMatcher.match("湖北省内某地", regions());
        assertNotNull(c);
        assertEquals("420000", c.provinceCode);
        assertEquals("420000", c.cityCode);
        assertNull(c.districtCode);
    }

    @Test
    void 无匹配或空字典返回空() {
        assertNull(RegionMatcher.match("某某路 88 号", regions()));
        assertNull(RegionMatcher.match("湖北省武汉市江夏区", new ArrayList<>()));
        assertNull(RegionMatcher.match(null, regions()));
        assertNull(RegionMatcher.match("   ", regions()));
    }
}
