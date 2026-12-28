package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.List;

/** 보스가 싸우는 자리. 던전의 한 판(Dungeons.Run)과 들판의 제단(FieldBosses.Fight) */
interface Arena {
    /** 보스 이름 아래에 띄울 곳의 이름 */
    String name();

    /** 모르는 사람끼리 함께 싸우는 곳. 보스가 아무나 노린다 */
    boolean raid();

    /** 바닥 위 한가운데 */
    Location center();

    double radius();

    /** 지금 싸우고 있는 사람 */
    List<Player> online();

    void notice(Component text, double seconds);

    /** 보스가 물을 옛이야기. 없으면 null */
    default Tale tale() { return null; }

    LivingEntity spawnMob(DungeonConfig.MobDef def, Location at);

    default Player nearest(Location from) {
        Player best = null;
        double bestD = Double.MAX_VALUE;
        for (var p : online()) {
            if (p.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR || !p.getWorld().equals(from.getWorld())) continue;
            double d = p.getLocation().distanceSquared(from);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }
}
