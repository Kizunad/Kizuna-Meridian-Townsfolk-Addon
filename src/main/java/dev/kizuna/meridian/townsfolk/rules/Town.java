package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * 日程和名册要看的一座镇：编号、各屋、城门外站人的几格，还有由它们算出来的几条大街。
 *
 * @param streets 大街：两座对着的城门之间那条街上的铺面和街口小件，从一头到另一头排好。逛街的人沿着它走。
 */
public record Town(String id, List<House> houses, List<Spot> gates, List<List<House>> streets) {
    /** 两座城门差不了这么多格就算对着（同一条街的两头）。 */
    static final int ALIGNED = 8;
    /** 门外那格离大街中线这么近的铺面、小件算在这条街上。 */
    static final int STREET_SIDE = 12;

    public Town {
        houses = List.copyOf(houses);
        gates = List.copyOf(gates);
        streets = streets.stream().map(List::copyOf).toList();
    }

    public Town(String id, List<House> houses, List<Spot> gates) {
        this(id, houses, gates, streets(houses, gates));
    }

    public Optional<House> house(String id) {
        return houses.stream().filter(house -> house.id().equals(id)).findFirst();
    }

    /** 离 from 最近的这一类屋，门外那格离得不超过 within 格；没有为空。同样近的取登记在前的。 */
    public Optional<House> nearest(String kind, Spot from, int within) {
        House best = null;
        long bestFlat = (long) within * within;
        for (House house : houses) {
            if (house.kind().equals(kind)) {
                long flat = house.outside().flat(from);
                if (flat <= bestFlat && (best == null || flat < bestFlat)) {
                    best = house;
                    bestFlat = flat;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * 每两座对着的城门之间算一条大街：街上有哪些铺面和街口小件（民居、牌坊不算），按从头一座门到另一座门的先后排。
     * 不到三处的不算街。没有对着的城门就没有大街。
     */
    static List<List<House>> streets(List<House> houses, List<Spot> gates) {
        List<List<House>> streets = new ArrayList<>();
        for (int i = 0; i < gates.size(); i++) {
            for (int j = i + 1; j < gates.size(); j++) {
                Spot a = gates.get(i);
                Spot b = gates.get(j);
                boolean alongX = Math.abs(a.z() - b.z()) <= ALIGNED && Math.abs(a.x() - b.x()) > ALIGNED;
                boolean alongZ = Math.abs(a.x() - b.x()) <= ALIGNED && Math.abs(a.z() - b.z()) > ALIGNED;
                if (!alongX && !alongZ) {
                    continue;
                }
                List<House> along = new ArrayList<>();
                for (House house : houses) {
                    if (house.kind().startsWith("home_") || house.kind().equals("archway")) {
                        continue;
                    }
                    Spot at = house.outside();
                    int across = alongX ? Math.abs(at.z() - (a.z() + b.z()) / 2) : Math.abs(at.x() - (a.x() + b.x()) / 2);
                    int length = alongX ? at.x() : at.z();
                    int from = alongX ? Math.min(a.x(), b.x()) : Math.min(a.z(), b.z());
                    int to = alongX ? Math.max(a.x(), b.x()) : Math.max(a.z(), b.z());
                    if (across <= STREET_SIDE && length >= from && length <= to) {
                        along.add(house);
                    }
                }
                if (along.size() >= 3) {
                    along.sort(Comparator.comparingInt((House house) -> alongX ? house.outside().x() : house.outside().z()));
                    streets.add(along);
                }
            }
        }
        return streets;
    }
}
