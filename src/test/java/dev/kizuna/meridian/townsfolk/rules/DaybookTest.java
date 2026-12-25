package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.townsfolk.rules.Station.Stance;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class DaybookTest {
    private static final Town TOWN = SampleTown.town();
    private static final List<Folk> ROLL = Census.roll(TOWN.id(), TOWN.houses());
    private static final int MIDNIGHT = 18000;

    private static Folk first(Role role) {
        return ROLL.stream().filter(folk -> folk.role() == role).findFirst().orElseThrow();
    }

    private static Folk at(Role role, String home) {
        return ROLL.stream().filter(folk -> folk.role() == role && folk.home().equals(home)).findFirst().orElseThrow();
    }

    @Test
    public void sameMomentSameWishes() {
        for (Folk folk : ROLL) {
            assertEquals(Daybook.wishes(folk, TOWN, 3, 5000), Daybook.wishes(folk, TOWN, 3, 5000));
            assertFalse(folk + " 白天没处可去", Daybook.wishes(folk, TOWN, 3, 5000).isEmpty());
        }
    }

    @Test
    public void atNightPeopleWithBedsSleepInTheirOwnBed() {
        Set<Spot> beds = new HashSet<>();
        for (Folk folk : ROLL) {
            List<Station> wishes = Daybook.wishes(folk, TOWN, 3, MIDNIGHT);
            assertEquals("夜里只有一处", 1, wishes.size());
            Station station = wishes.getFirst();
            if (station.stance() == Stance.SLEEP) {
                assertEquals("睡在自己住的那间屋", folk.home(), station.house());
                assertTrue("两个人睡到了同一张床：" + station.spot(), beds.add(station.spot()));
            }
        }
        assertEquals(Stance.SLEEP, Daybook.wishes(first(Role.RESIDENT), TOWN, 3, MIDNIGHT).getFirst().stance());
        assertEquals(Stance.SLEEP, Daybook.wishes(first(Role.ESCORT), TOWN, 3, MIDNIGHT).getFirst().stance());
        assertEquals(Stance.SLEEP, Daybook.wishes(first(Role.WANDERER), TOWN, 3, MIDNIGHT).getFirst().stance());
    }

    @Test
    public void guardsStandWatchDayAndNight() {
        Folk guard = first(Role.GUARD);
        Station night = Daybook.wishes(guard, TOWN, 3, MIDNIGHT).getFirst();
        assertEquals("post", night.chore());
        assertEquals(TOWN.house(guard.home()).orElseThrow().at(House.GUARD).get(guard.slot()), night.spot());
        Set<String> chores = new HashSet<>();
        for (int tick = 0; tick < Daybook.NIGHT; tick += 300) {
            chores.add(Daybook.wishes(guard, TOWN, 3, tick).getFirst().chore());
        }
        assertEquals("白天站岗，隔一阵巡两步", Set.of("post", "pace"), chores);
    }

    @Test
    public void shopsShutAtNightButTheInnStaysOpen() {
        assertEquals("客栈伙计夜里看店", "night_watch", Daybook.wishes(at(Role.WAITER, "inn"), TOWN, 3, MIDNIGHT).getFirst().chore());
        assertTrue("第二家酒肆没有床，站柜的关门回家", Daybook.wishes(at(Role.KEEPER, "tavern#2"), TOWN, 3, MIDNIGHT).getFirst().gone());
        assertTrue("茶亭伙计回家", Daybook.wishes(at(Role.WAITER, "teahouse"), TOWN, 3, MIDNIGHT).getFirst().gone());
        assertEquals("马夫不占掌柜那张床", TOWN.house("post_stable").orElseThrow().at(House.BED).get(1),
                Daybook.wishes(first(Role.GROOM), TOWN, 3, MIDNIGHT).getFirst().spot());
    }

    @Test
    public void nobodyDoesOnlyOneThingAllDay() {
        for (Folk folk : ROLL) {
            Set<String> chores = new HashSet<>();
            for (long day = 0; day < 3; day++) {
                for (int tick = 0; tick < Daybook.NIGHT; tick += 200) {
                    chores.add(Daybook.wishes(folk, TOWN, day, tick).getFirst().chore());
                }
            }
            assertTrue(folk.role() + " 三天里只做过 " + chores, chores.size() >= 2);
        }
    }

    @Test
    public void aSpellLastsAWhileAndPeopleDoNotAllMoveAtOnce() {
        Folk resident = first(Role.RESIDENT);
        int changes = 0;
        Station last = null;
        for (int tick = 0; tick < Daybook.NIGHT; tick++) {
            Station now = Daybook.wishes(resident, TOWN, 3, tick).getFirst();
            if (last != null && !now.equals(last)) {
                changes++;
            }
            last = now;
        }
        assertTrue("一个白天换了 " + changes + " 回地方", changes <= Daybook.NIGHT / Daybook.SPELL + 1);
        Set<Long> offsets = new HashSet<>();
        for (Folk folk : ROLL) {
            offsets.add(Math.floorMod(folk.seed(), (long) Daybook.SPELL));
        }
        assertTrue("各人换地方的时刻要错开", offsets.size() > ROLL.size() / 2);
    }

    @Test
    public void byDayMostResidentsAreOutWhereTheStreetCanSeeThem() {
        int out = 0;
        int all = 0;
        Set<String> chores = new HashSet<>();
        for (Folk folk : ROLL) {
            if (folk.role() != Role.RESIDENT) {
                continue;
            }
            for (int tick = 0; tick < Daybook.NIGHT; tick += 400) {
                Station head = Daybook.wishes(folk, TOWN, 4, tick).getFirst();
                chores.add(head.chore());
                all++;
                if (Daybook.outdoors(head)) {
                    out++;
                }
            }
        }
        assertTrue("白天住户只有 " + out + "/" + all + " 在外头", out * 5 >= all * 3);
        assertTrue("没人去铺子门口看看：" + chores, chores.contains("browse"));
        assertTrue("没人在自家做活：" + chores, chores.contains("chore"));
        for (Folk folk : ROLL) {
            assertFalse("夜里睡在屋里，不算在外头",
                    folk.role() != Role.GUARD && Daybook.outdoors(Daybook.wishes(folk, TOWN, 4, MIDNIGHT).getFirst()));
        }
    }

    @Test
    public void residentsStayNearHome() {
        Folk resident = at(Role.RESIDENT, "home_small");
        House home = TOWN.house("home_small").orElseThrow();
        for (int tick = 0; tick < Daybook.NIGHT; tick += 100) {
            for (Station station : Daybook.wishes(resident, TOWN, 5, tick)) {
                assertTrue(station.chore() + " 离家太远", station.spot().flat(home.outside())
                        <= (long) (Daybook.STROLL + 16) * (Daybook.STROLL + 16));
            }
        }
        assertNotEquals("过午才去酒肆", "drink", Daybook.wishes(resident, TOWN, 5, 100).getFirst().chore());
    }

    /** 一条东西大街：两座城门对着，街北一排铺面，街上还有一户人家；井在后巷。 */
    private static Town streetTown() {
        List<House> houses = new java.util.ArrayList<>();
        houses.add(SampleTown.house("inn", 30, 20, "counter", 1, "bed", 6, "walk", 2));
        houses.add(SampleTown.house("smithy", 20, 60, "counter", 1, "work", 1, "bed", 1));
        houses.add(SampleTown.house("general", 110, 60, "counter", 1, "bed", 1, "walk", 1));
        houses.add(SampleTown.house("bookshop", 50, 60, "counter", 1, "walk", 2, "bed", 1));
        houses.add(SampleTown.house("board", 80, 58, "board", 1));
        houses.add(SampleTown.house("home_street", 140, 60, "bed", 2, "work", 1));
        houses.add(SampleTown.house("well", 60, 100, "work", 1, "walk", 2));
        houses.add(SampleTown.house("archway", 0, 50, "guard", 2));
        return new Town("meridian_town:town@100,64,50", houses, List.of(new Spot(-4, 64, 50), new Spot(204, 64, 50)));
    }

    @Test
    public void theMainStreetIsTheShopFrontsBetweenTwoFacingGates() {
        Town town = streetTown();
        assertEquals("一条大街", 1, town.streets().size());
        assertEquals("铺面按从这头到那头排；民居、牌坊、后巷的井不算",
                List.of("smithy", "bookshop", "board", "general"), town.streets().getFirst().stream().map(House::id).toList());
        assertTrue("样板镇的城门不对着铺面，没有大街", TOWN.streets().isEmpty());
        for (Folk folk : ROLL) {
            for (int tick = 0; tick < Daybook.NIGHT; tick += 400) {
                assertTrue("没有大街的镇没人逛街",
                        Daybook.wishes(folk, TOWN, 2, tick).stream().noneMatch(station -> station.chore().equals("stroll")));
            }
        }
    }

    @Test
    public void strollersWalkTheStreetShopToShop() {
        Town town = streetTown();
        List<House> street = town.streets().getFirst();
        List<Folk> roll = Census.roll(town.id(), town.houses());
        Folk idler = roll.stream().filter(folk -> folk.role() == Role.IDLER).findFirst().orElseThrow();
        Set<String> visited = new HashSet<>();
        int last = -1;
        int strolling = 0;
        int samples = 0;
        Set<Spot> stood = new HashSet<>();
        for (int tick = 0; tick < Daybook.NIGHT; tick += Daybook.STRIDE / 4) {
            samples++;
            Station head = Daybook.wishes(idler, town, 6, tick).getFirst();
            if (!head.chore().equals("stroll")) {
                last = -1;
                continue;
            }
            strolling++;
            assertTrue("逛街算在外头", Daybook.outdoors(head));
            House shop = town.house(head.house()).orElseThrow();
            int index = street.indexOf(shop);
            assertTrue("逛到的是街上的一处", index >= 0);
            assertTrue("一回只往隔壁那一处走，不跳着走：" + last + " → " + index, last < 0 || Math.abs(index - last) <= 1);
            last = index;
            visited.add(shop.id());
            stood.add(head.spot());
            assertNotEquals("正门口留给办事的人", shop.outside(), head.spot());
            assertTrue("站在门外那一排、离门不超过两格", head.spot().z() == shop.outside().z()
                    && Math.abs(head.spot().x() - shop.outside().x()) <= 2);
        }
        assertTrue("闲逛的白天少说三成时辰在街上：" + strolling + "/" + samples, strolling * 10 >= samples * 3);
        assertEquals("一天下来整条街都走到：" + visited, street.size(), visited.size());
        // 各人偏的那一两格不一样，两个人逛到同一处不叠在一格上。
        Set<Spot> offsets = new HashSet<>();
        House shop = street.getFirst();
        for (Folk folk : roll) {
            for (int tick = 0; tick < Daybook.NIGHT; tick += Daybook.STRIDE) {
                for (Station station : Daybook.wishes(folk, town, 6, tick)) {
                    if (station.chore().equals("stroll") && station.house().equals(shop.id())) {
                        offsets.add(station.spot());
                    }
                }
            }
        }
        assertTrue("逛到同一处的人站的格子不止一种：" + offsets, offsets.size() >= 2);
    }

    @Test
    public void portersChangePlacesOftenerThanOthers() {
        Town town = streetTown();
        List<Folk> roll = Census.roll(town.id(), town.houses());
        Folk porter = roll.stream().filter(folk -> folk.role() == Role.PORTER).findFirst().orElseThrow();
        Set<Long> turns = new HashSet<>();
        Spot before = null;
        int moves = 0;
        for (int tick = 0; tick < Daybook.NIGHT; tick += 20) {
            Spot now = Daybook.wishes(porter, town, 6, tick).getFirst().spot();
            if (before != null && !now.equals(before)) {
                moves++;
                turns.add((long) tick);
            }
            before = now;
        }
        assertTrue("挑担的一个白天换地方不到十回：" + moves, moves >= 10);
    }
}
