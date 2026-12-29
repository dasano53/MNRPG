package kr.jhrpg.plugin;

import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** 정현공책RPG 플러그인 진입점. 각 기능 객체를 만들고 연결만 한다. */
public final class JhRpgPlugin extends JavaPlugin {
    private volatile RpgConfig config;
    private ProfileStore store;
    private Profiles profiles;
    private Weapons weapons;
    private Skills skills;
    private Combat combat;
    private EnhanceGui enhanceGui;
    private Craft craft;
    private Rolls rolls;
    private Smith smith;
    private Tools tools;
    private Menu menu;
    private Showcase showcase;
    private SkillGui skillGui;
    private DungeonConfig dungeonConfig;
    private GearConfig gearConfig;
    private QuestConfig questConfig;
    private Town.TownConfig townConfig;
    private Shop shop;
    private Quests quests;
    private Story story;
    private Book book;
    private Treasures treasures;
    private Relics relics;
    private Relics.RelicsConfig relicsConfig;
    private Archery archery;
    private java.util.List<Archery.Medal> medals;
    private Town town;
    private Codex codex;
    private Jobs jobs;
    private Abilities abilities;
    private Cooking cooking;
    private Signature signature;
    private CookingConfig cookingConfig;
    private Market.MarketConfig marketConfig;
    private Market market;
    private Parties parties;
    private Jobs.JobsConfig jobsConfig;
    private Gear gear;
    private Dungeons dungeons;
    private Fields fields;
    private Runaway runaway;
    private Moles moles;
    private Veins veins;
    private Loot loot;
    private Honors honors;
    private FieldBosses fieldBosses;
    private Effects effects;
    private Sprites sprites;
    private Ui ui;
    private Hud hud;
    private FxModels fxModels;
    private MobModels mobModels;
    private ArmorModels armorModels;
    private Continent continent;
    private Progress progress;
    private Atlas atlas;
    private Bazaar bazaar;
    private Gifts gifts;
    private Trades trades;
    private Careers careers;
    private Careers.CareersConfig careersConfig;
    private Masters masters;
    private Masters.MastersConfig mastersConfig;
    private Lands lands;
    private Ranking ranking;
    private Records records;
    private Angling angling;
    private Mounts mounts;
    private Rest rest;
    private Murmurs murmurs;
    private Looks looks;
    private java.util.Map<String, Looks.Style> lookList;
    private java.util.Map<String, Mounts.Mount> mountList;
    private Titles titles;
    private Backups backups;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadRpgConfig();
        try {
            store = new ProfileStore(new File(getDataFolder(), "players.db"));
            bazaar = new Bazaar(this, store);
            gifts = new Gifts(this, store);
            trades = new Trades(this, store);
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "DB를 열 수 없어 플러그인을 끕니다", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        progress = new Progress(this);
        profiles = new Profiles(this, store);
        weapons = new Weapons(this);
        effects = new Effects(this);
        sprites = new Sprites(this);
        ui = new Ui(this);
        menu = new Menu(this);
        showcase = new Showcase(this);
        fxModels = FxModels.create(this);
        mobModels = new MobModels(this);
        armorModels = new ArmorModels(this);
        skills = new Skills(this);
        combat = new Combat(this);
        enhanceGui = new EnhanceGui(this);
        craft = new Craft(this);
        rolls = new Rolls(this);
        smith = new Smith(this);
        tools = new Tools(this);
        skillGui = new SkillGui(this);
        dungeons = new Dungeons(this);
        gear = new Gear(this);
        codex = new Codex(this);
        jobs = new Jobs(this);
        careers = new Careers(this);
        masters = new Masters(this);
        abilities = new Abilities(this);
        cooking = new Cooking(this);
        signature = new Signature(this);
        parties = new Parties(this);
        shop = new Shop(this);
        market = new Market(this);
        quests = new Quests(this);
        story = new Story(this);
        book = new Book(this);
        treasures = new Treasures(this);
        relics = new Relics(this);
        archery = new Archery(this);
        town = new Town(this);
        fields = new Fields(this);
        runaway = new Runaway(this);
        moles = new Moles(this);
        veins = new Veins(this);
        loot = new Loot(this);
        honors = new Honors(this);
        loot.start();
        fieldBosses = new FieldBosses(this);
        continent = new Continent(this);
        atlas = new Atlas(this);
        lands = new Lands(this);
        ranking = new Ranking(this, store);
        records = new Records(this);
        angling = new Angling(this);
        mounts = new Mounts(this);
        rest = new Rest(this);
        murmurs = new Murmurs(this);
        looks = new Looks(this);
        titles = new Titles(this);
        backups = new Backups(this, store);
        var sidebar = new Sidebar(this);

        var pm = getServer().getPluginManager();
        pm.registerEvents(profiles, this);
        pm.registerEvents(skills, this);
        pm.registerEvents(new ChestUi(this), this);
        pm.registerEvents(combat, this);
        pm.registerEvents(dungeons, this);
        pm.registerEvents(mobModels, this);
        pm.registerEvents(armorModels, this);
        pm.registerEvents(gear, this);
        pm.registerEvents(codex, this);
        pm.registerEvents(jobs, this);
        pm.registerEvents(tools, this);
        pm.registerEvents(careers, this);
        pm.registerEvents(cooking, this);
        pm.registerEvents(new Herbs(this), this);
        pm.registerEvents(smith, this);
        pm.registerEvents(showcase, this);
        pm.registerEvents(parties, this);
        pm.registerEvents(quests, this);
        pm.registerEvents(story, this);
        pm.registerEvents(book, this);
        pm.registerEvents(treasures, this);
        pm.registerEvents(relics, this);
        pm.registerEvents(archery, this);
        pm.registerEvents(runaway, this);
        pm.registerEvents(moles, this);
        pm.registerEvents(veins, this);
        pm.registerEvents(loot, this);
        pm.registerEvents(town, this);
        pm.registerEvents(continent, this);
        pm.registerEvents(lands, this);
        pm.registerEvents(bazaar, this);
        pm.registerEvents(gifts, this);
        getCommand("gift").setExecutor(gifts);
        pm.registerEvents(trades, this);
        getCommand("trade").setExecutor(trades);
        var look = new Look(this);
        pm.registerEvents(look, this);
        getCommand("look").setExecutor(look);
        pm.registerEvents(ranking, this);
        getCommand("bazaar").setExecutor(bazaar);
        getCommand("ranking").setExecutor(ranking);
        getCommand("record").setExecutor(records);
        getCommand("bigfish").setExecutor(angling);
        pm.registerEvents(mounts, this);
        pm.registerEvents(rest, this);
        getCommand("sit").setExecutor(rest);
        rest.start();
        pm.registerEvents(murmurs, this);
        murmurs.start();
        getCommand("mount").setExecutor(mounts);
        getCommand("looks").setExecutor(looks);
        getCommand("back").setExecutor(looks);
        getCommand("headwear").setExecutor(looks);
        pm.registerEvents(titles, this);
        getCommand("title").setExecutor(titles);
        getCommand("land").setExecutor(lands);
        getCommand("land").setTabCompleter(lands);
        pm.registerEvents(sidebar, this);
        getCommand("map").setExecutor(atlas);
        getCommand("sidebar").setExecutor(sidebar);
        pm.registerEvents(menu, this);
        getCommand("menu").setExecutor(menu);
        getCommand("quest").setExecutor(quests);
        getCommand("story").setExecutor(story);
        getCommand("accessory").setExecutor(gear);
        getCommand("codex").setExecutor(codex);
        getCommand("job").setExecutor(jobs);
        getCommand("ability").setExecutor(abilities);
        getCommand("cook").setExecutor(cooking);
        getCommand("smith").setExecutor(smith);
        getCommand("party").setExecutor(parties);
        getCommand("party").setTabCompleter(parties);
        getCommand("shop").setExecutor(shop);
        getCommand("sell").setExecutor(market);
        pm.registerEvents(fields, this);
        pm.registerEvents(fieldBosses, this);
        getCommand("fieldboss").setExecutor(fieldBosses);
        getCommand("dungeon").setExecutor(dungeons);
        getCommand("dungeon").setTabCompleter(dungeons);
        var cmd = new RpgCommand(this);
        getCommand("rpg").setExecutor(cmd);
        getCommand("rpg").setTabCompleter(cmd);
        getCommand("enhance").setExecutor((sender, c, l, a) -> {
            if (sender instanceof org.bukkit.entity.Player p) enhanceGui.open(p);
            return true;
        });
        getCommand("craft").setExecutor((sender, c, l, a) -> {
            if (sender instanceof org.bukkit.entity.Player p) craft.open(p);
            return true;
        });
        getCommand("skill").setExecutor((sender, c, l, a) -> {
            if (sender instanceof org.bukkit.entity.Player p) skillGui.open(p);
            return true;
        });

        hud = new Hud(this);
        continent.start();
        treasures.start();
        relics.start();
        archery.start();
        honors.start();
        lands.start();
        fields.start();
        fieldBosses.start();
        dungeons.start();
        story.start();
        armorModels.start();
        titles.start();
        backups.start();
        getServer().getGlobalRegionScheduler().runAtFixedRate(this, t -> hud.run(), 1, hud.period());
        getServer().getGlobalRegionScheduler().runAtFixedRate(this, t -> sidebar.run(), 5, Sidebar.PERIOD_TICKS);
        var tabList = new TabList(this);
        getServer().getGlobalRegionScheduler().runAtFixedRate(this, t -> tabList.run(), 7, TabList.PERIOD_TICKS);
        getServer().getAsyncScheduler().runAtFixedRate(this, t -> profiles.saveAllAsync(), 5, 5, TimeUnit.MINUTES);

        profiles.loadOnline(); // 서버 켜진 상태에서 플러그인만 다시 켰을 때
        getLogger().info("정현공책RPG 활성화 (레벨 상한 Lv." + progress.levelCap() + ")");
    }

