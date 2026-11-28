package com.kaiser.teamplugin;

import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TeamListener implements Listener {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final Set<PotionEffectType> HARMFUL_POTION_EFFECTS = Set.of(
            PotionEffectType.POISON,
            PotionEffectType.WITHER,
            PotionEffectType.INSTANT_DAMAGE,
            PotionEffectType.SLOWNESS,
            PotionEffectType.WEAKNESS,
            PotionEffectType.BLINDNESS,
            PotionEffectType.HUNGER,
            PotionEffectType.NAUSEA,
            PotionEffectType.MINING_FATIGUE
    );

    private final TeamPlugin plugin;
    private final TeamManager manager;
    private final CompassManager compassManager;
    private final Map<UUID, Long> rightClickCooldowns = new ConcurrentHashMap<>();

    public TeamListener(TeamPlugin plugin, TeamManager manager, CompassManager compassManager) {
        this.plugin = plugin;
        this.manager = manager;
        this.compassManager = compassManager;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        manager.syncPlayerVisuals(player);
        plugin.getEspManager().registerPlayer(player);

        if (!manager.hasTeam(player.getUniqueId()) && !manager.isOpSpectator(player)) {
            compassManager.reclaimCompassIfNeeded(player, false);
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().refreshForPlayer(player), 2L);

        // 자동 원거리 스폰: 최초 접속 플레이어를 기존 플레이어들과 엄청 멀리 떨어진 안전 지대로 분산
        WorldControlManager wcm = plugin.getWorldControlManager();
        if (wcm != null && wcm.isAutoSpreadEnabled() && !player.hasPlayedBefore() && !manager.isOpSpectator(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    wcm.spreadSinglePlayer(player, true);
                }
            }, 4L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.getEspManager().unregisterPlayer(event.getPlayer());
        rightClickCooldowns.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        WorldControlManager wcm = plugin.getWorldControlManager();
        if (wcm != null && wcm.isAutoSpreadEnabled() && !event.isBedSpawn() && !event.isAnchorSpawn()
                && !manager.isOpSpectator(player)) {
            org.bukkit.Location assigned = wcm.getAssignedSpawn(player.getUniqueId());
            if (assigned != null) {
                event.setRespawnLocation(assigned);
            } else {
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline()) {
                        wcm.spreadSinglePlayer(player, true);
                    }
                }, 3L);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            manager.syncPlayerVisuals(player);
            plugin.getEspManager().refreshForPlayer(player);
        }, 2L);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().refreshForPlayer(player), 2L);
    }

    @EventHandler
    public void onTrackEntity(PlayerTrackEntityEvent event) {
        if (event.getEntity() instanceof Player target) {
            Player viewer = event.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.getEspManager().updateGlow(viewer, target), 1L);
        }
    }

    /**
     * 아군 공격 방지 (팀 설정 패널에서 팀별 ON/OFF 가능)
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;

        Player attacker = resolveAttacker(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) return;

        if (manager.areSameTeam(attacker.getUniqueId(), victim.getUniqueId())) {
            TeamData team = manager.getPlayerTeam(victim.getUniqueId());
            if (team != null && team.isFriendlyFireProtected()) {
                event.setCancelled(true);
            }
        }
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player p) return p;
        if (damager instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Player p) return p;
        return null;
    }

    /**
     * 해로운 투척 포션(독, 위더, 고통, 나약함 등)에 대한 아군 공격 방지
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionSplash(PotionSplashEvent event) {
        if (!(event.getPotion().getShooter() instanceof Player thrower)) return;

        boolean hasHarmful = false;
        for (PotionEffect effect : event.getPotion().getEffects()) {
            if (HARMFUL_POTION_EFFECTS.contains(effect.getType())) {
                hasHarmful = true;
                break;
            }
        }
        if (!hasHarmful) return;

        TeamData team = manager.getPlayerTeam(thrower.getUniqueId());
        if (team == null || !team.isFriendlyFireProtected()) return;

        for (LivingEntity affected : event.getAffectedEntities()) {
            if (affected instanceof Player victim
                    && !victim.getUniqueId().equals(thrower.getUniqueId())
                    && manager.areSameTeam(thrower.getUniqueId(), victim.getUniqueId())) {
                event.setIntensity(victim, 0.0);
            }
        }
    }

    /**
     * 팀 전용 채팅 처리 (!메시지 또는 팀 채팅 모드 ON)
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        String plain = PlainTextComponentSerializer.plainText().serialize(event.message());

        boolean prefixTeamChat = plain.startsWith("!") && plain.length() > 1;
        boolean modeTeamChat = manager.isTeamChatEnabled(player.getUniqueId());

        if (!prefixTeamChat && !modeTeamChat) return;

        if (!manager.hasTeam(player.getUniqueId())) {
            if (modeTeamChat) {
                manager.toggleTeamChat(player.getUniqueId());
            }
            return;
        }

        String textToSend = prefixTeamChat ? plain.substring(1).trim() : plain;
        if (textToSend.isEmpty()) return;

        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> manager.sendTeamChatMessage(player, textToSend));
    }

    /**
     * 팀 나침반을 손에 들고 F키 누르면 추적 대상 순환 전환
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        if (compassManager.isTeamCompass(event.getMainHandItem())
                || compassManager.isTeamCompass(event.getOffHandItem())) {
            event.setCancelled(true);
            compassManager.cycleTarget(event.getPlayer());
        }
    }

    /**
     * 팀 나침반 우클릭 / Shift+우클릭 / 타용도 블록 차단
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!compassManager.isTeamCompass(event.getItem())) return;

        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        Block block = event.getClickedBlock();

        if (block != null) {
            Material type = block.getType();
            if (type == Material.LODESTONE || type == Material.DECORATED_POT || type == Material.CHISELED_BOOKSHELF || type.name().endsWith("SHELF")) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("팀 나침반은 다른 용도로 사용할 수 없습니다!", NamedTextColor.RED));
                return;
            }
        }

        if (event.getHand() == EquipmentSlot.OFF_HAND
                && compassManager.isTeamCompass(player.getInventory().getItemInMainHand())) {
            return;
        }

        if (!player.isSneaking() && action == Action.RIGHT_CLICK_BLOCK && block != null && block.getType().isInteractable()) {
            return;
        }

        long now = System.currentTimeMillis();
        long last = rightClickCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 250L) {
            event.setCancelled(true);
            return;
        }
        rightClickCooldowns.put(player.getUniqueId(), now);

        event.setCancelled(true);

        if (player.isSneaking()) {
            compassManager.triggerSosPing(player);
        } else {
            plugin.getDialogUI().openCompassTargetDialog(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (compassManager.isTeamCompass(event.getItemDrop().getItemStack())) {
            event.getItemDrop().remove();
            event.getPlayer().sendMessage(manager.prefix()
                    .append(Component.text("팀 나침반이 소멸되었습니다. 필요할 때 /team compass로 다시 소환하세요.", NamedTextColor.YELLOW)));
        }
    }

    /**
     * 사망 시:
     * 1) 팀 나침반 드롭 방지 (소멸)
     * 2) 3분간 사망 위치 임시 추적 기록 및 팀원 알림
     * 3) 적 팀원을 처치한 경우 해당 적 팀원의 플레이어 머리 드롭!
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        event.getDrops().removeIf(compassManager::isTeamCompass);
        compassManager.recordDeath(victim);

        if (!manager.isEnemyHeadDropEnabled()) return;

        Player killer = victim.getKiller();
        if (killer == null || killer.getUniqueId().equals(victim.getUniqueId())) return;

        if (manager.areEnemyTeams(killer.getUniqueId(), victim.getUniqueId())) {
            TeamData victimTeam = manager.getPlayerTeam(victim.getUniqueId());
            TeamData killerTeam = manager.getPlayerTeam(killer.getUniqueId());
            if (victimTeam == null || killerTeam == null) return;

            ItemStack head = createEnemyHead(victim, victimTeam, killer, killerTeam);
            if (event.getKeepInventory()) {
                victim.getWorld().dropItemNaturally(victim.getLocation(), head);
            } else {
                event.getDrops().add(head);
            }

            killer.sendMessage(manager.prefix()
                    .append(Component.text("💀 적 팀원 ", NamedTextColor.GOLD))
                    .append(Component.text("[" + victimTeam.getName() + "] " + victim.getName(), victimTeam.getColor().getColor()))
                    .append(Component.text("님을 처치하여 머리를 떨어뜨렸습니다!", NamedTextColor.YELLOW)));
            killer.playSound(killer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.2f);
        }
    }

    private ItemStack createEnemyHead(Player victim, TeamData victimTeam, Player killer, TeamData killerTeam) {
        ItemStack head = new ItemStack(Material.PLAYER_HEAD, 1);
        if (head.getItemMeta() instanceof SkullMeta meta) {
            meta.setPlayerProfile(victim.getPlayerProfile());
            meta.displayName(
                    Component.text("[" + victimTeam.getName() + "] ", victimTeam.getColor().getColor())
                            .append(Component.text(victim.getName() + "의 머리", NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false)
            );
            String timeStr = LocalDateTime.now().format(TIME_FMT);
            meta.lore(List.of(
                    Component.text("• 소속 팀: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + victimTeam.getName() + "]", victimTeam.getColor().getColor()))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• 처치자: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + killerTeam.getName() + "] ", killerTeam.getColor().getColor()))
                            .append(Component.text(killer.getName(), NamedTextColor.WHITE))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• 처치 일시: " + timeStr, NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)
            ));
            head.setItemMeta(meta);
        }
        return head;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (compassManager.isTeamCompass(event.getItem().getItemStack())) {
            event.setCancelled(true);
            event.getItem().remove();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        ItemStack hotbar = (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0)
                ? player.getInventory().getItem(event.getHotbarButton())
                : null;
        ItemStack offhand = (event.getClick() == ClickType.SWAP_OFFHAND)
                ? player.getInventory().getItemInOffHand()
                : null;

        boolean involvesCompass = compassManager.isTeamCompass(current)
                || compassManager.isTeamCompass(cursor)
                || compassManager.isTeamCompass(hotbar)
                || compassManager.isTeamCompass(offhand);

        if (!involvesCompass) return;

        if ((current != null && isBundle(current.getType())) || (cursor != null && isBundle(cursor.getType()))) {
            event.setCancelled(true);
            return;
        }

        Inventory top = event.getView().getTopInventory();
        InventoryType topType = top.getType();

        if (topType != InventoryType.CRAFTING && topType != InventoryType.PLAYER) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("팀 나침반은 상자나 다른 공간에 넣을 수 없습니다!", NamedTextColor.RED));
            return;
        }

        if (topType == InventoryType.CRAFTING && event.getRawSlot() >= 0 && event.getRawSlot() <= 4) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!compassManager.isTeamCompass(event.getOldCursor())) return;

        Inventory top = event.getView().getTopInventory();
        InventoryType topType = top.getType();

        if (topType != InventoryType.CRAFTING && topType != InventoryType.PLAYER) {
            event.setCancelled(true);
            return;
        }

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < top.getSize()) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (compassManager.isTeamCompass(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (compassManager.isTeamCompass(item)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnvil(PrepareAnvilEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isTeamCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGrindstone(PrepareGrindstoneEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isTeamCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (compassManager.isTeamCompass(item)) {
                event.setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player p = event.getPlayer();
        boolean holdingCompass = compassManager.isTeamCompass(p.getInventory().getItemInMainHand())
                || compassManager.isTeamCompass(p.getInventory().getItemInOffHand());
        if (!holdingCompass) return;

        Entity target = event.getRightClicked();
        if (target instanceof ItemFrame || target instanceof ArmorStand || target instanceof Allay) {
            event.setCancelled(true);
            p.sendActionBar(Component.text("팀 나침반은 거치하거나 줄 수 없습니다!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteractAtEntity(PlayerInteractAtEntityEvent event) {
        Player p = event.getPlayer();
        boolean holdingCompass = compassManager.isTeamCompass(p.getInventory().getItemInMainHand())
                || compassManager.isTeamCompass(p.getInventory().getItemInOffHand());
        if (!holdingCompass) return;

        if (event.getRightClicked() instanceof ArmorStand) {
            event.setCancelled(true);
        }
    }

    private boolean isBundle(Material mat) {
        return mat.name().endsWith("BUNDLE");
    }
}
