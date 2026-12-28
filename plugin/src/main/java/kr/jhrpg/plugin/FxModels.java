package kr.jhrpg.plugin;

import kr.jhrpg.plugin.RpgConfig.Grade;
import kr.jhrpg.plugin.RpgConfig.SkillType;
import org.bukkit.Location;

import java.util.Locale;

/**
 * 스킬 종류별 BetterModel 이펙트 모델(jhfx_*, tools/gen_fx_models.py 가 생성)을 재생한다.
 * BetterModel 이 없으면 아무것도 하지 않는다 — 그 클래스는 Impl 안에서만 건드린다.
 */
public class FxModels {
    static FxModels create(JhRpgPlugin plugin) {
        if (plugin.getServer().getPluginManager().isPluginEnabled("BetterModel")) {
            plugin.getLogger().info("BetterModel 연결: 스킬 이펙트 모델 사용");
            return new Impl(plugin);
        }
        plugin.getLogger().warning("BetterModel 이 없어 스킬 이펙트 모델은 끕니다.");
        return new FxModels();
    }

    /** 시전자 발밑(바라보는 수평 방향)에 이펙트를 재생한다 */
    public void play(SkillType type, Location at, Grade grade, int color) {
        play(type, at, grade, color, 1f);
    }

    /** speed: 재생 속도 (1 = 보통). 확인용으로 느리게 볼 때 쓴다 */
    public void play(SkillType type, Location at, Grade grade, int color, float speed) {}

    /** 색이 칠해진 이펙트 모델을 이름으로 재생한다 (보스 공격 등). at 의 수평 방향이 모델의 앞 */
    public void play(String model, Location at, float scale) {}

    /** 엔티티에 씌운 모델의 애니메이션을 재생한다 (모델이 없으면 아무것도 안 함) */
    public interface Animator {
        Animator NONE = anim -> {};
        void play(String animation);
        /** 긴 동작을 도중에 끝낸다 */
        default void stop(String animation) {}
        /** 모델 전체에 색을 입힌다 (0xRRGGBB) */
        default void tint(int color) {}
        /** 모델을 벗긴다 (다른 모델로 갈아입힐 때) */
        default void close() {}
    }

    /** 보스 공격에 쓰는 소품. ticks 가 지나면 저절로 사라진다 */
    public interface Prop {
        void move(Location at);
        void close();
        boolean closed();
    }

    /** 색이 칠해진 모델을 놓고 play 동작을 한 번 재생한다. 옮기거나 일찍 치울 수 있다 */
    public Prop prop(String model, Location at, float scale, int ticks) {
        return new Prop() { // 모델이 없어도 판정은 그대로 돌도록 상태만 갖는다
            private boolean closed;
            public void move(Location to) {}
            public void close() { closed = true; }
            public boolean closed() { return closed; }
        };
    }

    /** 엔티티에 BetterModel 모델을 씌운다. 없으면 바닐라 모습 그대로. */
    public Animator attach(org.bukkit.entity.LivingEntity entity, String model) {
        return Animator.NONE;
    }

    /** 플레이어 몸에 붙인 장식 */
    public interface Outfit {
        Outfit NONE = new Outfit() {
            public void pose(float bodyYaw, boolean sneaking) {}
            public void close() {}
        };
        /** 몸통이 향하는 방향과 웅크린 자세를 맞춘다 */
        void pose(float bodyYaw, boolean sneaking);
        void close();
    }

    /** 플레이어에게 장식 모델을 붙인다 (몸은 그대로 보인다). model 이 null 이면 남아 있던 것만 치운다 */
    public Outfit dress(org.bukkit.entity.Player player, String model) {
        return Outfit.NONE;
    }

    static float scale(Grade grade) {
        return switch (grade) {
            case COMMON, RARE -> 1f;
            case EPIC -> 1.3f;
            case LEGENDARY -> 1.7f;
        };
    }

    private static final class Impl extends FxModels {
        private static final double VIEW = 48;
        private static final long MAX_TICKS = 80; // 애니메이션이 끝나지 않아도 이 뒤엔 지운다
        private final JhRpgPlugin plugin;

        Impl(JhRpgPlugin plugin) {
            this.plugin = plugin;
        }

        @Override
        public Animator attach(org.bukkit.entity.LivingEntity entity, String model) {
            var renderer = model == null ? null : kr.toxicity.model.api.BetterModel.modelOrNull(model);
            if (renderer == null) {
                if (model != null) plugin.getLogger().warning("BetterModel 모델 없음: " + model);
                return Animator.NONE;
            }
            var tracker = renderer.create(kr.toxicity.model.api.bukkit.platform.BukkitAdapter.adapt(entity));
            return new Animator() {
                @Override
                public void play(String anim) {
                    tracker.animate(anim, kr.toxicity.model.api.animation.AnimationModifier.DEFAULT_WITH_PLAY_ONCE);
                }

                @Override
                public void stop(String anim) {
                    tracker.stopAnimation(anim);
                }

                @Override
                public void tint(int color) {
                    tracker.update(kr.toxicity.model.api.tracker.TrackerUpdateAction.tint(color));
                }

                @Override
                public void close() {
                    if (!tracker.isClosed()) tracker.close();
                }
            };
        }

