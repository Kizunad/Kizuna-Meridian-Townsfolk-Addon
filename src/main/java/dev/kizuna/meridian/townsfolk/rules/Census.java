package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.List;

/**
 * 镇的名册：由镇编号和屋子（类名、功能点个数）算出住着谁。纯函数，同一座镇每次算出同一份。
 * 掌柜不在这里，归商人附属。
 */
public final class Census {
    /** 客栈里常住的过路人：挑担的、闲逛的、带兵器的，按这个顺序各占一张床，床不够就少几位。 */
    private static final Role[] LODGERS = {Role.WANDERER, Role.PORTER, Role.IDLER, Role.WANDERER, Role.IDLER, Role.PORTER};

    /**
     * 铺子的掌柜归商人附属：一座镇每类铺子只登记一位，坐在同类里的第一家。镇里同类开了第二家的（杂货铺、酒肆），
     * 那一家由本仓放一位站柜的，能搭话、不做买卖。
     */
    private static final java.util.Set<String> SHOPS = java.util.Set.of("general", "tavern");

    private Census() { }

    public static List<Folk> roll(String town, List<House> houses) {
        List<Folk> folks = new ArrayList<>();
        long base = hash(town);
        for (House house : houses) {
            if (SHOPS.contains(house.kind()) && !house.id().equals(house.kind()) && house.count(House.COUNTER) > 0) {
                add(folks, base, Role.KEEPER, house, 1);
            }
            switch (house.kind()) {
                case "archway" -> add(folks, base, Role.GUARD, house, house.count(House.GUARD));
                case "escort" -> {
                    add(folks, base, Role.ESCORT, house, Math.max(1, house.count(House.BED)));
                    add(folks, base, Role.STEWARD, house, 1);
                }
                case "ancestral" -> add(folks, base, Role.ELDER, house, 1);
                case "post_stable" -> add(folks, base, Role.GROOM, house, 1);
                case "teahouse" -> add(folks, base, Role.WAITER, house, 1);
                case "inn" -> {
                    add(folks, base, Role.WAITER, house, 1);
                    int beds = Math.min(house.count(House.BED), LODGERS.length);
                    for (int bed = 0; bed < beds; bed++) {
                        folks.add(new Folk(folks.size(), LODGERS[bed], house.id(), bed, mix(base, folks.size())));
                    }
                }
                case "home_yard", "home_street", "home_small" -> {
                    int beds = house.count(House.BED);
                    if (beds > 0) {
                        // 一户一到三口，不超过床数；哪户几口由屋名定。
                        int members = 1 + (int) Math.floorMod(mix(base, hash(house.id())), (long) beds);
                        add(folks, base, Role.RESIDENT, house, members);
                    }
                }
                default -> { }
            }
        }
        return List.copyOf(folks);
    }

    private static void add(List<Folk> folks, long base, Role role, House house, int count) {
        for (int slot = 0; slot < count; slot++) {
            folks.add(new Folk(folks.size(), role, house.id(), slot, mix(base, folks.size())));
        }
    }

    /** 字符串的 64 位散列，各版本 Java 一致。 */
    public static long hash(String text) {
        long value = 0xCBF29CE484222325L;
        for (int i = 0; i < text.length(); i++) {
            value = (value ^ text.charAt(i)) * 0x100000001B3L;
        }
        return mix(value, 0);
    }

    /** 两个数搅成一个：整数运算，没有随机。 */
    public static long mix(long a, long b) {
        long value = a + 0x9E3779B97F4A7C15L + b * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
