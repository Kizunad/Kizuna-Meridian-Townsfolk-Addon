package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;

/**
 * 镇里从一格走到另一格的路：一格一格地找（横竖四向，一步最多上下一格），不靠街巷怎么排，镇的布局怎么改都能用。
 * 找出来的路每隔几格取一个路点，交给生人那边沿路走（它在相邻路点之间自己寻路、开门）。
 */
public final class Routes {
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[] RISES = {0, 1, -1};

    private Routes() { }

    /** 哪些格站得住人：脚下有东西托着，脚和头两格是空的（木门算空的）。 */
    @FunctionalInterface
    public interface Ground {
        boolean stand(int x, int y, int z);
    }

    /**
     * 从 from 到 to 的路，含两头。找过的格数超过 budget 还没到就算走不到（为空）；两头有一头站不住也为空。
     */
    public static Optional<List<Spot>> find(Ground ground, Spot from, Spot to, int budget) {
        if (!ground.stand(from.x(), from.y(), from.z()) || !ground.stand(to.x(), to.y(), to.z())) {
            return Optional.empty();
        }
        if (from.equals(to)) {
            return Optional.of(List.of(from));
        }
        Map<Spot, Spot> cameFrom = new HashMap<>();
        Map<Spot, Integer> cost = new HashMap<>();
        // 按「已走步数 + 还剩的直线步数」排；同分的先看离终点近的，路更直。
        PriorityQueue<Step> open = new PriorityQueue<>((a, b) -> a.score != b.score ? Integer.compare(a.score, b.score)
                : Integer.compare(a.left, b.left));
        cost.put(from, 0);
        open.add(new Step(from, from.steps(to), from.steps(to)));
        int seen = 0;
        while (!open.isEmpty() && seen < budget) {
            Step step = open.poll();
            Spot at = step.at;
            int walked = cost.get(at);
            if (step.score > walked + at.steps(to)) {
                continue;
            }
            if (at.equals(to)) {
                List<Spot> path = new ArrayList<>();
                for (Spot back = to; back != null; back = cameFrom.get(back)) {
                    path.add(back);
                }
                Collections.reverse(path);
                return Optional.of(path);
            }
            seen++;
            for (int[] side : SIDES) {
                for (int rise : RISES) {
                    Spot next = at.offset(side[0], rise, side[1]);
                    if (!ground.stand(next.x(), next.y(), next.z())) {
                        continue;
                    }
                    int total = walked + 1;
                    Integer known = cost.get(next);
                    if (known == null || total < known) {
                        cost.put(next, total);
                        cameFrom.put(next, at);
                        int left = next.steps(to);
                        open.add(new Step(next, total + left, left));
                    }
                    // 同一侧能平走就不再看上下：上下两格同时站得住的只有楼梯口，平走那格已经接得上。
                    break;
                }
            }
        }
        return Optional.empty();
    }

    /** 路上每隔 every 格取一个路点，拐弯、上下的地方也取，头尾一定在。至少两个（原地不动的也给两个一样的）。 */
    public static List<Spot> stops(List<Spot> path, int every) {
        List<Spot> stops = new ArrayList<>();
        if (path.isEmpty()) {
            return stops;
        }
        stops.add(path.getFirst());
        int since = 0;
        for (int i = 1; i + 1 < path.size(); i++) {
            since++;
            Spot before = path.get(i - 1);
            Spot at = path.get(i);
            Spot after = path.get(i + 1);
            boolean turns = at.x() - before.x() != after.x() - at.x() || at.z() - before.z() != after.z() - at.z();
            boolean climbs = at.y() != before.y() || at.y() != after.y();
            // 贴着拐角连着拐的（走斜线）不必每格都取，隔两格以上的拐弯才取。
            if (since >= every || (turns || climbs) && since >= 3) {
                stops.add(at);
                since = 0;
            }
        }
        stops.add(path.getLast());
        return stops;
    }

    private record Step(Spot at, int score, int left) { }
}