    @Override
    public void onDisable() {
        if (backups != null) backups.shutdown();
        if (rest != null) rest.shutdown();
        if (murmurs != null) murmurs.shutdown();
        if (mounts != null) mounts.shutdown();
        if (armorModels != null) armorModels.shutdown();
        if (dungeons != null) dungeons.shutdown(); // 던전 안 플레이어를 돌려보내고 몬스터 정리
        if (fields != null) fields.shutdown();
        if (runaway != null) runaway.shutdown();
        if (moles != null) moles.shutdown();
        if (veins != null) veins.shutdown();
        if (loot != null) loot.shutdown();
        if (honors != null) honors.shutdown();
        if (fieldBosses != null) fieldBosses.shutdown();
        if (treasures != null) treasures.shutdown();
        if (relics != null) relics.shutdown();
        if (archery != null) archery.shutdown();
        if (continent != null) continent.shutdown();
        if (cooking != null) cooking.shutdown();
        if (profiles != null) profiles.saveAllNow();
        if (ranking != null) ranking.shutdown();
        try {
            if (store != null) store.close();
        } catch (Exception e) {
            getLogger().log(Level.WARNING, "DB 닫기 실패", e);
        }
    }

    /** config.yml 을 다시 읽는다. 잘못된 값이면 예외를 던지고 기존 설정을 유지한다. */
    public void reloadRpgConfig() {
        reloadConfig();
        // 업데이트로 새로 생긴 설정 항목을 기존 config.yml 에 채워 넣는다 (사용자가 바꾼 값은 유지)
        getConfig().options().copyDefaults(true);
        saveConfig();
        reloadConfig(); // 방금 채운 항목은 다시 읽어야 '적힌 값'이 된다 (안 그러면 getInt(키, 기본) 이 기본만 돌려준다)
        var rpgConfig = RpgConfig.load(getConfig());
        var medals = Archery.Medal.load(getConfig());
        var mountList = Mounts.Mount.load(getConfig());
        var gearConfig = GearConfig.load(loadYaml("gear.yml"));
        var lookList = Looks.Style.load(getConfig(), gearConfig);
        var relicsConfig = Relics.RelicsConfig.load(loadYaml("gear.yml"), gearConfig);
        var dungeonConfig = DungeonConfig.load(loadYaml("dungeons.yml"), gearConfig);
        for (var id : rpgConfig.capRaids().keySet()) {
            if (!dungeonConfig.dungeons().containsKey(id)) throw new IllegalArgumentException("config.yml: level-cap-raids 에 없는 던전: " + id);
        }
        var cookingConfig = CookingConfig.load(loadYaml("cooking.yml"), gearConfig);
        var careersConfig = Careers.CareersConfig.load(loadYaml("careers.yml"));
        var questConfig = QuestConfig.load(loadYaml("quests.yml"), dungeonConfig, gearConfig, cookingConfig);
        var mastersConfig = Masters.MastersConfig.load(loadYaml("careers.yml"), gearConfig, cookingConfig, questConfig);
        var townConfig = Town.TownConfig.load(loadYaml("town.yml"));
        var jobsConfig = Jobs.JobsConfig.load(loadYaml("jobs.yml"));
        var marketConfig = Market.MarketConfig.load(loadYaml("sell.yml"));
        // 모두 문제없이 읽혔을 때만 바꾼다
        this.config = rpgConfig;
        this.gearConfig = gearConfig;
        this.relicsConfig = relicsConfig;
        this.medals = medals;
        this.mountList = mountList;
        this.lookList = lookList;
        this.dungeonConfig = dungeonConfig;
        this.questConfig = questConfig;
        this.townConfig = townConfig;
        this.jobsConfig = jobsConfig;
        this.cookingConfig = cookingConfig;
        this.marketConfig = marketConfig;
        this.careersConfig = careersConfig;
        this.mastersConfig = mastersConfig;
    }

