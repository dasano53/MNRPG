package kr.jhrpg.plugin;

import kr.jhrpg.core.Stat;
import kr.jhrpg.core.WeaponType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.List;

/**
 * /rpg                     내 정보
 * /rpg stat <스탯> [수]      포인트 써서 스탯 올리기
 * /rpg weapon <종류>        (관리자) 무기 받기
 * /rpg exp <수> [플레이어]   (관리자) 경험치 주기
 * /rpg cap <레벨>           (관리자) 서버 레벨 상한 변경
 * /rpg reload              (관리자) config.yml 다시 읽기
 * /rpg enhance             강화 창 (= /강화)
 * /rpg gold <수> [플레이어]  (관리자) 골드 주기
 * /rpg scroll [수]          (관리자) 강화 보호권 받기
 * /rpg backup              (관리자) 지금 바로 백업
 */
public final class RpgCommand implements TabExecutor {
    private final JhRpgPlugin plugin;

    public RpgCommand(JhRpgPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String sub = args.length == 0 ? "info" : args[0].toLowerCase();
        boolean admin = sender.hasPermission("jhrpg.admin");
        try {
            switch (sub) {
                case "info" -> info(sender);
                case "stat" -> stat(sender, args);
                case "gear" -> { if (admin) gear(sender, args); else deny(sender); }
                case "weapon" -> { if (admin) weapon(sender, args); else deny(sender); }
                case "exp" -> { if (admin) exp(sender, args); else deny(sender); }
                case "story" -> { if (admin) story(sender, args); else deny(sender); }
                case "cap" -> { if (admin) cap(sender, args); else deny(sender); }
                case "reload" -> { if (admin) reload(sender); else deny(sender); }
                case "town" -> {
                    if (admin && args.length >= 2 && args[1].equals("build")) {
                        if (sender instanceof Player p) plugin.town().build(p);
                        else plugin.town().build(sender);
                    }
                    else if (admin) sender.sendMessage("사용법: /rpg town build  (마을 중심이 될 자리에 서서. 서버 창에서는 town.yml 의 자리에)");
                    else deny(sender);
                }
                case "enhance" -> plugin.enhanceGui().open(player(sender));
                case "gold" -> { if (admin) gold(sender, args); else deny(sender); }
                case "gift" -> { if (admin) gift(sender, args); else deny(sender); }
                case "notice" -> { if (admin) notice(args); else deny(sender); }
                case "fxm" -> { if (admin && sender instanceof Player p) fxm(p, args); else deny(sender); }
                case "fx" -> { if (admin && sender instanceof Player p) fx(p, args); else deny(sender); }
                case "card" -> { if (admin) card(sender, args); else deny(sender); }
                case "stone" -> { if (admin) player(sender).getInventory()
                        .addItem(plugin.jobs().stone(args.length >= 2 ? Integer.parseInt(args[1]) : 1)); else deny(sender); }
                case "sprite" -> { if (admin && sender instanceof Player p) sprite(p, args); else deny(sender); }
                case "scroll" -> { if (admin) player(sender).getInventory()
                        .addItem(plugin.enhanceGui().protectScroll(args.length >= 2 ? Integer.parseInt(args[1]) : 1)); else deny(sender); }
                case "backup" -> { if (admin) plugin.backups().run(sender); else deny(sender); }
                case "boss" -> { if (admin) plugin.fieldBosses().call(sender, args.length > 1 ? args[1] : ""); else deny(sender); }
                case "core" -> { if (admin) core(sender, args); else deny(sender); }
                default -> help(sender);
            }
        } catch (IllegalArgumentException e) {
            sender.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED));
        }
        return true;
    }

    private void info(CommandSender sender) {
        var p = player(sender);
        var pr = plugin.profiles().get(p);
        var cfg = plugin.config();
        sender.sendMessage(Component.text("── " + p.getName() + " ──", NamedTextColor.GOLD));
        sender.sendMessage(Component.text("Lv." + pr.level() + "  경험치 " + pr.exp() + "/" + cfg.leveling().expToNext(pr.level())
                + "  (서버 상한 Lv." + plugin.progress().levelCap() + ")", NamedTextColor.YELLOW));
        sender.sendMessage(Component.text("전투 포인트 " + pr.combatPoints() + "  생활 포인트 " + pr.lifePoints()
                + "  골드 " + pr.gold() + "G", NamedTextColor.GREEN));
        var sb = new StringBuilder();
        for (var s : Stat.values()) sb.append(s.displayName).append(' ').append(pr.stat(s)).append("  ");
        sender.sendMessage(Component.text(sb.toString().trim(), NamedTextColor.WHITE));
        sender.sendMessage(Component.text(String.format("최대체력 %.0f  최대마나 %.0f  평타 x%.2f  스킬 x%.2f  치명 %.0f%%",
                cfg.formula().maxHp(pr), cfg.formula().maxMana(pr), cfg.formula().attackMultiplier(pr),
                cfg.formula().skillMultiplier(pr), cfg.formula().critChance(pr) * 100), NamedTextColor.GRAY));
    }

    private void stat(CommandSender sender, String[] args) {
        var p = player(sender);
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg stat <" + names(Stat.values()) + "> [수]");
        var stat = parse(Stat.class, args[1]);
        int n = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
        if (!plugin.profiles().get(p).spend(stat, n)) throw new IllegalArgumentException("포인트가 부족합니다.");
        plugin.profiles().applyAttributes(p);
        sender.sendMessage(Component.text(stat.displayName + " +" + n, NamedTextColor.GREEN));
    }

    private void weapon(CommandSender sender, String[] args) {
        var p = player(sender);
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg weapon <" + names(WeaponType.values()) + "> [등급]");
        var tiers = plugin.gearConfig().tiers();
        var tier = args.length > 2 ? plugin.gearConfig().tier(args[2]) : tiers.getFirst();
        if (tier == null) throw new IllegalArgumentException("없는 등급: " + args[2] + " (" + String.join("|", tiers.stream().map(GearConfig.Tier::id).toList()) + ")");
        p.getInventory().addItem(plugin.weapons().create(parse(WeaponType.class, args[1]), tier));
    }

    private void gear(CommandSender sender, String[] args) {
        var def = args.length < 2 ? null : plugin.gearConfig().gear().get(args[1]);
        if (def == null) throw new IllegalArgumentException("사용법: /rpg gear <gear.yml 의 장비 id>");
        player(sender).getInventory().addItem(plugin.gear().create(def));
    }

    private void core(CommandSender sender, String[] args) {
        var parts = plugin.gearConfig().parts();
        var part = args.length < 2 ? null : parts.get(args[1]);
        if (part == null) throw new IllegalArgumentException("사용법: /rpg core <" + String.join("|", parts.keySet()) + "> [수]");
        player(sender).getInventory().addItem(plugin.weapons().part(part, args.length > 2 ? Integer.parseInt(args[2]) : 1));
    }

    private void exp(CommandSender sender, String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg exp <수> [플레이어]");
        var target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : player(sender);
        if (target == null) throw new IllegalArgumentException("플레이어를 찾을 수 없습니다.");
        var cfg = plugin.config();
        var pr = plugin.profiles().get(target);
        int gained = pr.addExp(Long.parseLong(args[1]), cfg.leveling(), plugin.progress().levelCap());
        plugin.profiles().applyAttributes(target);
        sender.sendMessage(Component.text(target.getName() + ": +" + gained + "레벨 (Lv." + pr.level() + ")", NamedTextColor.GREEN));
    }

    /** 모델 이펙트 확인용: /rpg fxm <종류> [등급] [속도] — 들고 있는 무기 색(없으면 흰색) */
    private void fxm(Player p, String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg fxm <" + names(RpgConfig.SkillType.values()) + "> [등급] [속도]");
        var type = parse(RpgConfig.SkillType.class, args[1]);
        var grade = args.length > 2 ? parse(RpgConfig.Grade.class, args[2]) : RpgConfig.Grade.COMMON;
        float speed = args.length > 3 ? Float.parseFloat(args[3]) : 1f;
        var weapon = plugin.weapons().held(p);
        int color = weapon == null ? 0xFFFFFF : plugin.config().weapons().get(weapon).color();
        plugin.fxModels().play(type, p.getLocation(), grade, color, speed);
    }

    /** 이펙트 조정용: /rpg fx [기울기(도)] [틱] — 앞에 베기 궤적을 오래 띄운다 */
    private void fx(Player p, String[] args) {
        float roll = args.length > 1 ? (float) Math.toRadians(Double.parseDouble(args[1])) : 0.8f;
        int ticks = args.length > 2 ? Integer.parseInt(args[2]) : 60;
        plugin.effects().slash(Effects.inFront(p, 0.5, 1.3), p.getYaw(), roll, 2.6, 0x5ff0e6, 150, ticks);
    }

    private void notice(String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg notice <MiniMessage 글>");
        var text = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                .deserialize(String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        for (var p : Bukkit.getOnlinePlayers()) plugin.hud().notice(p, text, 6);
    }

    private void card(CommandSender sender, String[] args) {
        var cfg = plugin.config();
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg card <권능id|all>");
        var p = player(sender);
        if (args[1].equalsIgnoreCase("all")) {
            cfg.skillById().values().stream().filter(d -> d.grade() != RpgConfig.Grade.COMMON)
                    .forEach(d -> p.getInventory().addItem(plugin.skills().card(d)));
            return;
        }
        var def = cfg.skillById().get(args[1]);
        if (def == null) throw new IllegalArgumentException("없는 권능: " + args[1]);
        p.getInventory().addItem(plugin.skills().card(def));
    }

    private void gold(CommandSender sender, String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg gold <수> [플레이어]");
        var target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : player(sender);
        if (target == null) throw new IllegalArgumentException("플레이어를 찾을 수 없습니다.");
        var pr = plugin.profiles().get(target);
        pr.addGold(Long.parseLong(args[1]));
        sender.sendMessage(Component.text(target.getName() + ": " + pr.gold() + "G", NamedTextColor.GOLD));
    }

    private void gift(CommandSender sender, String[] args) {
        if (args.length < 3) throw new IllegalArgumentException("사용법: /rpg gift <이름|모두> <골드|hand> [한마디]   (hand: 손에 든 것과 같은 물건)");
        var item = args[2].equals("hand") ? player(sender).getInventory().getItemInMainHand().clone() : null;
        if (item != null && item.isEmpty()) throw new IllegalArgumentException("보낼 물건을 손에 들어 주세요.");
        long gold = item != null ? 0 : Long.parseLong(args[2]);
        if (item == null && gold < 1) throw new IllegalArgumentException("골드는 1 이상 적어 주세요.");
        int n = plugin.gifts().staff(args[1], item, gold, String.join(" ", java.util.Arrays.asList(args).subList(3, args.length)));
        sender.sendMessage(Component.text(n + "명에게 선물을 보냈습니다.", NamedTextColor.GREEN));
    }

    private void story(CommandSender sender, String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg story <장 번호> [플레이어]");
        var target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : player(sender);
        if (target == null) throw new IllegalArgumentException("플레이어를 찾을 수 없습니다.");
        plugin.story().jump(target, Integer.parseInt(args[1]));
        sender.sendMessage(Component.text(target.getName() + ": 이야기를 제" + args[1] + "장으로 옮겼습니다.", NamedTextColor.GREEN));
    }

    private void cap(CommandSender sender, String[] args) {
        if (args.length < 2) throw new IllegalArgumentException("사용법: /rpg cap <레벨>");
        plugin.getConfig().set("level-cap", Integer.parseInt(args[1]));
        plugin.saveConfig();
        plugin.reloadRpgConfig();
        Bukkit.broadcast(Component.text("서버 레벨 상한이 Lv." + args[1] + "(으)로 올랐습니다!", NamedTextColor.GOLD));
    }

    private void reload(CommandSender sender) {
        plugin.reloadRpgConfig();
        sender.sendMessage(Component.text("config.yml 을 다시 읽었습니다.", NamedTextColor.GREEN));
    }

    private void help(CommandSender sender) {
        sender.sendMessage(Component.text("/rpg, /rpg stat <스탯> [수], /강화, /rpg weapon <종류>, /rpg gear <장비 id>, /rpg exp <수>, /rpg gold <수>, /rpg scroll [수], /rpg sprite <이름> [가로] [속도], /rpg cap <레벨>, /rpg reload", NamedTextColor.GRAY));
    }

    private static void deny(CommandSender sender) {
        sender.sendMessage(Component.text("권한이 없습니다.", NamedTextColor.RED));
    }

    private static Player player(CommandSender sender) {
        if (sender instanceof Player p) return p;
        throw new IllegalArgumentException("게임 안에서만 쓸 수 있습니다.");
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String s) {
        try {
            return Enum.valueOf(type, s.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("알 수 없는 값: " + s + " (" + names(type.getEnumConstants()) + ")");
        }
    }

    private static String names(Enum<?>[] values) {
        return String.join("|", Arrays.stream(values).map(Enum::name).toList());
    }

    /** /rpg sprite <이름> [가로 블록] [틱당 프레임]: 눈앞 3칸에 도트 이펙트 미리보기 */
    private void sprite(Player p, String[] args) {
        if (args.length < 2 || plugin.sprites().sheet(args[1]) == null) {
            p.sendMessage(Component.text("스프라이트: " + String.join(", ", plugin.sprites().ids().stream().sorted().toList()), NamedTextColor.GRAY));
            return;
        }
        double width = args.length >= 3 ? Double.parseDouble(args[2]) : 3;
        int step = args.length >= 4 ? Integer.parseInt(args[3]) : 1;
        // 방향 있는 그림은 가슴 높이에서 바라보는 쪽으로 뻗고, 나머지는 3블록 앞 (바닥 그림은 땅에)
        var look = p.getLocation().getDirection();
        var sheet = plugin.sprites().sheet(args[1]);
        var at = switch (sheet.mode()) {
            case ALONG -> p.getLocation().add(0, 1.2, 0).add(look.clone().multiply(0.4)).setDirection(look);
            case FACING -> p.getLocation().add(look.clone().setY(0).normalize().multiply(3)).add(0, 1.2, 0);
            default -> p.getLocation().add(look.clone().setY(0).normalize().multiply(3)).setDirection(look);
        };
        plugin.sprites().play(at, args[1], width, step, p);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String label, String[] args) {
        List<String> options = switch (args.length) {
            case 1 -> List.of("stat", "enhance", "weapon", "gear", "exp", "gold", "scroll", "card", "core", "notice", "gift", "fx", "fxm", "sprite", "story", "cap", "reload", "town", "backup", "boss");
            case 2 -> switch (args[0].toLowerCase()) {
                case "boss" -> List.copyOf(plugin.dungeonConfig().fieldBosses().bosses().keySet());
                case "stat" -> Arrays.stream(Stat.values()).map(Enum::name).toList();
                case "gear" -> List.copyOf(plugin.gearConfig().gear().keySet());
                case "weapon" -> Arrays.stream(WeaponType.values()).map(Enum::name).toList();
                case "sprite" -> plugin.sprites().ids().stream().sorted().toList();
                case "card" -> java.util.stream.Stream.concat(java.util.stream.Stream.of("all"),
                        plugin.config().skillById().keySet().stream()).toList();
                default -> List.of();
            };
            default -> List.of();
        };
        return options.stream().filter(o -> o.toLowerCase().startsWith(args[args.length - 1].toLowerCase())).toList();
    }
}
