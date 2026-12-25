package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 单测用的一座小镇：屋和功能点的个数照城镇模板，位置随手摆。 */
final class SampleTown {
    private SampleTown() { }

    static Town town() {
        List<House> houses = new ArrayList<>();
        houses.add(house("inn", 0, 0, "counter", 1, "work", 1, "bed", 6, "walk", 2, "stall", 1));
        houses.add(house("escort", 40, 0, "stage", 1, "walk", 2, "bed", 2, "stall", 2));
        houses.add(house("teahouse", 80, 0, "walk", 2));
        houses.add(house("tavern", 0, 40, "counter", 1, "seat", 4, "walk", 1));
        houses.add(house("tavern#2", 140, 0, "counter", 1, "seat", 4, "walk", 1));
        houses.add(house("bookshop", 40, 40, "counter", 1, "walk", 2, "bed", 1));
        houses.add(house("smithy", 80, 40, "counter", 1, "work", 1, "bed", 1));
        houses.add(house("apothecary", 120, 40, "counter", 1, "work", 1, "bed", 1, "walk", 1));
        houses.add(house("general", 0, 80, "counter", 1, "bed", 1, "walk", 1));
        houses.add(house("pawnshop", 40, 80, "counter", 1, "walk", 1));
        houses.add(house("post_stable", 80, 80, "counter", 1, "stall", 4, "work", 1, "bed", 2, "walk", 1));
        houses.add(house("ancestral", 120, 80, "altar", 1, "stage", 1, "walk", 1, "seat", 2));
        houses.add(house("home_yard", 0, 120, "bed", 3, "work", 1, "walk", 1));
        houses.add(house("home_yard#2", 20, 120, "bed", 3, "work", 1, "walk", 1));
        houses.add(house("home_street", 40, 120, "bed", 2, "work", 1));
        houses.add(house("home_street#2", 60, 120, "bed", 2, "work", 1));
        houses.add(house("home_small", 80, 120, "bed", 1, "work", 1));
        houses.add(house("archway", 96, -8, "guard", 2));
        houses.add(house("archway#2", 96, 200, "guard", 2));
        houses.add(house("well", 60, 60, "work", 1, "walk", 2));
        houses.add(house("teastall", 70, 70, "counter", 1, "seat", 2));
        houses.add(house("board", 90, 60, "board", 1));
        houses.add(house("tether", 100, 60, "stall", 1));
        return new Town("meridian_town:town@96,64,96", houses, List.of(new Spot(-3, 64, 96), new Spot(195, 64, 96)));
    }

    /** 一间屋：正门在 (x, 64, z)，门外是北边一格，功能点从门里往南一格一个排开，每种一排。 */
    static House house(String id, int x, int z, Object... anchors) {
        Map<String, List<Spot>> map = new LinkedHashMap<>();
        for (int i = 0; i < anchors.length; i += 2) {
            List<Spot> spots = new ArrayList<>();
            for (int n = 0; n < (int) anchors[i + 1]; n++) {
                spots.add(new Spot(x + 1 + n * 3, 64, z + 2 + i));
            }
            map.put((String) anchors[i], spots);
        }
        return new House(id, new Spot(x, 64, z), new Spot(x, 64, z - 1), map);
    }
}