        @Override
        public Outfit dress(org.bukkit.entity.Player player, String model) {
            var entity = kr.toxicity.model.api.bukkit.platform.BukkitAdapter.adapt(player);
            // BetterModel 은 모델을 플레이어 데이터에 저장해 다시 들어올 때 되살린다: 예전 장식이 겹치지 않게 먼저 치운다
            kr.toxicity.model.api.BetterModel.registry(entity).ifPresent(r -> java.util.List.copyOf(r.trackers()).stream()
                    .map(kr.toxicity.model.api.tracker.Tracker::name).filter(n -> n.startsWith("jharmor_")).forEach(r::remove));
            if (model == null) return Outfit.NONE;
            var renderer = kr.toxicity.model.api.BetterModel.modelOrNull(model);
            if (renderer == null) {
                plugin.getLogger().warning("BetterModel 모델 없음: " + model);
                return Outfit.NONE;
            }
            // 기본값은 원래 몸을 숨기므로 끈다
            var tracker = renderer.create(entity, new kr.toxicity.model.api.tracker.TrackerModifier(false, false, true),
                    t -> t.hideOption(kr.toxicity.model.api.tracker.EntityHideOption.FALSE));
            var facing = new java.util.concurrent.atomic.AtomicReference<>(new kr.toxicity.model.api.tracker.ModelRotation(0, player.getBodyYaw()));
            tracker.rotation(facing::get);
            return new Outfit() {
                private boolean sneaking;

                @Override
                public void pose(float bodyYaw, boolean sneak) {
                    facing.set(new kr.toxicity.model.api.tracker.ModelRotation(0, bodyYaw));
                    if (sneak == sneaking) return;
                    sneaking = sneak;
                    if (sneak) tracker.animate("sneak", kr.toxicity.model.api.animation.AnimationModifier.builder().start(1).end(1)
                            .type(kr.toxicity.model.api.animation.AnimationIterator.Type.LOOP).build());
                    else tracker.stopAnimation("sneak");
                }

                @Override
                public void close() {
                    if (!tracker.isClosed()) tracker.close();
                }
            };
        }

        @Override
        public void play(String model, Location at, float scale) {
            play(model, at, scale, 0xFFFFFF, 1f);
        }

        @Override
        public void play(SkillType type, Location at, Grade grade, int color, float speed) {
            play("jhfx_" + type.name().toLowerCase(Locale.ROOT), at, scale(grade), color, speed);
        }

        private void play(String name, Location at, float s, int color, float speed) {
            var renderer = kr.toxicity.model.api.BetterModel.modelOrNull(name);
            if (renderer != null) place(renderer, at, s, color, speed, (int) (MAX_TICKS / Math.min(1f, speed)));
        }

        @Override
        public Prop prop(String model, Location at, float scale, int ticks) {
            var renderer = kr.toxicity.model.api.BetterModel.modelOrNull(model);
            if (renderer == null) {
                plugin.getLogger().warning("BetterModel 모델 없음: " + model);
                return super.prop(model, at, scale, ticks);
            }
            var tracker = place(renderer, at, scale, 0xFFFFFF, 1f, ticks);
            return new Prop() {
                @Override
                public void move(Location to) {
                    var loc = to.clone();
                    loc.setPitch(0);
                    if (!tracker.isClosed()) tracker.location(kr.toxicity.model.api.bukkit.platform.BukkitAdapter.adapt(loc));
                }

                @Override
                public void close() {
                    if (!tracker.isClosed()) tracker.close();
                }

                @Override
                public boolean closed() {
                    return tracker.isClosed();
                }
            };
        }

        /** 가까운 사람에게 모델을 띄우고 play 를 한 번 재생한다. 동작이 끝나거나 ticks 가 지나면 지운다 */
        private kr.toxicity.model.api.tracker.DummyTracker place(kr.toxicity.model.api.data.renderer.ModelRenderer renderer, Location at, float s, int color, float speed, int ticks) {
            var loc = at.clone();
            loc.setPitch(0);
            var tracker = renderer.create(kr.toxicity.model.api.bukkit.platform.BukkitAdapter.adapt(loc));
            tracker.scaler(kr.toxicity.model.api.tracker.ModelScaler.value(s));
            for (var p : loc.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(loc) <= VIEW * VIEW) {
                    tracker.spawn(kr.toxicity.model.api.bukkit.platform.BukkitAdapter.adapt(p));
                }
            }
            // 색/밝기는 띄운 뒤에 바꿔야 클라이언트에 반영된다
            tracker.update(kr.toxicity.model.api.tracker.TrackerUpdateAction.composite(
                    kr.toxicity.model.api.tracker.TrackerUpdateAction.tint(color & 0xFFFFFF),
                    kr.toxicity.model.api.tracker.TrackerUpdateAction.brightness(15, 15)));
            tracker.forceUpdate(true);
            var once = kr.toxicity.model.api.animation.AnimationModifier.builder()
                    .type(kr.toxicity.model.api.animation.AnimationIterator.Type.PLAY_ONCE).speed(speed).build();
            tracker.animate("play", once, tracker::close);
            plugin.getServer().getGlobalRegionScheduler().runDelayed(plugin, t -> {
                if (!tracker.isClosed()) tracker.close();
            }, ticks);
            return tracker;
        }
    }
}
