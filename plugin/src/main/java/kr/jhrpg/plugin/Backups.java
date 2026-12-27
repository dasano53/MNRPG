package kr.jhrpg.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 하루에 한 번 server/backups 에 월드, 플레이어, RPG 데이터를 압축해 둔다 (config.yml 의 backup, 바로 하려면 /rpg backup).
 * 정해진 시각에 서버가 꺼져 있었으면 다음에 켰을 때 한다.
 * 저장은 메인 스레드에서 끝내고, 압축하는 동안에는 자동 저장을 멈춘다. 되돌리는 방법은 README 에 있다.
 */
final class Backups {
    private static final String PREFIX = "mnrpg-", PART = ".part";
    private static final long MIN_FREE = 2L << 30, RETRY_MS = 3_600_000;

    private final JhRpgPlugin plugin;
    private final ProfileStore store;
    private final Path root = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize(), dir = root.resolve("backups");
    private volatile boolean running, stopping;
    private long lastTry;
    private List<World> paused = List.of();

    Backups(JhRpgPlugin plugin, ProfileStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    void start() {
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> {
            if (running || System.currentTimeMillis() - lastTry < RETRY_MS || LocalDateTime.now().getHour() < plugin.getConfig().getInt("backup.hour", 5)) return;
            try {
                if (files().stream().noneMatch(f -> f.getFileName().toString().startsWith(PREFIX + LocalDate.now()))) run(null);
            } catch (IOException e) {
                failed(null, e);
            }
        }, 20 * 60, 20 * 60);
    }

    /** 메인 스레드에서 부른다. who: 결과를 알릴 사람 (자동이면 null) */
    void run(CommandSender who) {
        if (running) {
            if (who != null) who.sendMessage(Component.text("이미 백업하고 있습니다.", NamedTextColor.GRAY));
            return;
        }
        running = true;
        lastTry = System.currentTimeMillis();
        var db = dir.resolve("players.db" + PART);
        try {
            Files.createDirectories(dir);
            if (Files.getFileStore(dir).getUsableSpace() < MIN_FREE) throw new IOException("디스크에 남은 자리가 2GB 보다 적습니다");
            Files.deleteIfExists(db);
            Bukkit.getOnlinePlayers().forEach(Player::saveData);
            plugin.profiles().saveAllNow();
            store.copyTo(db);
            paused = Bukkit.getWorlds().stream().filter(World::isAutoSave).toList();
            paused.forEach(w -> w.setAutoSave(false));
            Bukkit.getWorlds().forEach(w -> w.save(true));
        } catch (Exception e) {
            done();
            failed(who, e);
            return;
        }
        var world = root.resolve(Bukkit.getWorlds().getFirst().getName());
        plugin.getServer().getAsyncScheduler().runNow(plugin, t -> {
            try {
                var out = write(world, db);
                prune();
                var text = String.format("백업 완료: %s (%dMB)", out.getFileName(), Math.ceilDiv(Files.size(out), 1L << 20));
                plugin.getLogger().info(text);
                if (who != null) who.sendMessage(Component.text(text, NamedTextColor.GREEN));
            } catch (Exception e) {
                if (!stopping) failed(who, e);
            } finally {
                if (!stopping) Bukkit.getGlobalRegionScheduler().execute(plugin, this::done);
            }
        });
    }

    private void done() {
        paused.forEach(w -> w.setAutoSave(true));
        paused = List.of();
        running = false;
    }

    /** 서버를 끌 때: 하던 백업은 버린다 (다음에 켜면 다시 한다) */
    void shutdown() {
        stopping = true;
        done();
    }

    private void failed(CommandSender who, Exception e) {
        plugin.getLogger().log(Level.SEVERE, "백업 실패", e);
        var text = Component.text("백업하지 못했습니다: " + e.getMessage(), NamedTextColor.RED);
        if (who != null) who.sendMessage(text);
        for (var p : Bukkit.getOnlinePlayers()) if (p != who && p.hasPermission("jhrpg.admin")) p.sendMessage(text);
    }

    private Path write(Path world, Path db) throws IOException {
        var name = PREFIX + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")) + ".zip";
        var part = dir.resolve(name + PART);
        var data = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        int[] count = {0};
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(part))) {
                for (var from : List.of(world, data)) Files.walkFileTree(from, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
                        var file = f.getFileName().toString();
                        // DB 는 따로 떠 둔 것을 넣고, session.lock 은 서버가 잠가 두어 읽을 수 없다
                        if (!file.equals("session.lock") && !file.startsWith("players.db")) count[0] += add(zip, f, root.relativize(f));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path f, IOException e) throws IOException {
                        if (e instanceof NoSuchFileException) return FileVisitResult.CONTINUE; // 그 사이에 지워진 파일
                        throw e;
                    }
                });
                count[0] += add(zip, db, root.relativize(data.resolve("players.db")));
                try (var top = Files.newDirectoryStream(root, "{*.json,server.properties}")) {
                    for (var f : top) count[0] += add(zip, f, root.relativize(f));
                }
            }
            try (var check = new ZipFile(part.toFile())) {
                if (check.size() != count[0] || count[0] == 0) throw new IOException("압축 파일이 온전하지 않습니다");
            }
            return Files.move(part, dir.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(part);
            Files.deleteIfExists(db);
        }
    }

    /** 넣은 파일 수 (그 사이에 지워졌으면 0) */
    private int add(ZipOutputStream zip, Path file, Path name) throws IOException {
        if (stopping) throw new IOException("서버가 꺼지는 중");
        byte[] bytes;
        try {
            bytes = steady(file);
        } catch (NoSuchFileException e) {
            return 0;
        }
        zip.putNextEntry(new ZipEntry(name.toString().replace('\\', '/')));
        zip.write(bytes);
        zip.closeEntry();
        return 1;
    }

    /** 쓰는 도중의 파일을 담지 않도록, 두 번 이어 읽은 내용이 같을 때까지 읽는다 */
    private static byte[] steady(Path file) throws IOException {
        var before = Files.readAllBytes(file);
        for (int i = 0; i < 10; i++) {
            var now = Files.readAllBytes(file);
            if (Arrays.equals(before, now)) return now;
            before = now;
        }
        throw new IOException("계속 바뀌는 파일: " + file.getFileName());
    }

    private List<Path> files() throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (var all = Files.list(dir)) {
            return all.filter(f -> f.getFileName().toString().matches(PREFIX + "\\d{4}-\\d\\d-\\d\\d_\\d{6}\\.zip")).sorted(Comparator.reverseOrder()).toList();
        }
    }

    /** 최근 것만 남긴다. 이 클래스가 만든 이름의 파일만 지운다 */
    private void prune() throws IOException {
        for (var old : files().stream().skip(Math.max(1, plugin.getConfig().getInt("backup.keep", 7))).toList()) Files.delete(old);
    }
}
