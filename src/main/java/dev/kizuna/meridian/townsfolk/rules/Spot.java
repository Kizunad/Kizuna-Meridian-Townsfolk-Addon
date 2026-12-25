package dev.kizuna.meridian.townsfolk.rules;

/** 世界里的一格，脚踩的那一格。规则包自己的坐标，不碰原版类，单测直接造。 */
public record Spot(int x, int y, int z) {
    public Spot offset(int dx, int dy, int dz) {
        return new Spot(x + dx, y + dy, z + dz);
    }

    /** 水平距离的平方。 */
    public long flat(Spot other) {
        long dx = x - other.x;
        long dz = z - other.z;
        return dx * dx + dz * dz;
    }

    /** 走格子的步数（横竖加高低）。 */
    public int steps(Spot other) {
        return Math.abs(x - other.x) + Math.abs(y - other.y) + Math.abs(z - other.z);
    }
}
