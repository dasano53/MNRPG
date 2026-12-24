package kr.jhrpg.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BodyYawTest {
    /** 같은 상황이 이어질 때 몸이 멈추는 방향 */
    private static float settle(float body, float head, double dx, double dz, boolean swinging) {
        for (int i = 0; i < 60; i++) body = BodyYaw.next(body, head, dx, dz, swinging);
        return body;
    }

    @Test
    void standingBodyFollowsOnlyPastFiftyDegrees() {
        assertEquals(0, settle(0, 40, 0, 0, false), 0.01);
        assertEquals(30, settle(0, 80, 0, 0, false), 0.01);
        assertEquals(-170, settle(170, -120, 0, 0, false), 0.01); // 180도 경계를 넘어 가까운 쪽으로
    }

    @Test
    void movingBodyFacesMovement() {
        assertEquals(0, settle(90, 0, 0, 0.2, false), 0.5);       // 앞(남쪽)으로
        assertEquals(0, settle(20, 0, 0, -0.2, false), 0.5);      // 뒷걸음질은 앞을 본 채로
        assertEquals(-45, settle(0, 0, 0.2, 0.2, false), 0.5);    // 대각선
        assertEquals(-50, settle(0, 0, 0.2, 0, false), 0.5);      // 옆걸음은 머리에서 50도까지
    }

    @Test
    void swingingTurnsBodyToHead() {
        assertEquals(45, settle(0, 45, 0, 0, true), 0.01);
    }
}
