package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 谁有身体、死了以后怎么补人的几条规矩和数。镇民是名册上的记录，玩家到场才落身体，同时在场的有上限。
 */
public final class FolkRules {
    /** 一座镇同时在场的镇民身体上限（掌柜归商人附属另算）。 */
    public static final int CAP = 12;
    /** 玩家走进镇界外这么多格以内，这座镇才开始落身体。 */
    public static final int MARGIN = 48;
    /** 在外头（街上、门口、井边、镇门）的人：此刻该在的那格离最近的玩家不超过这么多格，才给他身体。 */
    public static final int NEAR = 64;
    /** 在外头的身体离所有玩家都超过这么多格就收回成记录。 */
    public static final int FAR = 80;
    /** 贴身：离玩家这么近的人不论屋里屋外都先给身体，名额满了就挤掉最远的那个。 */
    public static final int CLOSE = 12;
    /** 全服每隔这么多刻最多落一个身体。 */
    public static final int SPAWN_GAP = 4;
    /** 人死了，空出的位置过这么多个游戏日补上新人（照掌柜那条，待用户定）。 */
    public static final int VACANT_DAYS = 3;
    /** 换日结算全服每刻最多结这么多条空位。 */
    public static final int SETTLE_PER_TICK = 16;
    /** 一次找路最多看这么多格，再多算走不到。 */
    public static final int ROUTE_BUDGET = 6000;
    /** 路上每隔这么多格一个路点。 */
    public static final int STOP_EVERY = 6;
    /** 走不到的地方过这么多刻再试。 */
    public static final int RETRY = 200;
    /** 打死镇民记的那一笔（先照打死路人那一档，待用户定）。 */
    public static final int SLAIN = -12;

    private FolkRules() { }

    /**
     * 名册上一个位置空没空。
     *
     * @param generation 换过几任，0 是原来那位
     * @param until      空到哪个游戏日（不含），到了那天新人到位
     */
    public record Vacancy(int generation, long until) {
        public static final Vacancy NONE = new Vacancy(0, Long.MIN_VALUE);

        public boolean present(long day) {
            return day >= until;
        }

        /** 这一任死在 day 这天。 */
        public Vacancy slain(long day) {
            return new Vacancy(generation + 1, day + VACANT_DAYS);
        }
    }

    /**
     * 挑人用的一行：名册序号、此刻该在的那格离最近玩家的水平距离平方、现在有没有身体、
     * 人在不在外头（街上、门口、井边、镇门；有身体的还在路上也算在外头）、
     * 那一处和哪名玩家之间有没有方块挡着（没挡着是 inView：同一条街上、一眼望得到；隔着一排屋的不是）。
     */
    public record Candidate(int index, long flat, boolean embodied, boolean outdoors, boolean inView) {
        public Candidate(int index, long flat, boolean embodied, boolean outdoors) {
            this(index, flat, embodied, outdoors, false);
        }

        /** 新来的排第几拨：贴身的、外头望得到的、外头隔着屋的、屋里的。 */
        int tier() {
            return close() ? 0 : !outdoors ? 3 : inView ? 1 : 2;
        }

        /** 屋里的人隔着墙看不见，给身体和留身体的距离都比外头的短。 */
        boolean within(int outdoorsReach) {
            long reach = outdoors ? outdoorsReach : indoors(outdoorsReach);
            return flat <= reach * reach;
        }

        boolean close() {
            return flat <= (long) CLOSE * CLOSE;
        }
    }

    /** 屋里的人用的距离：外头那个数的八分之三（64 格对 24 格，80 格对 30 格）。 */
    public static int indoors(int outdoorsReach) {
        return outdoorsReach * 3 / 8;
    }

    /**
     * 这一轮谁该有身体。名额有限，先紧着玩家看得见的：
     * <ol>
     * <li>已经有身体的，在外头的还在 far 格以内、在屋里的还在 far 的八分之三以内就留着（不来回刷）；
     * <li>剩下的名额先给贴身的（{@link #CLOSE} 格以内，屋里屋外都算），再给外头望得到的，再给外头隔着屋的（都是 near 格以内），
     *     最后给屋里 near 的八分之三以内的，各按近到远；
     * <li>名额满了还有贴身的没轮上（玩家走进了一户人家），就挤掉留着的人里最远的那个，贴身的不挤；
     * <li>名额满了还有外头望得到的没轮上（玩家在大街上，名额却给了隔一排屋的巷子里的人），就挤掉留着的人里望不到的、最远的那个；
     *     留着的都望得到就不挤。
     * </ol>
     * 返回的顺序：留下的在前（照原顺序），新来的照上面的先后。
     */
    public static List<Integer> choose(List<Candidate> candidates, int cap, int near, int far) {
        List<Candidate> kept = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate.embodied() && candidate.within(far) && kept.size() < cap) {
                kept.add(candidate);
            }
        }
        List<Candidate> fresh = new ArrayList<>(candidates.stream()
                .filter(candidate -> !candidate.embodied() && candidate.within(near)).toList());
        fresh.sort(Comparator.comparingInt(Candidate::tier)
                .thenComparingLong(Candidate::flat).thenComparingInt(Candidate::index));
        List<Candidate> added = new ArrayList<>();
        for (Candidate candidate : fresh) {
            if (kept.size() + added.size() < cap) {
                added.add(candidate);
            } else if (candidate.close()) {
                Candidate farthest = kept.stream().filter(other -> !other.close())
                        .max(Comparator.comparingLong(Candidate::flat).thenComparingInt(Candidate::index)).orElse(null);
                if (farthest == null) {
                    break;
                }
                kept.remove(farthest);
                added.add(candidate);
            } else if (candidate.tier() == 1) {
                Candidate hidden = kept.stream().filter(other -> !other.close() && !other.inView())
                        .max(Comparator.comparingLong(Candidate::flat).thenComparingInt(Candidate::index)).orElse(null);
                if (hidden == null) {
                    break;
                }
                kept.remove(hidden);
                added.add(candidate);
            } else {
                break;
            }
        }
        List<Integer> chosen = new ArrayList<>();
        kept.forEach(candidate -> chosen.add(candidate.index()));
        added.forEach(candidate -> chosen.add(candidate.index()));
        return chosen;
    }
}
