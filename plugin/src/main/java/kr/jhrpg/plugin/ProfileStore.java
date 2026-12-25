package kr.jhrpg.plugin;

import kr.jhrpg.core.PlayerProfile;
import kr.jhrpg.core.Stat;
import kr.jhrpg.core.WeaponType;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.EnumMap;
import java.util.UUID;
import java.util.stream.Collectors;

/** SQLite 저장소. 메인 스레드에서 부르지 말 것 (비동기로 호출). */
public final class ProfileStore implements AutoCloseable {
    private final Connection conn;

    public ProfileStore(File file) throws SQLException {
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (var st = conn.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS profiles (
                      uuid TEXT PRIMARY KEY,
                      level INTEGER NOT NULL,
                      exp INTEGER NOT NULL,
                      combat_points INTEGER NOT NULL,
                      life_points INTEGER NOT NULL,
                      stats TEXT NOT NULL)""");
            // 이전 버전 DB에 새 칼럼 추가
            var cols = new java.util.HashSet<String>();
            var rs = st.executeQuery("PRAGMA table_info(profiles)");
            while (rs.next()) cols.add(rs.getString("name"));
            if (!cols.contains("gold")) st.execute("ALTER TABLE profiles ADD COLUMN gold INTEGER NOT NULL DEFAULT 0");
            if (!cols.contains("skills")) st.execute("ALTER TABLE profiles ADD COLUMN skills TEXT NOT NULL DEFAULT ''");
            if (!cols.contains("mastery")) st.execute("ALTER TABLE profiles ADD COLUMN mastery TEXT NOT NULL DEFAULT ''");
            if (!cols.contains("loadouts")) st.execute("ALTER TABLE profiles ADD COLUMN loadouts TEXT NOT NULL DEFAULT ''");
        }
    }

    public synchronized PlayerProfile load(UUID id) throws SQLException {
        var p = new PlayerProfile(id);
        try (var ps = conn.prepareStatement("SELECT * FROM profiles WHERE uuid=?")) {
            ps.setString(1, id.toString());
            var rs = ps.executeQuery();
            if (rs.next()) {
                var stats = new EnumMap<Stat, Integer>(Stat.class);
                for (var part : rs.getString("stats").split(",")) {
                    if (part.isBlank()) continue;
                    var kv = part.split("=");
                    stats.put(Stat.valueOf(kv[0]), Integer.parseInt(kv[1]));
                }
                p.restore(rs.getInt("level"), rs.getLong("exp"),
                        rs.getInt("combat_points"), rs.getInt("life_points"), stats);
                p.restoreGold(rs.getLong("gold"));
                for (var part : rs.getString("mastery").split(",")) {
                    if (part.isBlank()) continue;
                    var kv = part.split("=");
                    p.addMastery(WeaponType.valueOf(kv[0]), Long.parseLong(kv[1]));
                }
                p.skills().restore(rs.getString("skills"), rs.getString("loadouts"));
            }
        }
        return p;
    }

    public synchronized void save(PlayerProfile p) throws SQLException {
        try (var ps = conn.prepareStatement("""
                INSERT INTO profiles(uuid, level, exp, combat_points, life_points, stats, gold, skills, loadouts, mastery) VALUES(?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(uuid) DO UPDATE SET level=excluded.level, exp=excluded.exp,
                  combat_points=excluded.combat_points, life_points=excluded.life_points, stats=excluded.stats, gold=excluded.gold,
                  skills=excluded.skills, loadouts=excluded.loadouts, mastery=excluded.mastery""")) {
            ps.setString(1, p.id.toString());
            ps.setInt(2, p.level());
            ps.setLong(3, p.exp());
            ps.setInt(4, p.combatPoints());
            ps.setInt(5, p.lifePoints());
            ps.setString(6, p.stats().entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(",")));
            ps.setLong(7, p.gold());
            ps.setString(8, p.skills().encodeLearned());
            ps.setString(9, p.skills().encodeLoadouts());
            ps.setString(10, p.mastery().entrySet().stream()
                    .map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining(",")));
            ps.executeUpdate();
        }
    }

    @Override
    public synchronized void close() throws SQLException {
        conn.close();
    }
}
