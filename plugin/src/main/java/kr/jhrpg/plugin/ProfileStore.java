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

/** SQLite 저장소. 메인 스레드에서 부르지 말 것 (비동기로 호출). 장터(Bazaar)와 선물함(Gifts)의 거래만은 드물고 순서가 중요해 메인 스레드에서 부른다. */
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
            st.execute("""
                    CREATE TABLE IF NOT EXISTS ranking (
                      uuid TEXT PRIMARY KEY, name TEXT NOT NULL, career TEXT NOT NULL, career_level INTEGER NOT NULL, codex INTEGER NOT NULL)""");
            cols.clear();
            var ranks = st.executeQuery("PRAGMA table_info(ranking)");
            while (ranks.next()) cols.add(ranks.getString("name"));
            if (!cols.contains("title")) st.execute("ALTER TABLE ranking ADD COLUMN title TEXT NOT NULL DEFAULT ''");
            if (!cols.contains("abyss")) st.execute("ALTER TABLE ranking ADD COLUMN abyss INTEGER NOT NULL DEFAULT 0");
            if (!cols.contains("archery")) st.execute("ALTER TABLE ranking ADD COLUMN archery INTEGER NOT NULL DEFAULT 0");
        }
    }

    interface Work<T> { T run(Connection c) throws SQLException; }

    /** work 를 통째로 저장하거나, 예외가 나면 통째로 되돌린다 */
    synchronized <T> T tx(Work<T> work) throws SQLException {
        conn.setAutoCommit(false);
        try {
            var out = work.run(conn);
            conn.commit();
            return out;
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    /** DB 를 통째로 새 파일에 떠 둔다 (백업). 아직 없는 파일이어야 한다 */
    synchronized void copyTo(java.nio.file.Path file) throws SQLException {
        try (var ps = conn.prepareStatement("VACUUM INTO ?")) {
            ps.setString(1, file.toString());
            ps.execute();
        }
    }

    void saveRanking(java.util.List<Ranking.Entry> entries) throws SQLException {
        tx(c -> {
            try (var ps = c.prepareStatement("INSERT OR REPLACE INTO ranking(uuid, name, career, career_level, codex, title, abyss, archery) VALUES(?,?,?,?,?,?,?,?)")) {
                for (var e : entries) {
                    ps.setString(1, e.id().toString());
                    ps.setString(2, e.name());
                    ps.setString(3, e.career());
                    ps.setInt(4, e.careerLevel());
                    ps.setInt(5, e.codex());
                    ps.setString(6, e.title());
                    ps.setInt(7, e.abyss());
                    ps.setInt(8, e.range());
                    ps.executeUpdate();
                }
            }
            return null;
        });
    }

    /** 한 번이라도 들어왔다 나간 사람을 이름으로 찾는다. 이름이 바뀐 적이 있으면 가장 나중에 적힌 사람. 없으면 null */
    synchronized Gifts.Target findPlayer(String name) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT uuid, name FROM ranking WHERE name = ? COLLATE NOCASE ORDER BY rowid DESC LIMIT 1")) {
            ps.setString(1, name);
            var rs = ps.executeQuery();
            return rs.next() ? new Gifts.Target(UUID.fromString(rs.getString(1)), rs.getString(2)) : null;
        }
    }

    synchronized java.util.List<Ranking.Row> ranking() throws SQLException {
        var out = new java.util.ArrayList<Ranking.Row>();
        try (var st = conn.createStatement(); var rs = st.executeQuery("""
                SELECT p.uuid, r.name, p.level, p.exp, p.gold, r.career, r.career_level, r.codex, r.title, r.abyss, r.archery
                FROM profiles p LEFT JOIN ranking r ON r.uuid = p.uuid""")) {
            while (rs.next()) out.add(new Ranking.Row(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3), rs.getLong(4), rs.getLong(5),
                    rs.getString(6), rs.getInt(7), rs.getInt(8), Titles.Title.of(rs.getString(9)), rs.getInt(10), rs.getInt(11)));
        }
        return out;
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
