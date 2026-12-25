package dev.kizuna.meridian.townsfolk.rules;

import java.util.List;
import java.util.Map;

/**
 * 镇里的一间屋（或一件街道小件）：登记名、正门、门外一格、各功能点。和野外房屋登记的是同一份，换成规则包自己的坐标。
 *
 * @param id      本镇里的名字：同类第一座就是类名，后面的带编号，如 {@code home_yard#2}
 * @param anchors 功能点名 → 各格，按模板里的顺序
 */
public record House(String id, Spot entrance, Spot outside, Map<String, List<Spot>> anchors) {
    public static final String BED = "bed";
    public static final String WORK = "work";
    public static final String WALK = "walk";
    public static final String SEAT = "seat";
    public static final String GUARD = "guard";
    public static final String STAGE = "stage";
    public static final String STALL = "stall";
    public static final String ALTAR = "altar";
    public static final String BOARD = "board";
    public static final String COUNTER = "counter";

    public House {
        anchors = Map.copyOf(anchors);
    }

    /** 类名：登记名截掉 {@code #} 以后的编号。 */
    public String kind() {
        int split = id.indexOf('#');
        return split < 0 ? id : id.substring(0, split);
    }

    public List<Spot> at(String anchor) {
        return anchors.getOrDefault(anchor, List.of());
    }

    public int count(String anchor) {
        return at(anchor).size();
    }
}