    /** 데이터 폴더의 yml (없으면 기본 파일을 꺼내 둔다) */
    private org.bukkit.configuration.file.YamlConfiguration loadYaml(String name) {
        var file = new java.io.File(getDataFolder(), name);
        if (!file.exists()) saveResource(name, false);
        return org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
    }

    public RpgConfig config() { return config; }
    public DungeonConfig dungeonConfig() { return dungeonConfig; }
    public GearConfig gearConfig() { return gearConfig; }
    public Gear gear() { return gear; }
    public QuestConfig questConfig() { return questConfig; }
    public Town.TownConfig townConfig() { return townConfig; }
    public Shop shop() { return shop; }
    public Market market() { return market; }
    public Market.MarketConfig marketConfig() { return marketConfig; }
    public Quests quests() { return quests; }
    Story story() { return story; }
    Book book() { return book; }
    Treasures treasures() { return treasures; }
    Relics relics() { return relics; }
    Archery archery() { return archery; }
    Gifts gifts() { return gifts; }

    Trades trades() { return trades; }
    java.util.List<Archery.Medal> medals() { return medals; }
    Relics.RelicsConfig relicsConfig() { return relicsConfig; }
    public Town town() { return town; }
    Continent continent() { return continent; }
    Atlas atlas() { return atlas; }
    Lands lands() { return lands; }
    Titles titles() { return titles; }

