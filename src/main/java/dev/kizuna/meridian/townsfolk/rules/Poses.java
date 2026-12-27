package dev.kizuna.meridian.townsfolk.rules;

import java.util.Map;
import java.util.Optional;

/**
 * 站着做活的人摆哪种平和站姿。姿态名是动画库生物附属公共平和待机池里的五种（背手、叉腰、抱臂、扶腰带、拢袖），
 * 谁都能用的日常动作。各样活计的专用剪辑到货以前先这样摆着，到了按 {@link Station#chore()} 换掉。
 *
 * <p>同一类人的几样活计摆得不一样，不同类的人也错开：镖师练功间歇叉腰；看祠人上香拢袖、扫地背手；
 * 马夫照看牲口扶腰带、备草料叉腰；伙计擦桌扶腰带、跑堂背手；站柜的拾掇铺面拢袖；住户做活抱臂、井边打水叉腰。
 */
public final class Poses {
    private static final Map<String, String> WORKING = Map.of(
            "drill", "akimbo",
            "incense", "sleeves",
            "sweep", "hands_behind",
            "tend_horse", "belt",
            "fodder", "akimbo",
            "wipe", "belt",
            "serve", "hands_behind",
            "tidy", "sleeves",
            "chore", "arms_folded",
            "draw_water", "akimbo");

    private Poses() { }

    /** 在这一处站着做活时摆的姿态名；不是做活的（站岗、闲站、坐、睡）为空，照各人自己平常的样子。 */
    public static Optional<String> working(Station station) {
        return station.stance() == Station.Stance.WORK ? Optional.ofNullable(WORKING.get(station.chore())) : Optional.empty();
    }
}
