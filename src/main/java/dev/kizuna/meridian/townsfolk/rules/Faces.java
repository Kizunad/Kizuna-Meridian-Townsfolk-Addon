package dev.kizuna.meridian.townsfolk.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 谁长什么样。同一个人每回到场都是同一张脸（按他自己的种子挑）；身边已经有人长这样时往后挑一张，
 * 同场不撞脸。守卫、镖师、伙计先挑本行的穿戴，本行的都有人穿了才借寻常人的脸。
 */
public final class Faces {
    private Faces() { }

    /**
     * 一张脸。
     *
     * @param id   皮肤的人物 ID
     * @param sex  男、女
     * @param age  少、壮、老
     * @param only 只给这一类人穿（号衣之类）；寻常人的脸为空
     */
    public record Face(String id, String sex, String age, Role only) { }

    /**
     * 镇民仓自己画的群演脸，这里的 id 是贴图名：{@code textures/entity/npc/<名>.png}。
     * 守卫的号衣、镖师的短打、伙计的围裙只给本行穿。
     */
    public static final List<Face> OWN = List.of(
            new Face("folk_guard_b", "男", "壮", Role.GUARD),
            new Face("folk_escort", "男", "壮", Role.ESCORT),
            new Face("folk_waiter_a", "男", "少", Role.WAITER));

    /**
     * @param seed  这个人自己的种子
     * @param taken 身边的人已经穿着的皮肤
     * @return 给他穿哪张；能挑的都有人穿了，就用他本来该穿的那张
     */
    public static String pick(long seed, Role role, List<Face> faces, Collection<String> taken) {
        List<Face> order = new ArrayList<>(turned(faces.stream().filter(face -> face.only() == role).toList(),
                seed >>> 24));
        order.addAll(turned(faces.stream().filter(face -> face.only() == null && fits(face, role)).toList(),
                seed >>> 32));
        if (order.isEmpty()) {
            throw new IllegalStateException("没有 " + role + " 能穿的脸");
        }
        for (Face face : order) {
            if (!taken.contains(face.id())) {
                return face.id();
            }
        }
        return order.get(0).id();
    }

    private static boolean fits(Face face, Role role) {
        return (role.sex() == null || role.sex().equals(face.sex()))
                && (role.age() == null || role.age().equals(face.age()));
    }

    /** 从种子定的那一张起，绕一圈。 */
    private static List<Face> turned(List<Face> faces, long seed) {
        if (faces.isEmpty()) {
            return faces;
        }
        int start = (int) Math.floorMod(seed, (long) faces.size());
        List<Face> out = new ArrayList<>(faces.subList(start, faces.size()));
        out.addAll(faces.subList(0, start));
        return out;
    }
}