    Records records() { return records; }

    Angling angling() { return angling; }

    Mounts mounts() { return mounts; }

    Rest rest() { return rest; }
    Murmurs murmurs() { return murmurs; }

    Looks looks() { return looks; }

    java.util.Map<String, Looks.Style> lookList() { return lookList; }

    java.util.Map<String, Mounts.Mount> mountList() { return mountList; }
    Backups backups() { return backups; }
    Fields fields() { return fields; }
    Runaway runaway() { return runaway; }
    Moles moles() { return moles; }

    Veins veins() { return veins; }
    Loot loot() { return loot; }
    Honors honors() { return honors; }

    FieldBosses fieldBosses() { return fieldBosses; }
    Progress progress() { return progress; }
    public Codex codex() { return codex; }
    public Jobs jobs() { return jobs; }
    Careers careers() { return careers; }
    Masters masters() { return masters; }
    Masters.MastersConfig mastersConfig() { return mastersConfig; }
    Careers.CareersConfig careersConfig() { return careersConfig; }
    Abilities abilities() { return abilities; }
    public Cooking cooking() { return cooking; }
    Signature signature() { return signature; }
    public CookingConfig cookingConfig() { return cookingConfig; }
    public Parties parties() { return parties; }
    public Jobs.JobsConfig jobsConfig() { return jobsConfig; }
    public Dungeons dungeons() { return dungeons; }
    public SkillGui skillGui() { return skillGui; }
    public Profiles profiles() { return profiles; }
    public Weapons weapons() { return weapons; }
    public Skills skills() { return skills; }
    public Combat combat() { return combat; }
    public Effects effects() { return effects; }
    public Sprites sprites() { return sprites; }

    public Ui ui() { return ui; }
    public Hud hud() { return hud; }
    public FxModels fxModels() { return fxModels; }
    MobModels mobModels() { return mobModels; }
    public EnhanceGui enhanceGui() { return enhanceGui; }
    public Craft craft() { return craft; }
    Rolls rolls() { return rolls; }
    Tools tools() { return tools; }
    Smith smith() { return smith; }
    Menu menu() { return menu; }
    Showcase showcase() { return showcase; }
}
