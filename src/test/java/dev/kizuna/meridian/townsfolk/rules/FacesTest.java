package dev.kizuna.meridian.townsfolk.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class FacesTest {
    private static final List<Faces.Face> FACES = List.of(
            new Faces.Face("guard_a", "男", "壮", Role.GUARD),
            new Faces.Face("guard_b", "男", "壮", Role.GUARD),
            new Faces.Face("waiter_a", "男", "少", Role.WAITER),
            new Faces.Face("waiter_b", "男", "少", Role.WAITER),
            new Faces.Face("hunter", "男", "壮", null),
            new Faces.Face("woodcutter", "男", "壮", null),
            new Faces.Face("scholar", "男", "少", null),
            new Faces.Face("maiden", "女", "少", null),
            new Faces.Face("old_woman", "女", "老", null));
    private static final Set<String> LIVERY = Set.of("guard_a", "guard_b", "waiter_a", "waiter_b");

    @Test
    public void theSamePersonKeepsTheSameFace() {
        for (long seed = 0; seed < 200; seed++) {
            long own = seed * 0x9E3779B97F4A7C15L;
            assertEquals(Faces.pick(own, Role.RESIDENT, FACES, Set.of()), Faces.pick(own, Role.RESIDENT, FACES, Set.of()));
        }
    }

    @Test
    public void twoGuardsAtOneGateDoNotLookAlike() {
        for (long seed = 0; seed < 200; seed++) {
            long first = seed * 0x9E3779B97F4A7C15L;
            long second = (seed + 7) * 0xC2B2AE3D27D4EB4FL;
            String one = Faces.pick(first, Role.GUARD, FACES, Set.of());
            String two = Faces.pick(second, Role.GUARD, FACES, Set.of(one));
            assertTrue("守卫先穿号衣：" + one, one.startsWith("guard_"));
            assertTrue("第二名守卫也穿号衣：" + two, two.startsWith("guard_"));
            assertNotEquals(one, two);
        }
    }

    @Test
    public void aThirdGuardBorrowsAnOrdinaryFaceOfHisBuild() {
        String third = Faces.pick(12345L << 24, Role.GUARD, FACES, Set.of("guard_a", "guard_b"));
        assertTrue("号衣都有人穿了，借一张壮年男子的脸：" + third, Set.of("hunter", "woodcutter").contains(third));
    }

    @Test
    public void ordinaryPeopleNeverWearLivery() {
        var seen = new HashSet<String>();
        for (long seed = 0; seed < 500; seed++) {
            String face = Faces.pick(seed * 0x9E3779B97F4A7C15L, Role.RESIDENT, FACES, Set.of());
            assertTrue("住户穿了号衣：" + face, !LIVERY.contains(face));
            seen.add(face);
        }
        assertEquals("寻常人的五张脸都有人长", 5, seen.size());
    }

    @Test
    public void waitersAreYoungMenAndDiffer() {
        String one = Faces.pick(3L << 24, Role.WAITER, FACES, Set.of());
        String two = Faces.pick(3L << 24, Role.WAITER, FACES, Set.of(one));
        String three = Faces.pick(3L << 24, Role.WAITER, FACES, Set.of(one, two));
        assertTrue(one.startsWith("waiter_") && two.startsWith("waiter_"));
        assertNotEquals(one, two);
        assertEquals("伙计的都有人穿了，借少年男子的脸", "scholar", three);
    }

    @Test
    public void whenEveryFaceIsTakenHeWearsHisOwn() {
        Set<String> all = Set.of("guard_a", "guard_b", "hunter", "woodcutter");
        String own = Faces.pick(99L << 24, Role.GUARD, FACES, Set.of());
        assertEquals(own, Faces.pick(99L << 24, Role.GUARD, FACES, all));
    }

    @Test
    public void ownFacesAreShippedAndEveryLiveryHasItsTrade() throws java.io.IOException {
        var names = new HashSet<String>();
        for (Faces.Face face : Faces.OWN) {
            assertTrue("群演脸重名：" + face.id(), names.add(face.id()));
            try (var png = FacesTest.class.getResourceAsStream(
                    "/assets/meridian_townsfolk/textures/entity/npc/" + face.id() + ".png")) {
                assertTrue("缺贴图 " + face.id() + ".png", png != null);
                byte[] head = png.readNBytes(24);
                // PNG 头后面紧跟宽高：玩家皮肤是 64×64。
                assertEquals(face.id() + " 的宽", 64, ((head[18] & 0xFF) << 8) | (head[19] & 0xFF));
                assertEquals(face.id() + " 的高", 64, ((head[22] & 0xFF) << 8) | (head[23] & 0xFF));
            }
            if (face.only() != null) {
                // 号衣的男女老少要和那一行对得上，不然本行的人永远轮不到它。
                assertEquals(face.id() + " 的男女", face.only().sex(), face.sex());
                assertEquals(face.id() + " 的年纪", face.only().age(), face.age());
                assertEquals("本行的人该先穿本行的", face.id(), Faces.pick(0, face.only(), List.of(face), Set.of()));
            }
        }
    }
}
