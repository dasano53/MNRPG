package kr.jhrpg.core;

/** 평지 월드의 땅 배치. 20x20 땅 16개가 8칸 길을 사이에 두고 4x4 로 놓인다. */
public final class LandGrid {
    public static final int CELL = 20, ROAD = 8, PITCH = CELL + ROAD;
    /** 한 줄의 땅 수. 월드 한가운데를 중심으로 놓는다 */
    public static final int SIDE = 4, COUNT = SIDE * SIDE;
    /** 바깥 길까지 넣은 땅 구역: 두 좌표 모두 MIN 이상 MAX 미만 */
    public static final int MIN = -SIDE / 2 * PITCH - ROAD, MAX = SIDE / 2 * PITCH;

    private LandGrid() {}

    /** 좌표가 놓인 땅 번호. 길이거나 바깥이면 -1 */
    public static int cellAt(int x, int z) {
        if (x < MIN || z < MIN || x >= MAX || z >= MAX) return -1;
        int cx = Math.floorDiv(x, PITCH) + SIDE / 2, cz = Math.floorDiv(z, PITCH) + SIDE / 2;
        return Math.floorMod(x, PITCH) >= CELL || Math.floorMod(z, PITCH) >= CELL ? -1 : cz * SIDE + cx;
    }

    /** 땅의 북서쪽 끝 */
    public static int originX(int cell) { return (cell % SIDE - SIDE / 2) * PITCH; }

    public static int originZ(int cell) { return (cell / SIDE - SIDE / 2) * PITCH; }
}
