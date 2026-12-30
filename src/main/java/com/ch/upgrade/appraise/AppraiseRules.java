package com.ch.upgrade.appraise;

import java.util.*;

/**
 * 감정 규칙 (계산만, 서버 없이 테스트할 수 있게 Bukkit 을 안 써요)
 *
 *  등급이 오를수록 줄 수와 % 가 커져요.
 *   도전자 1~2줄 · 숙련자 1~3줄 · 장인 2~4줄 · 초월자 2~5줄
 *  잠금: 고른 줄은 그대로 두고 나머지만 다시 굴려요. 잠글 때마다 골드 ×2, 심연 조각 +2배씩.
 */
public final class AppraiseRules {

    private AppraiseRules() {}

    public static final List<String> TIERS = List.of("도전자", "숙련자", "장인", "초월자");

    /** 옵션 한 종류: 스탯 키(RPGcore Stat 이름) · 등급별 {최소, 최대} % */
    public record Kind(String stat, double[][] range) {
        public double min(int t) { return range[t][0]; }
        public double max(int t) { return range[t][1]; }
    }

    /** 한 줄 */
    public record Line(String stat, double pct) {}

    public record Cost(long gold, int shards) {}

    public static final Kind ATTACK = new Kind("ATTACK", new double[][]{{1, 5}, {3, 7}, {5, 9}, {7, 12}});
    public static final Kind MAGIC = new Kind("MAGIC", ATTACK.range());
    public static final Kind BOSS = new Kind("BOSS_DAMAGE", new double[][]{{1, 4}, {2, 6}, {4, 8}, {6, 10}});
    public static final Kind CRIT = new Kind("CRIT_CHANCE", new double[][]{{1, 3}, {2, 4}, {3, 5}, {4, 6}});
    public static final Kind CRIT_DMG = new Kind("CRIT_DAMAGE", new double[][]{{3, 8}, {6, 12}, {9, 16}, {12, 20}});
    public static final Kind COOL = new Kind("COOLDOWN", new double[][]{{1, 2}, {1, 3}, {2, 4}, {3, 5}});
    public static final Kind HEALTH = new Kind("HEALTH", new double[][]{{1, 5}, {3, 7}, {5, 9}, {7, 12}});
    public static final Kind WARN = new Kind("WARN_REDUCE", new double[][]{{1, 3}, {2, 5}, {3, 7}, {5, 9}});
    public static final Kind EVADE = new Kind("EVASION", new double[][]{{1, 2}, {1, 3}, {2, 4}, {3, 5}});
    public static final Kind SPEED = new Kind("SPEED", new double[][]{{1, 2}, {1, 3}, {2, 4}, {3, 5}});
    // 방어구용 공격 옵션 (무기의 절반)
    public static final Kind A_ATTACK = new Kind("ATTACK", new double[][]{{0.5, 2.5}, {1.5, 3.5}, {2.5, 4.5}, {3.5, 6}});
    public static final Kind A_MAGIC = new Kind("MAGIC", A_ATTACK.range());
    public static final Kind A_CRIT = new Kind("CRIT_CHANCE", new double[][]{{0.5, 1.5}, {1, 2}, {1.5, 2.5}, {2, 3}});
    public static final Kind A_CRIT_DMG = new Kind("CRIT_DAMAGE", new double[][]{{1.5, 4}, {3, 6}, {4.5, 8}, {6, 10}});

    private static final int[][] LINES = {{1, 2}, {1, 3}, {2, 4}, {2, 5}};

    public static int tier(String name) {
        int i = name == null ? -1 : TIERS.indexOf(name);
        return i < 0 ? 0 : i;
    }

    public static int minLines(int t) { return LINES[clamp(t)][0]; }
    public static int maxLines(int t) { return LINES[clamp(t)][1]; }

    private static int clamp(int t) { return Math.max(0, Math.min(TIERS.size() - 1, t)); }

    /** 무기 / 방어구 옵션 목록 (스태프 계열은 공격력 대신 마력) */
    public static List<Kind> pool(boolean weapon, boolean magic) {
        if (weapon) return List.of(magic ? MAGIC : ATTACK, BOSS, CRIT, CRIT_DMG, COOL);
        return List.of(HEALTH, WARN, EVADE, SPEED, A_ATTACK, A_MAGIC, A_CRIT, A_CRIT_DMG);
    }

    public static Kind kind(String stat, boolean weapon, boolean magic) {
        for (Kind k : pool(weapon, magic)) if (k.stat().equals(stat)) return k;
        return null;
    }

    /** 줄 수 (많을수록 드물게: 한 줄 늘 때마다 확률 절반) */
    public static int rollCount(int t, Random rnd) {
        int min = minLines(t), max = maxLines(t);
        double total = 0;
        for (int k = min; k <= max; k++) total += Math.pow(0.5, k - min);
        double r = rnd.nextDouble() * total;
        for (int k = min; k <= max; k++) {
            r -= Math.pow(0.5, k - min);
            if (r <= 0) return k;
        }
        return max;
    }

    /** 0.1 단위 */
    public static double rollValue(Kind k, int t, Random rnd) {
        double v = k.min(t) + rnd.nextDouble() * (k.max(t) - k.min(t));
        return Math.round(v * 10) / 10.0;
    }

    /** 잠글 수 있는 최대 줄 수 (적어도 한 줄은 새로 굴려야 해요) */
    public static int maxLocks(int current, int t) {
        return Math.max(0, Math.min(current, maxLines(t)) - 1);
    }

    /**
     * 감정: 잠근 줄은 그대로 (맨 앞으로), 나머지를 새로 굴려요.
     * @return 새 줄들 (앞의 locks.size() 줄이 잠근 줄)
     */
    public static List<Line> roll(int t, boolean weapon, boolean magic, List<Line> current, Set<Integer> locks, Random rnd) {
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < current.size(); i++) if (locks.contains(i)) out.add(current.get(i));
        int count = Math.max(rollCount(t, rnd), out.size() + 1);
        count = Math.min(count, Math.max(maxLines(t), out.size() + 1));
        List<Kind> pool = pool(weapon, magic);
        while (out.size() < count) {
            Kind k = pool.get(rnd.nextInt(pool.size()));
            out.add(new Line(k.stat(), rollValue(k, t, rnd)));
        }
        return out;
    }

    /** 비용: 기본 × 잠금마다 골드 ×goldMul, 조각 + base×shardAdd */
    public static Cost cost(long baseGold, int baseShards, int locks, double goldMul, int shardAdd) {
        long g = Math.round(baseGold * Math.pow(goldMul, locks));
        int s = baseShards + baseShards * shardAdd * locks;
        return new Cost(g, s);
    }
}
