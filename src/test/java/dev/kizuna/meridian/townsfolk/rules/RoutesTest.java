package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.Test;

public class RoutesTest {
    /** 一片平地（y=64 站人），walls 里的格站不住。 */
    private static Routes.Ground flat(Set<Spot> walls) {
        return (x, y, z) -> y == 64 && Math.abs(x) <= 40 && Math.abs(z) <= 40 && !walls.contains(new Spot(x, y, z));
    }

    private static void assertWalkable(List<Spot> path, Routes.Ground ground) {
        for (int i = 0; i < path.size(); i++) {
            Spot at = path.get(i);
            assertTrue("路上有站不住的格 " + at, ground.stand(at.x(), at.y(), at.z()));
            if (i > 0) {
                Spot before = path.get(i - 1);
                assertEquals("一步只走一格", 1, Math.abs(at.x() - before.x()) + Math.abs(at.z() - before.z()));
                assertTrue("一步最多上下一格", Math.abs(at.y() - before.y()) <= 1);
            }
        }
    }

    @Test
    public void walksStraightAcrossOpenGround() {
        Routes.Ground ground = flat(Set.of());
        List<Spot> path = Routes.find(ground, new Spot(0, 64, 0), new Spot(10, 64, 4), 2000).orElseThrow();
        assertEquals("平地上走最短的路", 15, path.size());
        assertWalkable(path, ground);
    }

    @Test
    public void goesRoundAWallThroughItsGap() {
        Set<Spot> walls = new HashSet<>();
        for (int z = -40; z <= 40; z++) {
            if (z != 12) {
                walls.add(new Spot(5, 64, z));
            }
        }
        Routes.Ground ground = flat(walls);
        List<Spot> path = Routes.find(ground, new Spot(0, 64, 0), new Spot(10, 64, 0), 6000).orElseThrow();
        assertWalkable(path, ground);
        assertTrue("要从墙上的口子过", path.contains(new Spot(5, 64, 12)));
    }

    @Test
    public void climbsStairsOneStepAtATime() {
        // 往东每走一格高一格，共五级，上面是二楼平台。
        Routes.Ground ground = (x, y, z) -> z == 0 && (x <= 0 && y == 64 || x > 0 && x <= 5 && y == 64 + x || x > 5 && y == 69);
        List<Spot> path = Routes.find(ground, new Spot(-2, 64, 0), new Spot(8, 69, 0), 2000).orElseThrow();
        assertWalkable(path, ground);
        assertEquals(new Spot(8, 69, 0), path.getLast());
    }

    @Test
    public void givesUpWhenWalledInOrTooFar() {
        Set<Spot> walls = new HashSet<>();
        for (int z = -40; z <= 40; z++) {
            walls.add(new Spot(5, 64, z));
        }
        assertEquals("墙封死了走不到", Optional.empty(), Routes.find(flat(walls), new Spot(0, 64, 0), new Spot(10, 64, 0), 20000));
        assertEquals("看的格数用完了就算走不到", Optional.empty(),
                Routes.find(flat(Set.of()), new Spot(-40, 64, -40), new Spot(40, 64, 40), 30));
        assertEquals("终点站不住", Optional.empty(), Routes.find(flat(Set.of()), new Spot(0, 64, 0), new Spot(3, 70, 0), 2000));
    }

    @Test
    public void stopsKeepBothEndsAndAreNeverFarApart() {
        Set<Spot> walls = new HashSet<>();
        for (int z = -40; z <= 40; z++) {
            if (z != 12) {
                walls.add(new Spot(5, 64, z));
            }
        }
        List<Spot> path = Routes.find(flat(walls), new Spot(0, 64, 0), new Spot(10, 64, 0), 6000).orElseThrow();
        List<Spot> stops = Routes.stops(path, 6);
        assertEquals(path.getFirst(), stops.getFirst());
        assertEquals(path.getLast(), stops.getLast());
        assertFalse("路点少于两个", stops.size() < 2);
        for (int i = 1; i < stops.size(); i++) {
            assertTrue("相邻路点隔得太远", path.indexOf(stops.get(i)) - path.indexOf(stops.get(i - 1)) <= 6);
        }
        assertEquals("原地不动也给两个路点", 2, Routes.stops(List.of(new Spot(1, 64, 1)), 6).size());
    }
}
