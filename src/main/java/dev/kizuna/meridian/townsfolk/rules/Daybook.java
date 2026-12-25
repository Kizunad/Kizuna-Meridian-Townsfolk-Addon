package dev.kizuna.meridian.townsfolk.rules;

import dev.kizuna.meridian.townsfolk.rules.Station.Stance;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 各人一天的日程：时辰、这个人的种子、第几天，算出他此刻想去的几处（按先后，前一处被人占了就去后一处）。
 * 纯函数，没有随机：同一个人同一刻每次算出同一份。白天每 {@link #SPELL} 刻换一处，各人错开；入夜回床，没有床的不露面。
 */
public final class Daybook {
    public static final int DAY = 24000;
    /** 入夜：从这一刻起回床。 */
    public static final int NIGHT = 13000;
    /** 白天在一处待多久。 */
    public static final int SPELL = 1200;
    /** 去井边、茶摊、酒肆、看榜，最远肯走这么多格。 */
    static final int STROLL = 72;
    /** 串门只去这么近的邻居。 */
    static final int NEIGHBOUR = 40;
    /** 逛街的人每隔这么多刻往街上的下一处走：走过去十来格，在铺面前站一站，再往下走。 */
    public static final int STRIDE = 200;
    /** 挑担的换地方勤：一处只待这么久。 */
    static final int ERRAND = 400;
    /** 过午才进酒肆。 */
    static final int NOON = 6000;
    /** 住户上街会去门口看看的几类铺子；各人按种子挑其中两类。 */
    private static final List<String> BROWSED = List.of("general", "apothecary", "smithy", "bookshop", "pawnshop");
    /** 人在外头、街上看得见的那些事；别的都在屋里院里。挑谁落身体时外头的优先。 */
    private static final java.util.Set<String> OUTDOORS = java.util.Set.of("post", "pace", "gate", "hawk", "doorstep", "well",
            "draw_water", "tea", "read_board", "visit", "browse", "rest_load", "deliver", "lookout", "watch_drill", "stroll");

    private Daybook() { }

    public static boolean night(int tick) {
        return Math.floorMod(tick, DAY) >= NIGHT;
    }

    /** 这一处是不是在外头（街上、门口、井边、茶摊、镇门），玩家走在街上看得见。 */
    public static boolean outdoors(Station station) {
        return OUTDOORS.contains(station.chore());
    }

    /**
     * 这个人此刻想去的几处，至少一处；头一处是他最想去的。夜里只有一处（床，或不露面）。
     *
     * @param tick 当天的第几刻，0 是日出
     */
    public static List<Station> wishes(Folk folk, Town town, long day, int tick) {
        Optional<House> found = town.house(folk.home());
        if (found.isEmpty()) {
            return List.of(Station.GONE);
        }
        House home = found.get();
        int now = Math.floorMod(tick, DAY);
        if (night(now)) {
            return List.of(atNight(folk, home));
        }
        List<Station> day0 = byDay(folk, town, home, now);
        Station fallback = new Station(home.outside(), home.id(), Stance.STAND, "doorstep");
        if (day0.isEmpty()) {
            return List.of(fallback);
        }
        // 各人换地方的时刻错开，免得整条街同一刻一起动身。
        int length = folk.role() == Role.PORTER ? ERRAND : SPELL;
        long spell = (now + Math.floorMod(folk.seed(), (long) length)) / length;
        int first = (int) Math.floorMod(Census.mix(folk.seed(), day * 64 + spell), (long) day0.size());
        List<Station> wishes = new ArrayList<>(day0.size() + 1);
        for (int i = 0; i < day0.size(); i++) {
            wishes.add(day0.get((first + i) % day0.size()));
        }
        if (!wishes.contains(fallback)) {
            wishes.add(fallback);
        }
        return wishes;
    }

    private static Station atNight(Folk folk, House home) {
        List<Spot> beds = home.at(House.BED);
        return switch (folk.role()) {
            // 守卫日夜在岗。
            case GUARD -> post(folk, home);
            // 看祠的守夜，客栈伙计夜里看店；茶亭伙计、镖局管事关门回家。
            case ELDER -> home.count(House.SEAT) > 0
                    ? new Station(pick(home.at(House.SEAT), folk.slot() + 1), home.id(), Stance.SIT, "vigil") : Station.GONE;
            case WAITER -> home.kind().equals("inn") && home.count(House.WALK) > 0
                    ? new Station(home.at(House.WALK).getFirst(), home.id(), Stance.STAND, "night_watch") : Station.GONE;
            case STEWARD -> Station.GONE;
            // 客栈夜里不关门，掌柜守着柜；别的铺子关门，铺里有床的睡铺里，没有的回家。
            case KEEPER -> home.kind().equals("inn") ? counter(home)
                    : beds.isEmpty() ? Station.GONE : new Station(beds.getFirst(), home.id(), Stance.SLEEP, "sleep");
            // 马夫睡驿站靠后的那张床，前面那张是掌柜的。
            case GROOM -> beds.isEmpty() ? Station.GONE
                    : new Station(beds.get(Math.min(beds.size() - 1, 1 + folk.slot())), home.id(), Stance.SLEEP, "sleep");
            default -> beds.isEmpty() ? Station.GONE
                    : new Station(pick(beds, folk.slot()), home.id(), Stance.SLEEP, "sleep");
        };
    }

    private static List<Station> byDay(Folk folk, Town town, House home, int now) {
        List<Station> list = new ArrayList<>();
        Spot door = home.outside();
        int turn = (int) Math.floorMod(folk.seed() >>> 8, 1024L);
        switch (folk.role()) {
            case GUARD -> {
                list.add(post(folk, home));
                list.add(post(folk, home));
                pace(folk, home).ifPresent(list::add);
            }
            case ESCORT -> {
                each(list, home, House.STAGE, Stance.WORK, "drill");
                each(list, home, House.WALK, Stance.STAND, "yard");
            }
            case STEWARD -> {
                each(list, home, House.WALK, Stance.STAND, "yard");
                list.add(new Station(door, home.id(), Stance.STAND, "gate"));
            }
            case ELDER -> {
                each(list, home, House.ALTAR, Stance.WORK, "incense");
                each(list, home, House.WALK, Stance.STAND, "yard");
                one(list, home, House.SEAT, turn, Stance.SIT, "rest");
                each(list, home, House.STAGE, Stance.WORK, "sweep");
            }
            case GROOM -> {
                each(list, home, House.STALL, Stance.WORK, "tend_horse");
                each(list, home, House.WORK, Stance.WORK, "fodder");
                each(list, home, House.WALK, Stance.STAND, "yard");
            }
            case WAITER -> {
                each(list, home, House.WORK, Stance.WORK, "wipe");
                each(list, home, House.WALK, Stance.WORK, "serve");
                if (!home.kind().equals("inn")) {
                    list.add(new Station(door, home.id(), Stance.STAND, "hawk"));
                }
            }
            case KEEPER -> {
                // 多半守在柜后，偶尔到铺里走一圈。
                list.add(counter(home));
                list.add(counter(home));
                list.add(counter(home));
                each(list, home, House.WALK, Stance.WORK, "tidy");
                list.add(new Station(door, home.id(), Stance.STAND, "hawk"));
            }
            case RESIDENT -> {
                // 家里的事各挑一处（一家几口按各自的种子错开），其余的去处都在外头：白天街上要见得着人。
                one(list, home, House.WORK, turn, Stance.WORK, "chore");
                one(list, home, House.WALK, turn >>> 3, Stance.STAND, "yard");
                list.add(new Station(door, home.id(), Stance.STAND, "doorstep"));
                String first = BROWSED.get(turn % BROWSED.size());
                String second = BROWSED.get((turn / BROWSED.size()) % BROWSED.size());
                for (String shop : first.equals(second) ? List.of(first) : List.of(first, second)) {
                    town.nearest(shop, door, STROLL)
                            .ifPresent(to -> list.add(new Station(to.outside(), to.id(), Stance.STAND, "browse")));
                }
                town.nearest("well", door, STROLL).ifPresent(well -> {
                    one(list, well, House.WALK, turn, Stance.STAND, "well");
                    each(list, well, House.WORK, Stance.WORK, "draw_water");
                });
                town.nearest("teastall", door, STROLL)
                        .ifPresent(stall -> one(list, stall, House.SEAT, turn, Stance.SIT, "tea"));
                if (now >= NOON) {
                    town.nearest("tavern", door, STROLL)
                            .ifPresent(tavern -> one(list, tavern, House.SEAT, turn, Stance.SIT, "drink"));
                }
                town.nearest("board", door, STROLL)
                        .ifPresent(board -> list.add(new Station(board.outside(), board.id(), Stance.STAND, "read_board")));
                neighbour(town, home).ifPresent(other ->
                        list.add(new Station(other.outside(), other.id(), Stance.STAND, "visit")));
                // 上街走走：三成上下的时辰在大街上。
                stroll(list, folk, town, now, 4);
            }
            case PORTER -> {
                for (int i = 0; i < town.gates().size(); i++) {
                    list.add(new Station(town.gates().get(i), "", Stance.STAND, "rest_load"));
                }
                for (String shop : List.of("general", "smithy", "tavern", "post_stable", "inn")) {
                    town.nearest(shop, door, Integer.MAX_VALUE / 2)
                            .ifPresent(to -> list.add(new Station(to.outside(), to.id(), Stance.STAND, "deliver")));
                }
                stroll(list, folk, town, now, 2);
            }
            case IDLER -> {
                town.nearest("board", door, Integer.MAX_VALUE / 2)
                        .ifPresent(board -> list.add(new Station(board.outside(), board.id(), Stance.STAND, "read_board")));
                town.nearest("teastall", door, Integer.MAX_VALUE / 2)
                        .ifPresent(stall -> one(list, stall, House.SEAT, turn, Stance.SIT, "tea"));
                town.nearest("tavern", door, Integer.MAX_VALUE / 2)
                        .ifPresent(tavern -> one(list, tavern, House.SEAT, turn, Stance.SIT, "drink"));
                town.nearest("well", door, Integer.MAX_VALUE / 2)
                        .ifPresent(well -> one(list, well, House.WALK, turn, Stance.STAND, "well"));
                town.nearest("ancestral", door, Integer.MAX_VALUE / 2)
                        .ifPresent(hall -> one(list, hall, House.WALK, turn, Stance.STAND, "pray"));
                town.nearest("teahouse", door, Integer.MAX_VALUE / 2)
                        .ifPresent(tea -> one(list, tea, House.WALK, turn + 1, Stance.STAND, "tea_house"));
                // 闲逛的一半时辰在街上走。
                stroll(list, folk, town, now, 6);
            }
            case WANDERER -> {
                town.nearest("tavern", door, Integer.MAX_VALUE / 2)
                        .ifPresent(tavern -> one(list, tavern, House.SEAT, turn, Stance.SIT, "drink"));
                one(list, home, House.WALK, turn, Stance.STAND, "inn_hall");
                town.nearest("escort", door, Integer.MAX_VALUE / 2)
                        .ifPresent(escort -> list.add(new Station(escort.outside(), escort.id(), Stance.STAND, "watch_drill")));
                town.nearest("board", door, Integer.MAX_VALUE / 2)
                        .ifPresent(board -> list.add(new Station(board.outside(), board.id(), Stance.STAND, "read_board")));
                if (!town.gates().isEmpty()) {
                    list.add(new Station(pick(town.gates(), turn), "", Stance.STAND, "lookout"));
                }
                stroll(list, folk, town, now, 3);
            }
        }
        return list;
    }

    /**
     * 逛街：沿一条大街一处一处往下走，走到头折回来；每 {@link #STRIDE} 刻换下一处，各人起步的时刻、起步的地方错开。
     * 站的是那一处门外偏一两格的地方（各人偏的不一样），正门口留给来办事的人。镇上没有大街就不逛。
     *
     * @param copies 往日程里放几份：份数越多，他一天里逛街的时辰越多
     */
    private static void stroll(List<Station> list, Folk folk, Town town, int now, int copies) {
        List<List<House>> streets = town.streets();
        if (streets.isEmpty()) {
            return;
        }
        // 哪条街按街上有几处来分：处数多的街逛的人多。
        int total = streets.stream().mapToInt(List::size).sum();
        int ticket = (int) Math.floorMod(folk.seed() >>> 20, (long) total);
        List<House> street = streets.getFirst();
        for (List<House> each : streets) {
            if (ticket < each.size()) {
                street = each;
                break;
            }
            ticket -= each.size();
        }
        int round = 2 * street.size() - 2;
        long step = (now + Math.floorMod(folk.seed() >>> 4, (long) STRIDE)) / STRIDE + Math.floorMod(folk.seed() >>> 12, (long) round);
        int leg = (int) Math.floorMod(step, (long) round);
        House at = street.get(leg < street.size() ? leg : round - leg);
        // 门外那格顺着墙偏开：偏哪边、偏一格还是两格按人定。
        int dx = at.outside().x() - at.entrance().x();
        int dz = at.outside().z() - at.entrance().z();
        int shift = (int) Math.floorMod(folk.seed() >>> 16, 4L);
        int side = (shift < 2 ? 1 : -1) * (1 + shift % 2);
        Station station = new Station(at.outside().offset(-dz * side, 0, dx * side), at.id(), Stance.STAND, "stroll");
        for (int i = 0; i < copies; i++) {
            list.add(station);
        }
    }

    private static Station counter(House home) {
        List<Spot> counters = home.at(House.COUNTER);
        return new Station(counters.isEmpty() ? home.outside() : counters.getFirst(), home.id(), Stance.STAND, "counter");
    }

    /** 守卫自己的岗：牌坊下左右各一个。 */
    private static Station post(Folk folk, House home) {
        List<Spot> posts = home.at(House.GUARD);
        Spot spot = posts.isEmpty() ? home.outside() : pick(posts, folk.slot());
        return new Station(spot, home.id(), Stance.STAND, "post");
    }

    /** 巡两步：从自己的岗朝另一个岗走两格。只有一个岗的不巡。 */
    private static Optional<Station> pace(Folk folk, House home) {
        List<Spot> posts = home.at(House.GUARD);
        if (posts.size() < 2) {
            return Optional.empty();
        }
        Spot own = pick(posts, folk.slot());
        Spot other = pick(posts, folk.slot() + 1);
        int dx = Integer.signum(other.x() - own.x());
        int dz = Integer.signum(other.z() - own.z());
        return Optional.of(new Station(own.offset(dx * 2, 0, dz * 2), home.id(), Stance.STAND, "pace"));
    }

    private static Optional<House> neighbour(Town town, House home) {
        House best = null;
        long bestFlat = (long) NEIGHBOUR * NEIGHBOUR;
        for (House house : town.houses()) {
            if (house != home && house.kind().startsWith("home_")) {
                long flat = house.outside().flat(home.outside());
                if (flat <= bestFlat && (best == null || flat < bestFlat)) {
                    best = house;
                    bestFlat = flat;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    private static void each(List<Station> list, House house, String anchor, Stance stance, String chore) {
        for (Spot spot : house.at(anchor)) {
            list.add(new Station(spot, house.id(), stance, chore));
        }
    }

    private static void one(List<Station> list, House house, String anchor, int turn, Stance stance, String chore) {
        List<Spot> spots = house.at(anchor);
        if (!spots.isEmpty()) {
            list.add(new Station(pick(spots, turn), house.id(), stance, chore));
        }
    }

    private static Spot pick(List<Spot> spots, int turn) {
        return spots.get(Math.floorMod(turn, spots.size()));
    }
}
