package kr.jhrpg.core;

/**
 * 플레이어 몸통이 향하는 방향. 서버는 이 값을 제대로 갖고 있지 않아서(플레이어 이동은 클라이언트가 정한다)
 * 화면에 그려지는 몸과 맞도록 클라이언트의 계산(LivingEntity.tick, tickHeadTurn)을 그대로 따른다. 매 틱 한 번 부른다.
 */
public final class BodyYaw {
    private static final float MAX_HEAD_TURN = 50;

    private BodyYaw() {}

    /** body: 직전 몸 방향, head: 지금 보는 방향, dx/dz: 이번 틱에 움직인 거리, swinging: 팔을 휘두르는 중인지 (각도는 도) */
    public static float next(float body, float head, double dx, double dz, boolean swinging) {
        float target = body;
        if (dx * dx + dz * dz > 0.0025) {
            float move = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90;
            float off = Math.abs(wrap(head) - move);
            target = off > 95 && off < 265 ? move - 180 : move; // 뒷걸음질
        }
        if (swinging) target = head;
        body += wrap(target - body) * 0.3f;
        float turn = wrap(head - body);
        if (Math.abs(turn) > MAX_HEAD_TURN) body += turn - Math.signum(turn) * MAX_HEAD_TURN;
        return wrap(body);
    }

    static float wrap(float deg) {
        deg %= 360;
        return deg >= 180 ? deg - 360 : deg < -180 ? deg + 360 : deg;
    }
}
