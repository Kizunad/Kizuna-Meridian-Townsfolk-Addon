package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.townsfolk.rules.FolkRules.Candidate;
import dev.kizuna.meridian.townsfolk.rules.FolkRules.Vacancy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class FolkRulesTest {
    @Test
    public void nearestPeopleGetBodiesUpToTheCap() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            candidates.add(new Candidate(i, (long) (30 - i) * (30 - i), false, true));
        }
        List<Integer> chosen = FolkRules.choose(candidates, 12, 48, 72);
        assertEquals(12, chosen.size());
        assertEquals("最近的排第一", Integer.valueOf(29), chosen.getFirst());
        assertTrue("远的没轮上", chosen.stream().allMatch(index -> index >= 18));
    }

    @Test
    public void peopleTooFarAwayGetNoBody() {
        List<Integer> chosen = FolkRules.choose(
                List.of(new Candidate(0, 49L * 49, false, true), new Candidate(1, 48L * 48, false, true)), 12, 48, 72);
        assertEquals(List.of(1), chosen);
    }

    @Test
    public void peopleIndoorsGetABodyOnlyWhenThePlayerIsMuchNearer() {
        // 外头 64 格，屋里是它的八分之三：24 格。
        List<Integer> chosen = FolkRules.choose(List.of(new Candidate(0, 25L * 25, false, false),
                new Candidate(1, 24L * 24, false, false), new Candidate(2, 60L * 60, false, true)), 12, 64, 80);
        assertEquals("街上的排在屋里的前头，屋里 25 格的不给", List.of(2, 1), chosen);
        // 已经有身体的：屋里 30 格以内留着，再远就收回。
        chosen = FolkRules.choose(List.of(new Candidate(0, 30L * 30, true, false), new Candidate(1, 31L * 31, true, false),
                new Candidate(2, 79L * 79, true, true)), 12, 64, 80);
        assertEquals(List.of(0, 2), chosen);
    }

    @Test
    public void whenTheCapIsShortPeopleOutdoorsComeBeforePeopleIndoors() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            candidates.add(new Candidate(i, 20L * 20, false, false));
        }
        for (int i = 10; i < 20; i++) {
            candidates.add(new Candidate(i, 50L * 50, false, true));
        }
        candidates.add(new Candidate(20, 5L * 5, false, false));
        List<Integer> chosen = FolkRules.choose(candidates, 12, 64, 80);
        assertEquals(12, chosen.size());
        assertEquals("贴身的那位屋里人排第一", Integer.valueOf(20), chosen.getFirst());
        assertEquals("街上十位都轮上了", 10, chosen.stream().filter(index -> index >= 10 && index < 20).count());
    }

    @Test
    public void someoneRightBesideThePlayerPushesOutTheFarthestBody() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            candidates.add(new Candidate(i, (long) (20 + i) * (20 + i), true, true));
        }
        candidates.add(new Candidate(12, 3L * 3, false, false));
        candidates.add(new Candidate(13, 40L * 40, false, true));
        List<Integer> chosen = FolkRules.choose(candidates, 12, 64, 80);
        assertEquals(12, chosen.size());
        assertTrue("玩家走进屋，屋里的人得在", chosen.contains(12));
        assertFalse("挤掉的是最远的那个", chosen.contains(11));
        assertFalse("不贴身的不挤人", chosen.contains(13));
    }

    @Test
    public void bodiesAlreadyPresentStayUntilFarEvenIfOthersAreNearer() {
        List<Candidate> candidates = new ArrayList<>();
        candidates.add(new Candidate(0, 70L * 70, true, true));
        candidates.add(new Candidate(1, 73L * 73, true, true));
        for (int i = 2; i < 13; i++) {
            candidates.add(new Candidate(i, 20L * 20, false, true));
        }
        for (int i = 13; i < 20; i++) {
            candidates.add(new Candidate(i, 30L * 30, false, true));
        }
        List<Integer> chosen = FolkRules.choose(candidates, 12, 48, 72);
        assertTrue("在场的还没走远，留着", chosen.contains(0));
        assertFalse("走远了的收回", chosen.contains(1));
        assertEquals(12, chosen.size());
        assertTrue("名额满了，不贴身的新人不挤在场的", chosen.stream().noneMatch(index -> index >= 13));
    }

    @Test
    public void peopleTheStreetCanSeeComeBeforePeopleBehindHouses() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            // 隔着一排屋的巷子里，离得近。
            candidates.add(new Candidate(i, (long) (20 + i) * (20 + i), false, true, false));
        }
        for (int i = 12; i < 17; i++) {
            // 同一条街上望得到，离得远些。
            candidates.add(new Candidate(i, 50L * 50, false, true, true));
        }
        candidates.add(new Candidate(17, 10L * 10, false, false, false));
        List<Integer> chosen = FolkRules.choose(candidates, 12, 64, 80);
        assertEquals(12, chosen.size());
        assertEquals("贴身的还是第一个", Integer.valueOf(17), chosen.getFirst());
        assertTrue("望得到的五个都有身体：" + chosen, chosen.containsAll(List.of(12, 13, 14, 15, 16)));
        assertTrue("剩下的名额给巷子里最近的：" + chosen, chosen.containsAll(List.of(0, 1, 2, 3, 4, 5)) && !chosen.contains(6));
    }

    @Test
    public void aFullTownMakesRoomForSomeoneInView() {
        List<Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            candidates.add(new Candidate(i, (long) (30 + i) * (30 + i), true, true, false));
        }
        for (int i = 6; i < 12; i++) {
            candidates.add(new Candidate(i, 60L * 60, true, true, true));
        }
        candidates.add(new Candidate(12, 45L * 45, false, true, true));
        candidates.add(new Candidate(13, 15L * 15, false, true, false));
        List<Integer> chosen = FolkRules.choose(candidates, 12, 64, 80);
        assertEquals(12, chosen.size());
        assertTrue("望得到的新人有了身体", chosen.contains(12));
        assertFalse("挤掉的是望不到的人里最远的那个", chosen.contains(5));
        assertTrue("望得到的在场的人一个不少", chosen.containsAll(List.of(6, 7, 8, 9, 10, 11)));
        assertFalse("望不到的新人不挤人", chosen.contains(13));

        // 在场的都望得到：新人等着，不挤。
        candidates.clear();
        for (int i = 0; i < 12; i++) {
            candidates.add(new Candidate(i, 60L * 60, true, true, true));
        }
        candidates.add(new Candidate(12, 30L * 30, false, true, true));
        chosen = FolkRules.choose(candidates, 12, 64, 80);
        assertFalse(chosen.contains(12));
        assertEquals(12, chosen.size());
    }

    @Test
    public void aSlainPersonIsReplacedAfterSomeDays() {
        Vacancy vacancy = Vacancy.NONE;
        assertTrue(vacancy.present(0));
        Vacancy slain = vacancy.slain(10);
        assertEquals(1, slain.generation());
        assertFalse("当天空着", slain.present(10));
        assertFalse(slain.present(10 + FolkRules.VACANT_DAYS - 1));
        assertTrue("到日子新人到位", slain.present(10 + FolkRules.VACANT_DAYS));
        assertEquals("再死一回是第三任", 2, slain.slain(20).generation());
    }
}
