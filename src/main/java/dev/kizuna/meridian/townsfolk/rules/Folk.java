package dev.kizuna.meridian.townsfolk.rules;

/**
 * 名册上的一个人。名册由镇的屋子算出来，不逐人存档；存档只记谁死了、换到第几任。
 *
 * @param index 在本镇名册里的序号，镇的屋子不变它就不变
 * @param home  住在（或守在）哪间屋，屋的登记名
 * @param slot  他在这间屋里排第几：第几张床、第几个岗、第几个摊位；没有床的人夜里不在镇上露面
 * @param seed  这个人的种子：长相、今天去哪都从它来
 */
public record Folk(int index, Role role, String home, int slot, long seed) {
    /** 换了一任以后是另一个人：别的长相、别的习惯。 */
    public Folk successor(int generation) {
        return generation == 0 ? this : new Folk(index, role, home, slot, Census.mix(seed, 0x9E3779B97F4A7C15L * generation));
    }
}
