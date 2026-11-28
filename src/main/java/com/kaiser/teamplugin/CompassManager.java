package com.kaiser.teamplugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.CompassMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class CompassManager {
    public static final long DEATH_TRACK_DURATION_MS = 180_000L; // 사망 위치 임시 추적 3분
    public static final long SOS_PING_DURATION_MS = 60_000L;     // SOS 핑 유효시간 1분
    public static final long SOS_COOLDOWN_MS = 60_000L;          // SOS 핑 쿨타임 60초 (우클릭 다이얼로그 포함 전면 차단)

    public enum TargetType {
        PLAYER,
        DEATH_LOCATION,
        SOS_PING
    }

    public static class TrackingTarget {
        public final TargetType type;
        public final UUID targetPlayerId;
        public final String teamId;

        private TrackingTarget(TargetType type, UUID targetPlayerId, String teamId) {
            this.type = type;
            this.targetPlayerId = targetPlayerId;
            this.teamId = teamId;
        }

        public static TrackingTarget player(UUID playerId) {
            return new TrackingTarget(TargetType.PLAYER, playerId, null);
        }

        public static TrackingTarget death(UUID deadPlayerId) {
            return new TrackingTarget(TargetType.DEATH_LOCATION, deadPlayerId, null);
        }

        public static TrackingTarget sos(String teamId) {
            return new TrackingTarget(TargetType.SOS_PING, null, teamId);
        }
    }

    public static class DeathRecord {
        public final UUID playerId;
        public final String playerName;
        public final String teamId;
        public final Location location;
        public final long expiresAt;

        public DeathRecord(UUID playerId, String playerName, String teamId, Location location, long expiresAt) {
            this.playerId = playerId;
            this.playerName = playerName;
            this.teamId = teamId;
            this.location = location.clone();
            this.expiresAt = expiresAt;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }

        public long getRemainingSeconds() {
            return Math.max(0, (expiresAt - System.currentTimeMillis()) / 1000L);
        }
    }

    public static class SosPingRecord {
        public final UUID senderId;
        public final String senderName;
        public final String teamId;
        public final TeamColor color;
        public final Location location;
        public final long expiresAt;

        public SosPingRecord(UUID senderId, String senderName, String teamId, TeamColor color, Location location, long expiresAt) {
            this.senderId = senderId;
            this.senderName = senderName;
            this.teamId = teamId;
            this.color = color;
            this.location = location.clone();
            this.expiresAt = expiresAt;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }

        public long getRemainingSeconds() {
            return Math.max(0, (expiresAt - System.currentTimeMillis()) / 1000L);
        }
    }

    private final TeamPlugin plugin;
    private final NamespacedKey compassKey;
    private final Map<UUID, TrackingTarget> activeTargets = new ConcurrentHashMap<>();
    private final Map<UUID, DeathRecord> deathRecords = new ConcurrentHashMap<>();
    private final Map<String, SosPingRecord> teamSosPings = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sosCooldowns = new ConcurrentHashMap<>();
    private int compassTickCounter = 0;

    public CompassManager(TeamPlugin plugin) {
        this.plugin = plugin;
        this.compassKey = new NamespacedKey(plugin, "team_compass");
    }

    public boolean isTeamCompass(ItemStack item) {
        if (item == null || item.getType() != Material.COMPASS) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        return meta.getPersistentDataContainer().has(compassKey, PersistentDataType.BYTE);
    }

    public boolean hasTeamCompass(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (isTeamCompass(item)) return true;
        }
        if (isTeamCompass(player.getInventory().getItemInOffHand())) return true;
        if (isTeamCompass(player.getItemOnCursor())) return true;
        return false;
    }

    public ItemStack createTeamCompass() {
        ItemStack compass = new ItemStack(Material.COMPASS, 1);
        ItemMeta meta = compass.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("팀 나침반", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.lore(List.of(
                    Component.text("• F키: 추적할 대상 순환 전환", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("• 우클릭: 타겟 빠른 선택 UI (팀원/사망위치/SOS)", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false),
                    Component.text("• Shift + 우클릭: 팀원에게 위치 핑(SOS) 발송", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false),
                    Component.text("• 버리기(Q): 즉시 소멸됨 (상자/제작 불가)", NamedTextColor.RED).decoration(TextDecoration.ITALIC, false)
            ));
            meta.setMaxStackSize(1);
            meta.getPersistentDataContainer().set(compassKey, PersistentDataType.BYTE, (byte) 1);
            compass.setItemMeta(meta);
        }
        return compass;
    }

    public void summonCompass(Player player) {
        TeamManager tm = plugin.getTeamManager();
        boolean opSpec = tm.isOpSpectator(player);
        TeamData team = tm.getPlayerTeam(player.getUniqueId());

        if (team == null && !opSpec) {
            player.sendMessage(tm.prefix()
                    .append(Component.text("팀에 소속되어 있어야 팀 나침반을 소환할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (hasTeamCompass(player)) {
            player.sendMessage(tm.prefix()
                    .append(Component.text("이미 팀 나침반을 가지고 있습니다! (최대 1개 보유 가능)", NamedTextColor.RED)));
            return;
        }

        ItemStack compass = createTeamCompass();
        HashMap<Integer, ItemStack> leftover = player.getInventory().addItem(compass);
        if (!leftover.isEmpty()) {
            player.sendMessage(tm.prefix()
                    .append(Component.text("인벤토리에 빈 공간이 없어 팀 나침반을 소환할 수 없습니다.", NamedTextColor.RED)));
            return;
        }

        if (opSpec) {
            player.sendMessage(tm.prefix()
                    .append(Component.text("[OP 관전] 전체 팀 추적 나침반을 소환했습니다! ", NamedTextColor.GOLD))
                    .append(Component.text("F키(순환) / 우클릭(빠른선택)", NamedTextColor.YELLOW)));
        } else {
            player.sendMessage(tm.prefix()
                    .append(Component.text("팀 나침반을 소환했습니다! ", NamedTextColor.GREEN))
                    .append(Component.text("F키(전환) / 우클릭(빠른선택) / Shift+우클릭(SOS 핑)", NamedTextColor.YELLOW)));
        }
    }

    public boolean reclaimCompassIfNeeded(Player player, boolean notify) {
        if (player == null) return false;
        TeamManager tm = plugin.getTeamManager();
        if (tm.isOpSpectator(player)) return false;

        boolean removed = false;
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isTeamCompass(item)) {
                inv.setItem(i, null);
                removed = true;
            }
        }
        if (isTeamCompass(inv.getItemInOffHand())) {
            inv.setItemInOffHand(null);
            removed = true;
        }
        if (isTeamCompass(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
            removed = true;
        }

        if (removed) {
            player.updateInventory();
            if (notify) {
                player.sendMessage(tm.prefix()
                        .append(Component.text("소속 팀이 없어 팀 나침반이 자동으로 회수되었습니다.", NamedTextColor.YELLOW)));
            }
        }
        return removed;
    }

    public void resetTarget(UUID uuid) {
        activeTargets.remove(uuid);
    }

    public TrackingTarget getActiveTarget(UUID uuid) {
        return activeTargets.get(uuid);
    }

    public void selectPlayerTarget(Player viewer, UUID targetId) {
        activeTargets.put(viewer.getUniqueId(), TrackingTarget.player(targetId));
        updatePlayerTracking(viewer, true);
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
    }

    public void selectDeathTarget(Player viewer, UUID deadPlayerId) {
        DeathRecord rec = deathRecords.get(deadPlayerId);
        if (rec == null || rec.isExpired()) {
            deathRecords.remove(deadPlayerId);
            viewer.sendMessage(plugin.getTeamManager().prefix()
                    .append(Component.text("해당 사망 위치 추적 시간이 만료되었습니다.", NamedTextColor.RED)));
            return;
        }
        activeTargets.put(viewer.getUniqueId(), TrackingTarget.death(deadPlayerId));
        updatePlayerTracking(viewer, true);
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.2f);
    }

    public void selectSosTarget(Player viewer, String teamId) {
        SosPingRecord rec = teamSosPings.get(teamId);
        if (rec == null || rec.isExpired()) {
            teamSosPings.remove(teamId);
            viewer.sendMessage(plugin.getTeamManager().prefix()
                    .append(Component.text("해당 SOS 위치 핑이 만료되었습니다.", NamedTextColor.RED)));
            return;
        }
        activeTargets.put(viewer.getUniqueId(), TrackingTarget.sos(teamId));
        updatePlayerTracking(viewer, true);
        viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.5f);
    }

    public void recordDeath(Player player) {
        TeamManager tm = plugin.getTeamManager();
        TeamData team = tm.getPlayerTeam(player.getUniqueId());
        if (team == null) return;

        Location loc = player.getLocation();
        long expiresAt = System.currentTimeMillis() + DEATH_TRACK_DURATION_MS;
        DeathRecord record = new DeathRecord(player.getUniqueId(), player.getName(), team.getId(), loc, expiresAt);
        deathRecords.put(player.getUniqueId(), record);

        String coord = String.format("X:%d, Y:%d, Z:%d (%s)",
                loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), formatWorldName(loc.getWorld()));

        Component msg = Component.text("☠ [사망 위치] ", NamedTextColor.RED)
                .append(Component.text(player.getName(), team.getColor().getColor()))
                .append(Component.text("님이 사망했습니다! ", NamedTextColor.WHITE))
                .append(Component.text(coord, NamedTextColor.YELLOW))
                .append(Component.text(" (3분간 나침반 우클릭으로 추적 가능)", NamedTextColor.GRAY));

        tm.notifyTeam(team, msg);
    }

    public List<DeathRecord> getVisibleDeathRecords(Player viewer) {
        cleanupExpiredRecords();
        TeamManager tm = plugin.getTeamManager();
        boolean opSpec = tm.isOpSpectator(viewer);
        TeamData myTeam = tm.getPlayerTeam(viewer.getUniqueId());

        List<DeathRecord> result = new ArrayList<>();
        for (DeathRecord rec : deathRecords.values()) {
            if (rec.isExpired()) continue;
            if (opSpec || (myTeam != null && myTeam.getId().equals(rec.teamId))) {
                result.add(rec);
            }
        }
        result.sort(Comparator.comparingLong(r -> -r.expiresAt));
        return result;
    }

    public long getSosCooldownRemainingSeconds(UUID playerId) {
        if (playerId == null) return 0L;
        long now = System.currentTimeMillis();
        long last = sosCooldowns.getOrDefault(playerId, 0L);
        long remMs = SOS_COOLDOWN_MS - (now - last);
        if (remMs <= 0L) {
            return 0L;
        }
        return (remMs + 999L) / 1000L;
    }

    public boolean isSosOnCooldown(UUID playerId) {
        return getSosCooldownRemainingSeconds(playerId) > 0L;
    }

    public void notifySosCooldown(Player player) {
        long waitSec = getSosCooldownRemainingSeconds(player.getUniqueId());
        if (waitSec <= 0L) return;
        Component msg = Component.text("⏳ SOS 핑 쿨타임 중입니다! " + waitSec + "초 뒤에 다시 사용할 수 있습니다.", NamedTextColor.RED);
        player.sendMessage(plugin.getTeamManager().prefix().append(msg));
        player.sendActionBar(msg);
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
    }

    public void triggerSosPing(Player sender) {
        TeamManager tm = plugin.getTeamManager();
        TeamData team = tm.getPlayerTeam(sender.getUniqueId());
        if (team == null) {
            sender.sendMessage(tm.prefix().append(Component.text("팀에 소속되어 있어야 SOS 위치 핑을 보낼 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        long waitSec = getSosCooldownRemainingSeconds(sender.getUniqueId());
        if (waitSec > 0L) {
            notifySosCooldown(sender);
            return;
        }

        long now = System.currentTimeMillis();
        sosCooldowns.put(sender.getUniqueId(), now);

        Location loc = sender.getLocation();
        SosPingRecord record = new SosPingRecord(
                sender.getUniqueId(),
                sender.getName(),
                team.getId(),
                team.getColor(),
                loc,
                now + SOS_PING_DURATION_MS
        );
        teamSosPings.put(team.getId(), record);

        String coord = String.format("X:%d, Y:%d, Z:%d", loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        String worldLabel = formatWorldName(loc.getWorld());

        Set<Player> viewers = new HashSet<>();
        for (UUID mId : team.getMembers()) {
            Player member = Bukkit.getPlayer(mId);
            if (member != null && member.isOnline()) {
                viewers.add(member);
            }
        }
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (tm.isOpSpectator(online)) {
                viewers.add(online);
            }
        }

        for (Player viewer : viewers) {
            String distStr = viewer.getWorld().equals(loc.getWorld())
                    ? "거리 " + Math.round(viewer.getLocation().distance(loc)) + "m"
                    : worldLabel;

            Component alert = Component.text("⚠ [SOS 핑] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("[" + team.getName() + "] ", team.getColor().getColor()).decoration(TextDecoration.BOLD, false))
                    .append(Component.text(sender.getName(), NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                    .append(Component.text("님이 위치를 호출했습니다! ", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false))
                    .append(Component.text("(" + coord + " | " + distStr + ")", NamedTextColor.AQUA).decoration(TextDecoration.BOLD, false));

            viewer.sendMessage(alert);
            viewer.playSound(viewer.getLocation(), Sound.BLOCK_BELL_USE, 0.9f, 1.4f);
        }

        Particle.DustOptions dust = new Particle.DustOptions(team.getColor().getBukkitColor(), 1.8f);
        final Location pingBase = loc.clone();
        final String pingTeamId = team.getId();
        final int[] ticks = {0};

        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (ticks[0] >= 20 || pingBase.getWorld() == null) {
                task.cancel();
                return;
            }
            ticks[0]++;

            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.getWorld().equals(pingBase.getWorld())) continue;
                TeamData viewerTeam = tm.getPlayerTeam(online.getUniqueId());
                boolean canSee = tm.isOpSpectator(online)
                        || (viewerTeam != null && viewerTeam.getId().equals(pingTeamId));
                if (!canSee) continue;

                for (double y = 0.3; y <= 14.0; y += 0.9) {
                    online.spawnParticle(Particle.DUST,
                            pingBase.getX(), pingBase.getY() + y, pingBase.getZ(),
                            2, 0.15, 0.1, 0.15, 0, dust);
                }
            }
        }, 0L, 5L);
    }

    public List<SosPingRecord> getVisibleSosPings(Player viewer) {
        cleanupExpiredRecords();
        TeamManager tm = plugin.getTeamManager();
        boolean opSpec = tm.isOpSpectator(viewer);
        TeamData myTeam = tm.getPlayerTeam(viewer.getUniqueId());

        List<SosPingRecord> list = new ArrayList<>();
        for (SosPingRecord rec : teamSosPings.values()) {
            if (rec.isExpired()) continue;
            if (opSpec || (myTeam != null && myTeam.getId().equals(rec.teamId))) {
                list.add(rec);
            }
        }
        list.sort(Comparator.comparingLong(r -> -r.expiresAt));
        return list;
    }

    private void cleanupExpiredRecords() {
        deathRecords.entrySet().removeIf(e -> e.getValue().isExpired());
        teamSosPings.entrySet().removeIf(e -> e.getValue().isExpired());
    }

    public List<UUID> getTrackablePlayers(Player viewer) {
        TeamManager tm = plugin.getTeamManager();
        List<UUID> result = new ArrayList<>();

        if (tm.isOpSpectator(viewer)) {
            List<Player> candidates = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (online.getUniqueId().equals(viewer.getUniqueId())) continue;
                if (tm.hasTeam(online.getUniqueId())) {
                    candidates.add(online);
                }
            }
            if (candidates.isEmpty()) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!online.getUniqueId().equals(viewer.getUniqueId())) {
                        candidates.add(online);
                    }
                }
            }
            candidates.sort(Comparator.comparing((Player p) -> {
                TeamData td = tm.getPlayerTeam(p.getUniqueId());
                return td != null ? td.getName() : "~~~";
            }, String.CASE_INSENSITIVE_ORDER).thenComparing(Player::getName, String.CASE_INSENSITIVE_ORDER));

            for (Player p : candidates) {
                result.add(p.getUniqueId());
            }
            return result;
        }

        TeamData team = tm.getPlayerTeam(viewer.getUniqueId());
        if (team == null) return result;
        for (UUID memberId : team.getMembers()) {
            if (!memberId.equals(viewer.getUniqueId())) {
                result.add(memberId);
            }
        }
        return result;
    }

    public void cycleTarget(Player player) {
        TeamManager tm = plugin.getTeamManager();
        boolean opSpec = tm.isOpSpectator(player);
        TeamData team = tm.getPlayerTeam(player.getUniqueId());

        if (team == null && !opSpec) {
            player.sendActionBar(Component.text("[팀 나침반] 소속된 팀이 없습니다.", NamedTextColor.RED));
            return;
        }

        List<UUID> candidates = getTrackablePlayers(player);
        if (candidates.isEmpty()) {
            player.sendActionBar(Component.text(opSpec
                    ? "[OP 나침반] 추적할 플레이어가 없습니다."
                    : "[팀 나침반] 추적할 다른 팀원이 없습니다.", NamedTextColor.YELLOW));
            return;
        }

        TrackingTarget current = activeTargets.get(player.getUniqueId());
        int nextIndex = 0;
        if (current != null && current.type == TargetType.PLAYER && current.targetPlayerId != null) {
            int idx = candidates.indexOf(current.targetPlayerId);
            if (idx >= 0) {
                nextIndex = (idx + 1) % candidates.size();
            }
        }

        activeTargets.put(player.getUniqueId(), TrackingTarget.player(candidates.get(nextIndex)));
        updatePlayerTracking(player, true);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
    }

    public void tickAllPlayers() {
        compassTickCounter++;
        boolean periodicLodestone = (compassTickCounter % 4 == 0); // 4 * 5틱 = 1초마다 네더/엔드 나침반 갱신
        cleanupExpiredRecords();
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean holding = isTeamCompass(player.getInventory().getItemInMainHand())
                    || isTeamCompass(player.getInventory().getItemInOffHand());
            if (holding) {
                updatePlayerTracking(player, periodicLodestone);
            }
        }
    }

    public void updatePlayerTracking(Player player, boolean forceLodestoneUpdate) {
        TeamManager tm = plugin.getTeamManager();
        boolean opSpec = tm.isOpSpectator(player);
        TeamData myTeam = tm.getPlayerTeam(player.getUniqueId());

        if (myTeam == null && !opSpec) {
            player.sendActionBar(Component.text("[팀 나침반] 소속된 팀이 없습니다.", NamedTextColor.RED));
            return;
        }

        TrackingTarget current = activeTargets.get(player.getUniqueId());

        if (current != null && current.type == TargetType.DEATH_LOCATION) {
            DeathRecord rec = deathRecords.get(current.targetPlayerId);
            if (rec == null || rec.isExpired() || (!opSpec && (myTeam == null || !myTeam.getId().equals(rec.teamId)))) {
                activeTargets.remove(player.getUniqueId());
                player.sendActionBar(Component.text("[팀 나침반] 사망 위치 추적이 만료되어 팀원 추적으로 복귀합니다.", NamedTextColor.YELLOW));
                return;
            }
            pointCompassToLocation(player, rec.location, forceLodestoneUpdate);
            sendLocationActionBar(player, "☠ 사망위치: " + rec.playerName, NamedTextColor.RED, rec.location, rec.getRemainingSeconds());
            return;
        }

        if (current != null && current.type == TargetType.SOS_PING) {
            SosPingRecord rec = teamSosPings.get(current.teamId);
            if (rec == null || rec.isExpired() || (!opSpec && (myTeam == null || !myTeam.getId().equals(rec.teamId)))) {
                activeTargets.remove(player.getUniqueId());
                player.sendActionBar(Component.text("[팀 나침반] SOS 핑 추적이 만료되었습니다.", NamedTextColor.YELLOW));
                return;
            }
            pointCompassToLocation(player, rec.location, forceLodestoneUpdate);
            sendLocationActionBar(player, "⚠ SOS: " + rec.senderName, NamedTextColor.GOLD, rec.location, rec.getRemainingSeconds());
            return;
        }

        List<UUID> candidates = getTrackablePlayers(player);
        if (candidates.isEmpty()) {
            player.sendActionBar(Component.text(opSpec
                    ? "[OP 나침반] 추적할 플레이어가 없습니다."
                    : "[팀 나침반] 다른 팀원이 없습니다.", NamedTextColor.YELLOW));
            return;
        }

        UUID targetId = (current != null && current.type == TargetType.PLAYER && candidates.contains(current.targetPlayerId))
                ? current.targetPlayerId
                : candidates.getFirst();

        if (current == null || !targetId.equals(current.targetPlayerId)) {
            activeTargets.put(player.getUniqueId(), TrackingTarget.player(targetId));
        }

        int displayNum = candidates.indexOf(targetId) + 1;
        int total = candidates.size();
        Player target = Bukkit.getPlayer(targetId);
        TeamData targetTeam = tm.getPlayerTeam(targetId);
        NamedTextColor nameColor = targetTeam != null ? targetTeam.getColor().getColor() : NamedTextColor.WHITE;
        String header = opSpec ? "[OP 관전] " : "[팀 나침반] ";
        String teamPrefix = (opSpec && targetTeam != null) ? "[" + targetTeam.getName() + "] " : "";

        if (target == null || !target.isOnline()) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(targetId);
            String name = op.getName() != null ? op.getName() : "알 수 없음";
            player.sendActionBar(Component.text(header, opSpec ? NamedTextColor.GOLD : NamedTextColor.AQUA)
                    .append(Component.text(displayNum + "번 (" + displayNum + "/" + total + "): ", NamedTextColor.GRAY))
                    .append(Component.text(teamPrefix + name + " (오프라인)", NamedTextColor.RED)));
            return;
        }

        if (!player.getWorld().equals(target.getWorld())) {
            player.sendActionBar(Component.text(header, opSpec ? NamedTextColor.GOLD : NamedTextColor.AQUA)
                    .append(Component.text(displayNum + "번 (" + displayNum + "/" + total + "): ", NamedTextColor.GRAY))
                    .append(Component.text(teamPrefix + target.getName() + " (" + formatWorldName(target.getWorld()) + ")", NamedTextColor.YELLOW)));
            return;
        }

        Location targetLoc = target.getLocation();
        int distance = (int) Math.round(player.getLocation().distance(targetLoc));
        pointCompassToLocation(player, targetLoc, forceLodestoneUpdate);

        player.sendActionBar(
                Component.text(header, opSpec ? NamedTextColor.GOLD : NamedTextColor.AQUA)
                        .append(Component.text(displayNum + "/" + total + " ", NamedTextColor.GRAY))
                        .append(Component.text(teamPrefix + target.getName(), nameColor))
                        .append(Component.text(" | " + distance + "m", NamedTextColor.WHITE))
                        .append(Component.text(" [F:전환 | 우클릭:선택]", NamedTextColor.DARK_GRAY))
        );
    }

    private void sendLocationActionBar(Player player, String title, NamedTextColor color, Location loc, long remainingSec) {
        if (!player.getWorld().equals(loc.getWorld())) {
            player.sendActionBar(Component.text("[" + title + "] ", color)
                    .append(Component.text(formatWorldName(loc.getWorld()) + " ", NamedTextColor.YELLOW))
                    .append(Component.text("(" + remainingSec + "초 남음)", NamedTextColor.GRAY)));
            return;
        }
        int dist = (int) Math.round(player.getLocation().distance(loc));
        player.sendActionBar(Component.text("[" + title + "] ", color)
                .append(Component.text("거리: " + dist + "m ", NamedTextColor.WHITE))
                .append(Component.text("(" + remainingSec + "초 남음)", NamedTextColor.GRAY))
                .append(Component.text(" [F:팀원복귀]", NamedTextColor.DARK_GRAY)));
    }

    private void pointCompassToLocation(Player player, Location targetLoc, boolean forceLodestoneUpdate) {
        if (targetLoc.getWorld() == null || !player.getWorld().equals(targetLoc.getWorld())) return;

        if (player.getWorld().getEnvironment() == World.Environment.NORMAL) {
            player.setCompassTarget(targetLoc);
            clearLodestoneIfNeeded(player);
        } else if (forceLodestoneUpdate) {
            applyLodestoneTarget(player, targetLoc);
        }
    }

    private void clearLodestoneIfNeeded(Player player) {
        ItemStack hand = isTeamCompass(player.getInventory().getItemInMainHand())
                ? player.getInventory().getItemInMainHand()
                : player.getInventory().getItemInOffHand();
        if (!isTeamCompass(hand)) return;
        if (hand.getItemMeta() instanceof CompassMeta cm && cm.hasLodestone()) {
            cm.setLodestone(null);
            hand.setItemMeta(cm);
        }
    }

    private void applyLodestoneTarget(Player player, Location loc) {
        ItemStack hand = isTeamCompass(player.getInventory().getItemInMainHand())
                ? player.getInventory().getItemInMainHand()
                : player.getInventory().getItemInOffHand();
        if (!isTeamCompass(hand)) return;
        if (hand.getItemMeta() instanceof CompassMeta cm) {
            cm.setLodestoneTracked(false);
            cm.setLodestone(loc);
            hand.setItemMeta(cm);
        }
    }

    public static String formatWorldName(World world) {
        if (world == null) return "알 수 없음";
        return switch (world.getEnvironment()) {
            case NORMAL -> "오버월드";
            case NETHER -> "네더";
            case THE_END -> "엔드";
            default -> world.getName();
        };
    }
}
