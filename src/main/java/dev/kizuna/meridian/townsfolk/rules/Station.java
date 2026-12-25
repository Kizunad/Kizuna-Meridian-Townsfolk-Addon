package dev.kizuna.meridian.townsfolk.rules;

/**
 * 一个人此刻该在的地方和该做的事。
 *
 * @param spot  哪一格：站着的是脚下那格，坐着的是凳子那格，睡着的是床那格；不露面的为空
 * @param house 这一格属于哪间屋（登记名）；城门口是空串
 * @param chore 在做什么，小写下划线：测试认它，以后各人的活计剪辑也按它接
 */
public record Station(Spot spot, String house, Stance stance, String chore) {
    /** 不在镇上露面：回家关了门、出镇去了。 */
    public static final Station GONE = new Station(null, "", Stance.GONE, "gone");

    public enum Stance {
        /** 站着。 */
        STAND,
        /** 站着做活。 */
        WORK,
        /** 坐在凳子上。 */
        SIT,
        /** 睡在床上。 */
        SLEEP,
        /** 不露面，没有身体。 */
        GONE
    }

    public boolean gone() {
        return stance == Stance.GONE;
    }
}
