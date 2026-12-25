package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

public class CensusTest {
    private static long count(List<Folk> roll, Role role) {
        return roll.stream().filter(folk -> folk.role() == role).count();
    }

    @Test
    public void sameTownAlwaysGivesTheSameRoll() {
        Town town = SampleTown.town();
        assertEquals(Census.roll(town.id(), town.houses()), Census.roll(town.id(), town.houses()));
        for (int i = 0; i < Census.roll(town.id(), town.houses()).size(); i++) {
            assertEquals("序号就是在名册里的位置", i, Census.roll(town.id(), town.houses()).get(i).index());
        }
    }

    @Test
    public void everyKindOfPlaceHasItsPeople() {
        Town town = SampleTown.town();
        List<Folk> roll = Census.roll(town.id(), town.houses());
        assertEquals("两座牌坊各两名守卫", 4, count(roll, Role.GUARD));
        assertEquals("镖局两张床两位镖师", 2, count(roll, Role.ESCORT));
        assertEquals(1, count(roll, Role.STEWARD));
        assertEquals(1, count(roll, Role.ELDER));
        assertEquals(1, count(roll, Role.GROOM));
        assertEquals("客栈、茶亭各一位伙计", 2, count(roll, Role.WAITER));
        assertEquals("客栈六张床住六位过路人", 6, count(roll, Role.WANDERER) + count(roll, Role.PORTER) + count(roll, Role.IDLER));
        assertTrue("挑担的、闲逛的、带兵器的都有", count(roll, Role.WANDERER) > 0 && count(roll, Role.PORTER) > 0
                && count(roll, Role.IDLER) > 0);
        assertEquals("同类的第二家铺子才由本仓放站柜的", List.of("tavern#2"),
                roll.stream().filter(folk -> folk.role() == Role.KEEPER).map(Folk::home).toList());
    }

    @Test
    public void aHouseholdIsOneToThreeAndNeverMoreThanItsBeds() {
        Town town = SampleTown.town();
        List<Folk> roll = Census.roll(town.id(), town.houses());
        for (House house : town.houses()) {
            if (house.kind().startsWith("home_")) {
                long members = roll.stream().filter(folk -> folk.home().equals(house.id())).count();
                assertTrue(house.id() + " 住了 " + members + " 口", members >= 1 && members <= house.count(House.BED));
            }
        }
        assertEquals("一张床的小屋只住一口", 1, roll.stream().filter(folk -> folk.home().equals("home_small")).count());
    }

    @Test
    public void anotherTownHasOtherPeople() {
        Town town = SampleTown.town();
        List<Folk> here = Census.roll(town.id(), town.houses());
        List<Folk> there = Census.roll("meridian_town:town@5000,70,5000", town.houses());
        assertTrue("换一座镇，同一个位置上的人种子不同", here.getFirst().seed() != there.getFirst().seed());
        assertTrue("换了一任是另一个人", here.getFirst().successor(1).seed() != here.getFirst().seed());
        assertEquals("没换任就是原来那位", here.getFirst(), here.getFirst().successor(0));
    }
}
