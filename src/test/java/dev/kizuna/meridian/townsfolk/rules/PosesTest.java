package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.townsfolk.rules.Station.Stance;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** 白天在岗位上做活的人都有姿态可摆，不干站着；同一类人的几样活计摆得不一样。 */
public class PosesTest {
    private static final Town TOWN = SampleTown.town();
    private static final List<Folk> ROLL = Census.roll(TOWN.id(), TOWN.houses());
    /** 动画库生物附属公共平和待机池里的五种。 */
    private static final Set<String> POOL = Set.of("hands_behind", "akimbo", "arms_folded", "belt", "sleeves");

    @Test
    public void everyWorkingStationHasAPoseFromTheSharedPool() {
        Map<Role, Map<String, String>> byRole = new HashMap<>();
        for (Folk folk : ROLL) {
            for (long day = 3; day < 6; day++) {
                for (int tick = 0; tick < Daybook.DAY; tick += 200) {
                    for (Station station : Daybook.wishes(folk, TOWN, day, tick)) {
                        var pose = Poses.working(station);
                        if (station.stance() != Stance.WORK) {
                            assertTrue(station + " 不是做活，不该指定姿态", pose.isEmpty());
                            continue;
                        }
                        assertTrue(folk.role().key() + " 做 " + station.chore() + " 时没有姿态可摆", pose.isPresent());
                        assertTrue(pose.get() + " 不在公共平和待机池里", POOL.contains(pose.get()));
                        byRole.computeIfAbsent(folk.role(), ignored -> new HashMap<>()).put(station.chore(), pose.get());
                    }
                }
            }
        }
        assertFalse("样板镇里没有一个做活的人", byRole.isEmpty());
        byRole.forEach((role, poses) -> assertEquals(role.key() + " 的几样活计摆成了一个样：" + poses,
                poses.size(), new HashSet<>(poses.values()).size()));
    }
}
