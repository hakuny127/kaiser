package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public class WorldControlManager {
    public static final double DEFAULT_BORDER_SIZE = 10000.0;
    public static final double MIN_BORDER_SIZE = 100.0;
    public static final double MAX_BORDER_SIZE = 59999968.0;

    public static final int DEFAULT_SPREAD_RADIUS = 4500;
    public static final int DEFAULT_MIN_PLAYER_DISTANCE = 1500;
    public static final int MIN_SPREAD_RADIUS = 100;

    private final TeamPlugin plugin;
    private File configFile;
    private FileConfiguration config;

    // 월드보더 설정 (기본 10000 x 10000, 중심 0, 0)
    private volatile double borderSize = DEFAULT_BORDER_SIZE;
    private volatile double borderCenterX = 0.0;
    private volatile double borderCenterZ = 0.0;

    // 스폰 분포도 설정 (OP만 변경 가능)
    private volatile boolean autoSpreadEnabled = true;
    private volatile int spreadRadius = DEFAULT_SPREAD_RADIUS;
    private volatile int minPlayerDistance = DEFAULT_MIN_PLAYER_DISTANCE;

    // 플레이어별 원거리 스폰 좌표 캐시 (재접속 / 침대 없는 리스폰용)
    private final Map<UUID, Location> assignedSpawns = new ConcurrentHashMap<>();
    private final Set<UUID> spreadingInProgress = ConcurrentHashMap.newKeySet();

    public WorldControlManager(TeamPlugin plugin) {
        this.plugin = plugin;
        load();
        applyWorldBorder(0);
    }

    public World getMainWorld() {
        for (World w : Bukkit.getWorlds()) {
            if (w.getEnvironment() == World.Environment.NORMAL) {
                return w;
            }
        }
        return Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().getFirst();
    }

    public void load() {
        configFile = new File(plugin.getDataFolder(), "world_settings.yml");
        if (!configFile.exists()) {
            try {
                plugin.getDataFolder().mkdirs();
                configFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("world_settings.yml 생성 실패: " + e.getMessage());
            }
        }
        config = YamlConfiguration.loadConfiguration(configFile);

        this.borderSize = clampDouble(config.getDouble("world-border.size", DEFAULT_BORDER_SIZE), MIN_BORDER_SIZE, MAX_BORDER_SIZE);
        this.borderCenterX = config.getDouble("world-border.center-x", 0.0);
        this.borderCenterZ = config.getDouble("world-border.center-z", 0.0);

        this.autoSpreadEnabled = config.getBoolean("spawn-spread.auto-enabled", true);
        this.spreadRadius = Math.max(MIN_SPREAD_RADIUS, config.getInt("spawn-spread.radius", DEFAULT_SPREAD_RADIUS));
        this.minPlayerDistance = Math.max(50, config.getInt("spawn-spread.min-distance", DEFAULT_MIN_PLAYER_DISTANCE));

        assignedSpawns.clear();
        ConfigurationSection spawnsSec = config.getConfigurationSection("assigned-spawns");
        if (spawnsSec != null) {
            for (String uuidStr : spawnsSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(uuidStr);
                    String worldName = spawnsSec.getString(uuidStr + ".world");
                    World w = worldName != null ? Bukkit.getWorld(worldName) : getMainWorld();
                    if (w == null) continue;
                    double x = spawnsSec.getDouble(uuidStr + ".x");
                    double y = spawnsSec.getDouble(uuidStr + ".y");
                    double z = spawnsSec.getDouble(uuidStr + ".z");
                    assignedSpawns.put(uuid, new Location(w, x, y, z));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        save();
    }

    public void save() {
        if (config == null || configFile == null) return;

        config.set("world-border.size", borderSize);
        config.set("world-border.center-x", borderCenterX);
        config.set("world-border.center-z", borderCenterZ);

        config.set("spawn-spread.auto-enabled", autoSpreadEnabled);
        config.set("spawn-spread.radius", spreadRadius);
        config.set("spawn-spread.min-distance", minPlayerDistance);

        config.set("assigned-spawns", null);
        for (Map.Entry<UUID, Location> entry : assignedSpawns.entrySet()) {
            Location loc = entry.getValue();
            if (loc == null || loc.getWorld() == null) continue;
            String p = "assigned-spawns." + entry.getKey();
            config.set(p + ".world", loc.getWorld().getName());
            config.set(p + ".x", loc.getX());
            config.set(p + ".y", loc.getY());
            config.set(p + ".z", loc.getZ());
        }

        try {
            config.save(configFile);
        } catch (IOException e) {
            plugin.getLogger().warning("world_settings.yml 저장 실패: " + e.getMessage());
        }
    }

    // --- 월드보더 제어 (기본 10000 x 10000) ---

    public void applyWorldBorder(long durationSeconds) {
        World world = getMainWorld();
        if (world == null) return;
        WorldBorder border = world.getWorldBorder();
        border.setCenter(borderCenterX, borderCenterZ);
        if (durationSeconds > 0) {
            border.setSize(borderSize, durationSeconds);
        } else {
            border.setSize(borderSize);
        }
    }

    public void setWorldBorderSize(double newSize, long durationSeconds) {
        this.borderSize = clampDouble(newSize, MIN_BORDER_SIZE, MAX_BORDER_SIZE);
        // 스폰 분포 반경이 새 월드보더 밖으로 나가지 않도록 자동 보정
        int maxSafeRadius = Math.max(MIN_SPREAD_RADIUS, (int) Math.floor(this.borderSize / 2.0) - 32);
        if (this.spreadRadius > maxSafeRadius) {
            this.spreadRadius = maxSafeRadius;
        }
        applyWorldBorder(durationSeconds);
        save();
    }

    public void setWorldBorderCenter(double x, double z) {
        this.borderCenterX = Math.floor(x) + 0.5;
        this.borderCenterZ = Math.floor(z) + 0.5;
        applyWorldBorder(0);
        save();
    }

    public void resetWorldBorderDefault() {
        this.borderSize = DEFAULT_BORDER_SIZE;
        this.borderCenterX = 0.0;
        this.borderCenterZ = 0.0;
        this.spreadRadius = DEFAULT_SPREAD_RADIUS;
        this.minPlayerDistance = DEFAULT_MIN_PLAYER_DISTANCE;
        applyWorldBorder(0);
        save();
    }

    public double getBorderSize() {
        return borderSize;
    }

    public double getLiveBorderSize() {
        World w = getMainWorld();
        return w != null ? w.getWorldBorder().getSize() : borderSize;
    }

    public double getBorderCenterX() {
        return borderCenterX;
    }

    public double getBorderCenterZ() {
        return borderCenterZ;
    }

    // --- 스폰 분포도 설정 (OP 전용) ---

    public boolean isAutoSpreadEnabled() {
        return autoSpreadEnabled;
    }

    public boolean toggleAutoSpread() {
        this.autoSpreadEnabled = !this.autoSpreadEnabled;
        save();
        return this.autoSpreadEnabled;
    }

    public int getSpreadRadius() {
        return spreadRadius;
    }

    public int getEffectiveSpreadRadius() {
        int maxBorderRadius = Math.max(50, (int) Math.floor(getLiveBorderSize() / 2.0) - 32);
        return Math.min(spreadRadius, maxBorderRadius);
    }

    public int getMinPlayerDistance() {
        return minPlayerDistance;
    }

    public void setSpreadSettings(int newRadius, int newMinDistance) {
        int maxBorderRadius = Math.max(MIN_SPREAD_RADIUS, (int) Math.floor(borderSize / 2.0) - 32);
        this.spreadRadius = Math.max(MIN_SPREAD_RADIUS, Math.min(newRadius, maxBorderRadius));
        this.minPlayerDistance = Math.max(50, Math.min(newMinDistance, this.spreadRadius * 2));
        save();
    }

    public Location getAssignedSpawn(UUID uuid) {
        Location loc = assignedSpawns.get(uuid);
        if (loc == null || loc.getWorld() == null) return null;
        if (!isInsideCurrentBorder(loc)) {
            assignedSpawns.remove(uuid);
            return null;
        }
        return loc.clone();
    }

    private boolean isInsideCurrentBorder(Location loc) {
        double half = (getLiveBorderSize() / 2.0) - 16.0;
        return Math.abs(loc.getX() - borderCenterX) <= half
                && Math.abs(loc.getZ() - borderCenterZ) <= half;
    }

    // --- 원거리 개인 스폰 배정 & 전체 분산 ---

    /**
     * 최초 접속 또는 배정된 스폰이 없을 때 플레이어 1명을 기존 모든 플레이어와 최대한 멀리 떨어진 안전한 위치로 배치
     */
    public void spreadSinglePlayer(Player player, boolean notify) {
        if (player == null || !player.isOnline()) return;
        if (!spreadingInProgress.add(player.getUniqueId())) return;

        World world = getMainWorld();
        if (world == null) {
            spreadingInProgress.remove(player.getUniqueId());
            return;
        }

        List<double[]> existingPoints = collectExistingPoints(player.getUniqueId());
        List<int[]> candidates = generateFarCandidates(existingPoints, 18);

        findSafeLocationAsync(world, candidates, 0, safeLoc -> {
            spreadingInProgress.remove(player.getUniqueId());
            if (!player.isOnline()) return;

            Location finalLoc = safeLoc != null ? safeLoc : world.getSpawnLocation();
            assignedSpawns.put(player.getUniqueId(), finalLoc.clone());
            save();

            player.teleportAsync(finalLoc).thenAccept(success -> {
                if (!success || !player.isOnline()) return;
                Bukkit.getScheduler().runTask(plugin, () -> {
                    applySpawnSafetyBuffs(player);
                    if (notify) {
                        player.sendMessage(plugin.getTeamManager().prefix()
                                .append(Component.text("🌍 원거리 안전 지대로 스폰되었습니다! ", NamedTextColor.GREEN))
                                .append(Component.text(String.format("(X:%d, Y:%d, Z:%d)",
                                        finalLoc.getBlockX(), finalLoc.getBlockY(), finalLoc.getBlockZ()), NamedTextColor.AQUA)));
                    }
                });
            });
        });
    }

    /**
     * OP 실행: 접속 중인 모든 플레이어(OP 관전 모드 제외)를 각자 엄청 멀리 떨어진 안전 좌표로 일괄 분산
     */
    public int spreadAllOnlinePlayers(Player executor) {
        World world = getMainWorld();
        if (world == null) return 0;

        TeamManager tm = plugin.getTeamManager();
        List<Player> targets = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (tm.isOpSpectator(p)) continue;
            targets.add(p);
        }

        if (targets.isEmpty()) return 0;

        Collections.shuffle(targets);
        assignedSpawns.clear();

        // 이미 예약된 좌표 목록을 공유하여 각 플레이어가 서로 최대한 멀리 배치되도록 보장
        List<double[]> reservedPoints = Collections.synchronizedList(new ArrayList<>());

        Bukkit.broadcast(tm.prefix()
                .append(Component.text("🌍 관리자가 전체 플레이어 원거리 랜덤 분산을 시작합니다! ", NamedTextColor.GOLD))
                .append(Component.text("(분포 반경 ±" + getEffectiveSpreadRadius() + "m / 최소 거리 " + minPlayerDistance + "m)", NamedTextColor.GRAY)));

        spreadNextPlayerInQueue(world, targets, 0, reservedPoints, executor);
        return targets.size();
    }

    private void spreadNextPlayerInQueue(World world, List<Player> targets, int index,
                                         List<double[]> reservedPoints, Player executor) {
        if (index >= targets.size()) {
            save();
            Bukkit.broadcast(plugin.getTeamManager().prefix()
                    .append(Component.text("✔ 총 " + targets.size() + "명의 플레이어가 원거리 안전 지대로 분산 완료되었습니다!", NamedTextColor.GREEN)));
            return;
        }

        Player target = targets.get(index);
        if (target == null || !target.isOnline()) {
            spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor);
            return;
        }

        List<int[]> candidates = generateFarCandidates(new ArrayList<>(reservedPoints), 20);
        findSafeLocationAsync(world, candidates, 0, safeLoc -> {
            Location finalLoc = safeLoc != null ? safeLoc : world.getSpawnLocation();
            reservedPoints.add(new double[]{finalLoc.getX(), finalLoc.getZ()});
            assignedSpawns.put(target.getUniqueId(), finalLoc.clone());

            if (target.isOnline()) {
                target.teleportAsync(finalLoc).thenRun(() -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (target.isOnline()) {
                        applySpawnSafetyBuffs(target);
                        target.sendMessage(plugin.getTeamManager().prefix()
                                .append(Component.text("🌍 원거리 안전 지대로 분산되었습니다! ", NamedTextColor.GREEN))
                                .append(Component.text(String.format("(X:%d, Y:%d, Z:%d)",
                                        finalLoc.getBlockX(), finalLoc.getBlockY(), finalLoc.getBlockZ()), NamedTextColor.AQUA)));
                        target.playSound(target.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.1f);
                    }
                    // 다음 플레이어는 2틱 뒤에 처리하여 서버 청크 로드 부하 최소화
                    Bukkit.getScheduler().runTaskLater(plugin,
                            () -> spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor), 2L);
                }));
            } else {
                Bukkit.getScheduler().runTaskLater(plugin,
                        () -> spreadNextPlayerInQueue(world, targets, index + 1, reservedPoints, executor), 1L);
            }
        });
    }

    private void applySpawnSafetyBuffs(Player player) {
        player.setFallDistance(0f);
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 80, 4, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0, false, false));
    }

    private List<double[]> collectExistingPoints(UUID excludeUuid) {
        List<double[]> points = new ArrayList<>();
        World mainWorld = getMainWorld();

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.getUniqueId().equals(excludeUuid)) continue;
            if (plugin.getTeamManager().isOpSpectator(online)) continue;
            if (mainWorld != null && online.getWorld().equals(mainWorld)) {
                Location loc = online.getLocation();
                points.add(new double[]{loc.getX(), loc.getZ()});
            }
        }
        for (Map.Entry<UUID, Location> entry : assignedSpawns.entrySet()) {
            if (entry.getKey().equals(excludeUuid)) continue;
            Location loc = entry.getValue();
            if (loc != null && (mainWorld == null || mainWorld.equals(loc.getWorld()))) {
                points.add(new double[]{loc.getX(), loc.getZ()});
            }
        }
        return points;
    }

    /**
     * 순수 좌표 계산만으로(청크 로드 0회) 분포 반경 안에서 기존 플레이어들과 가장 멀리 떨어진 후보 좌표들을 선정
     * - 160개의 랜덤 샘플을 뽑아 기존 지점들과의 최소 거리가 큰 순서(Max-Min)로 정렬하여 상위 maxCandidates개 반환
     */
    private List<int[]> generateFarCandidates(List<double[]> existingPoints, int maxCandidates) {
        int radius = getEffectiveSpreadRadius();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        record ScoredPoint(int x, int z, double minDistSq) {}
        List<ScoredPoint> pool = new ArrayList<>(160);

        for (int i = 0; i < 160; i++) {
            int x = (int) Math.round(borderCenterX + rng.nextInt(-radius, radius + 1));
            int z = (int) Math.round(borderCenterZ + rng.nextInt(-radius, radius + 1));

            double minDistSq;
            if (existingPoints.isEmpty()) {
                // 첫 플레이어는 맵 전체에 넓게 분산되도록 외곽~중간 구역 선호
                double dx = x - borderCenterX;
                double dz = z - borderCenterZ;
                minDistSq = dx * dx + dz * dz;
            } else {
                minDistSq = Double.MAX_VALUE;
                for (double[] pt : existingPoints) {
                    double dx = x - pt[0];
                    double dz = z - pt[1];
                    double dSq = dx * dx + dz * dz;
                    if (dSq < minDistSq) {
                        minDistSq = dSq;
                    }
                }
            }
            pool.add(new ScoredPoint(x, z, minDistSq));
        }

        // 최소 이격 거리 제곱 기준 내림차순 정렬 (가장 멀리 떨어진 좌표가 맨 앞)
        pool.sort((a, b) -> Double.compare(b.minDistSq(), a.minDistSq()));

        double minReqSq = (double) minPlayerDistance * (double) minPlayerDistance;
        List<int[]> result = new ArrayList<>(maxCandidates);
        // 1차: 최소 이격 거리를 충족하는 후보들 우선, 모자라면 가장 먼 후보 순으로 채움
        for (ScoredPoint sp : pool) {
            if (result.size() >= maxCandidates) break;
            if (!existingPoints.isEmpty() && sp.minDistSq() < minReqSq && result.size() >= 6) {
                break;
            }
            result.add(new int[]{sp.x(), sp.z()});
        }
        if (result.size() < maxCandidates) {
            for (ScoredPoint sp : pool) {
                if (result.size() >= maxCandidates) break;
                int[] pair = new int[]{sp.x(), sp.z()};
                boolean dup = false;
                for (int[] ex : result) {
                    if (ex[0] == pair[0] && ex[1] == pair[1]) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) result.add(pair);
            }
        }
        return result;
    }

    /**
     * Paper 비동기 청크 로드(getChunkAtAsync)를 이용해 서버 렉 없이 안전한 육지 좌표 탐색
     */
    private void findSafeLocationAsync(World world, List<int[]> candidates, int index,
                                       java.util.function.Consumer<Location> callback) {
        if (index >= candidates.size()) {
            // 모든 후보가 바다/용암 등이면 첫 번째 후보라도 안전 바닥으로 보정해 반환
            if (!candidates.isEmpty()) {
                int[] fallback = candidates.getFirst();
                world.getChunkAtAsync(fallback[0] >> 4, fallback[1] >> 4).thenAccept(chunk ->
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            int y = Math.max(world.getMinHeight() + 5, world.getHighestBlockYAt(fallback[0], fallback[1]) + 1);
                            callback.accept(new Location(world, fallback[0] + 0.5, y, fallback[1] + 0.5));
                        }));
            } else {
                callback.accept(null);
            }
            return;
        }

        int x = candidates.get(index)[0];
        int z = candidates.get(index)[1];

        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Location safe = evaluateSafeColumn(world, x, z);
                    if (safe != null) {
                        callback.accept(safe);
                    } else {
                        findSafeLocationAsync(world, candidates, index + 1, callback);
                    }
                })
        );
    }

    private Location evaluateSafeColumn(World world, int x, int z) {
        int highestY = world.getHighestBlockYAt(x, z);
        if (highestY <= world.getMinHeight() + 1) return null;

        Block ground = world.getBlockAt(x, highestY, z);
        Material groundType = ground.getType();

        // 물/용암/선인장/마그마/가루눈/모닥불/달콤한열매덤불/공기 제외
        if (ground.isLiquid() || !groundType.isSolid()) return null;
        if (isHazardGround(groundType)) return null;

        Block feet = world.getBlockAt(x, highestY + 1, z);
        Block head = world.getBlockAt(x, highestY + 2, z);
        if (!feet.isPassable() || feet.isLiquid()) return null;
        if (!head.isPassable() || head.isLiquid()) return null;

        return new Location(world, x + 0.5, highestY + 1.0, z + 0.5);
    }

    private boolean isHazardGround(Material mat) {
        return mat == Material.LAVA
                || mat == Material.WATER
                || mat == Material.MAGMA_BLOCK
                || mat == Material.CACTUS
                || mat == Material.FIRE
                || mat == Material.SOUL_FIRE
                || mat == Material.CAMPFIRE
                || mat == Material.SOUL_CAMPFIRE
                || mat == Material.POWDER_SNOW
                || mat == Material.SWEET_BERRY_BUSH
                || mat == Material.WITHER_ROSE
                || mat == Material.POINTED_DRIPSTONE;
    }

    private double clampDouble(double val, double min, double max) {
        return Math.max(min, Math.min(max, val));
    }
}
