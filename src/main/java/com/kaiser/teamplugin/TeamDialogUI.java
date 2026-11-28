package com.kaiser.teamplugin;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@SuppressWarnings("UnstableApiUsage")
public class TeamDialogUI {
    private final TeamPlugin plugin;
    private final TeamManager manager;

    public TeamDialogUI(TeamPlugin plugin, TeamManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    private ClickCallback.Options oneUse() {
        return ClickCallback.Options.builder().uses(1).build();
    }

    private void runNextTick(Runnable task) {
        Bukkit.getScheduler().runTask(plugin, task);
    }

    private Component onOffTag(boolean enabled) {
        return Component.text(enabled ? "[ON]" : "[OFF]", enabled ? NamedTextColor.GREEN : NamedTextColor.RED);
    }

    /**
     * 통합 팀 패널 (/team 또는 /team panel)
     */
    public void openTeamPanel(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        TeamData pendingInvite = manager.getPendingInvite(player.getUniqueId());
        boolean opSpec = manager.isOpSpectator(player);

        List<DialogBody> bodies = new ArrayList<>();
        List<ActionButton> actions = new ArrayList<>();

        if (team == null) {
            bodies.add(DialogBody.plainMessage(Component.text("현재 소속된 팀이 없습니다. 팀을 생성하거나, 초대 수락 / 입장 요청으로 합류하세요.", NamedTextColor.GRAY)));
            bodies.add(DialogBody.plainMessage(
                    Component.text("적 머리 드롭: ", NamedTextColor.GRAY)
                            .append(onOffTag(manager.isEnemyHeadDropEnabled()))
                            .append(Component.text("  |  서버 팀 고정: ", NamedTextColor.GRAY))
                            .append(onOffTag(manager.isServerTeamLocked()))
            ));

            if (player.isOp()) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("[OP] 전체 팀 관전 모드: ", NamedTextColor.GOLD)
                                .append(onOffTag(opSpec))
                ));
            }

            if (pendingInvite != null) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("✉ 받은 팀 초대: ", NamedTextColor.YELLOW)
                                .append(Component.text("[" + pendingInvite.getName() + "] ", pendingInvite.getColor().getColor()))
                                .append(Component.text("(" + pendingInvite.getMembers().size() + "/" + pendingInvite.getMaxMembers() + "명)", NamedTextColor.GRAY))
                ));
                actions.add(ActionButton.builder(Component.text("✔ 초대 수락하기", NamedTextColor.GREEN))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> acceptInviteAction(p));
                            }
                        }, oneUse()))
                        .build());
            }

            actions.add(ActionButton.builder(Component.text("➕ 새 팀 생성", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openCreateDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openSendJoinRequestDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamListDialog(p));
                        }
                    }, oneUse()))
                    .build());

            if (player.isOp() && opSpec) {
                actions.add(ActionButton.builder(Component.text("🧭 [OP] 관전 나침반 소환", NamedTextColor.GOLD))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> plugin.getCompassManager().summonCompass(p));
                            }
                        }, oneUse()))
                        .build());
                actions.add(ActionButton.builder(Component.text("🎯 [OP] 타겟 빠른 선택", NamedTextColor.YELLOW))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> openCompassTargetDialog(p));
                            }
                        }, oneUse()))
                        .build());
            }
        } else {
            boolean espActive = plugin.getEspManager().isActive();
            boolean espOn = manager.isEspEnabled(player.getUniqueId());
            boolean chatOn = manager.isTeamChatEnabled(player.getUniqueId());
            boolean isOpen = team.isOpen();
            boolean ffProtected = team.isFriendlyFireProtected();
            boolean isLeaderOrOp = team.getLeader().equals(player.getUniqueId()) || player.isOp();
            List<UUID> joinRequests = manager.getJoinRequests(team);

            bodies.add(DialogBody.plainMessage(
                    Component.text("팀: ", NamedTextColor.GRAY)
                            .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                            .append(Component.text(" (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명"
                                    + (team.getLeader().equals(player.getUniqueId()) ? " · 팀장" : "") + ")  |  ", NamedTextColor.WHITE))
                            .append(Component.text(isOpen ? "🔓 요청허용" : "🔒 초대전용", isOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
            ));
            bodies.add(DialogBody.plainMessage(
                    Component.text("아군보호: ", NamedTextColor.GRAY).append(onOffTag(ffProtected))
                            .append(Component.text("  |  아군 ESP: ", NamedTextColor.GRAY))
                            .append(!espActive ? Component.text("[PE필요]", NamedTextColor.RED) : onOffTag(espOn))
                            .append(Component.text("  |  팀채팅: ", NamedTextColor.GRAY)).append(onOffTag(chatOn))
            ));

            if (isLeaderOrOp && !joinRequests.isEmpty()) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("📩 대기 중인 팀 입장 요청: ", NamedTextColor.YELLOW)
                                .append(Component.text(joinRequests.size() + "건", NamedTextColor.GREEN))
                ));
            }

            if (pendingInvite != null) {
                bodies.add(DialogBody.plainMessage(
                        Component.text("✉ 받은 팀 초대: ", NamedTextColor.YELLOW)
                                .append(Component.text("[" + pendingInvite.getName() + "]", pendingInvite.getColor().getColor()))
                ));
                actions.add(ActionButton.builder(Component.text("✔ 받은 초대 수락", NamedTextColor.GREEN))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> acceptInviteAction(p));
                            }
                        }, oneUse()))
                        .build());
            }

            if (isLeaderOrOp) {
                Component reqLabel = joinRequests.isEmpty()
                        ? Component.text("📩 입장 요청 관리 (0)", NamedTextColor.GRAY)
                        : Component.text("📩 입장 요청 관리 (" + joinRequests.size() + ")", NamedTextColor.GREEN);
                actions.add(ActionButton.builder(reqLabel)
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> openManageJoinRequestsDialog(p));
                            }
                        }, oneUse()))
                        .build());
            }

            // --- 핵심 유틸리티 ---
            actions.add(ActionButton.builder(Component.text("🧭 팀 나침반 소환", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> plugin.getCompassManager().summonCompass(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("🎯 타겟 빠른 선택", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openCompassTargetDialog(p));
                        }
                    }, oneUse()))
                    .build());

            long sosCooldown = plugin.getCompassManager().getSosCooldownRemainingSeconds(player.getUniqueId());
            if (sosCooldown > 0L) {
                actions.add(ActionButton.builder(Component.text("⏳ SOS 쿨타임 (" + sosCooldown + "초)", NamedTextColor.GRAY))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> {
                                    if (plugin.getCompassManager().isSosOnCooldown(p.getUniqueId())) {
                                        plugin.getCompassManager().notifySosCooldown(p);
                                        openTeamPanel(p);
                                    } else {
                                        plugin.getCompassManager().triggerSosPing(p);
                                    }
                                });
                            }
                        }, oneUse()))
                        .build());
            } else {
                actions.add(ActionButton.builder(Component.text("⚠ SOS 위치 핑 보내기", NamedTextColor.GOLD))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> plugin.getCompassManager().triggerSosPing(p));
                            }
                        }, oneUse()))
                        .build());
            }

            actions.add(ActionButton.builder(Component.text("✉ 팀원 초대", NamedTextColor.GREEN))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openInviteDialog(p));
                        }
                    }, oneUse()))
                    .build());

            // --- 개인 ON/OFF 스위치 ---
            actions.add(ActionButton.builder(
                    Component.text("👁 아군 ESP: ", NamedTextColor.WHITE).append(onOffTag(espOn)))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (!plugin.getEspManager().isActive()) {
                                    p.sendMessage(manager.prefix().append(Component.text("아군 전용 ESP를 쓰려면 서버 plugins 폴더에 PacketEvents를 설치해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                                boolean enabled = manager.toggleEsp(p.getUniqueId());
                                p.sendMessage(manager.prefix().append(Component.text("아군 전용 ESP: " + (enabled ? "ON" : "OFF"), enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(
                    Component.text("💬 팀 채팅: ", NamedTextColor.WHITE).append(onOffTag(chatOn)))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                boolean enabled = manager.toggleTeamChat(p.getUniqueId());
                                p.sendMessage(manager.prefix().append(Component.text(
                                        enabled ? "팀 전용 채팅: ON (일반 채팅이 팀원에게만 전송됩니다)"
                                                : "팀 전용 채팅: OFF (!메시지로 한 줄 전송 가능)",
                                        enabled ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            // --- 설정 / 목록 / 다른 팀 입장 요청 / 탈퇴 ---
            actions.add(ActionButton.builder(Component.text("⚙ 팀 설정 패널", NamedTextColor.AQUA))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamSettingsPanel(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTeamListDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("📨 다른 팀 입장 요청", NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openSendJoinRequestDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("🚪 팀 탈퇴", NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                if (manager.isBlockedByServerLock(p)) {
                                    p.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 탈퇴할 수 없습니다.", NamedTextColor.RED)));
                                    return;
                                }
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current != null) {
                                    String name = current.getName();
                                    manager.removePlayerFromCurrentTeam(p.getUniqueId(), true, true);
                                    p.sendMessage(manager.prefix().append(Component.text("'" + name + "' 팀에서 탈퇴했습니다.", NamedTextColor.YELLOW)));
                                }
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        // OP 전용 관리자 패널 진입 버튼
        if (player.isOp()) {
            actions.add(ActionButton.builder(Component.text("👑 OP 관리자 패널", NamedTextColor.GOLD))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openOpAdminPanel(p));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton closeBtn = ActionButton.builder(Component.text("닫기", NamedTextColor.GRAY)).width(120).build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("★ 통합 팀 패널 ★", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(closeBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * ⚙ 팀 설정 패널 (이름, 색깔, 정원 변경, 입장 요청 허용/초대 전용, 아군 보호, 강퇴, 팀장 위임, 해체)
     */
    public void openTeamSettingsPanel(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        boolean isLeaderOrOp = team.getLeader().equals(player.getUniqueId()) || player.isOp();
        boolean isOpen = team.isOpen();
        boolean ffProtected = team.isFriendlyFireProtected();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("팀: ", NamedTextColor.GRAY)
                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                .append(Component.text("  |  정원: ", NamedTextColor.GRAY))
                                .append(Component.text(team.getMembers().size() + "/" + team.getMaxMembers() + "명", NamedTextColor.WHITE))
                                .append(Component.text("  |  색상: ", NamedTextColor.GRAY))
                                .append(Component.text(team.getColor().getKoreanName(), team.getColor().getColor()))
                ),
                DialogBody.plainMessage(
                        Component.text("가입 방식: ", NamedTextColor.GRAY)
                                .append(Component.text(isOpen ? "🔓 입장 요청 허용 (수락 필요)" : "🔒 초대 전용 (초대 수락만)",
                                        isOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
                                .append(Component.text("  |  아군보호: ", NamedTextColor.GRAY))
                                .append(onOffTag(ffProtected))
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(Component.text("✏ 팀 이름 변경", NamedTextColor.YELLOW))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openRenameDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎨 팀 색깔 변경 (ESP)", team.getColor().getColor()))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openColorDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("👥 팀 정원 변경 (" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.AQUA))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openMaxMembersDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text(isOpen ? "🔓 가입방식: " : "🔒 가입방식: ", NamedTextColor.WHITE)
                        .append(Component.text(isOpen ? "[요청허용]" : "[초대전용]", isOpen ? NamedTextColor.GREEN : NamedTextColor.RED)))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 가입 방식을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            boolean nextOpen = !current.isOpen();
                            manager.setTeamOpen(current, nextOpen);
                            manager.notifyTeam(current, Component.text("팀 가입 방식이 ", NamedTextColor.WHITE)
                                    .append(Component.text(nextOpen ? "🔓 입장 요청 허용 (팀장 수락 필요)" : "🔒 초대 전용 (초대 수락만 가능)",
                                            nextOpen ? NamedTextColor.GREEN : NamedTextColor.RED))
                                    .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.WHITE)));
                            openTeamSettingsPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🛡 아군 공격 방지: ", NamedTextColor.WHITE).append(onOffTag(ffProtected)))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 아군 공격 방지 설정을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            boolean next = manager.toggleFriendlyFireProtected(current);
                            manager.notifyTeam(current, Component.text("아군 공격 방지(Friendly Fire 보호)가 ", NamedTextColor.WHITE)
                                    .append(Component.text(next ? "ON (팀원 보호)" : "OFF (팀원 공격 가능)",
                                            next ? NamedTextColor.GREEN : NamedTextColor.RED))
                                    .append(Component.text("(으)로 변경되었습니다.", NamedTextColor.WHITE)));
                            openTeamSettingsPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        if (isLeaderOrOp) {
            actions.add(ActionButton.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openKickDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openTransferLeaderDialog(p));
                        }
                    }, oneUse()))
                    .build());

            actions.add(ActionButton.builder(Component.text("💥 팀 해체", NamedTextColor.DARK_RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> openDisbandConfirmDialog(p));
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("⚙ 팀 설정 패널", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 👥 팀 정원 바꾸기 Dialog
     */
    public void openMaxMembersDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀 정원을 변경할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("정원 변경", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String raw = view.getText("max_members");
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (!current.getLeader().equals(p.getUniqueId()) && !p.isOp()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀장만 팀 정원을 변경할 수 있습니다.", NamedTextColor.RED)));
                                return;
                            }
                            int parsed;
                            try {
                                parsed = Integer.parseInt(raw != null ? raw.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("숫자(" + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + ")를 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (parsed < TeamData.MIN_MAX_MEMBERS || parsed > TeamData.MAX_ALLOWED_MEMBERS) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "명 ~ " + TeamData.MAX_ALLOWED_MEMBERS + "명 사이로 설정해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (parsed < current.getMembers().size()) {
                                p.sendMessage(manager.prefix().append(Component.text("현재 팀원 수(" + current.getMembers().size() + "명)보다 적게 정원을 설정할 수 없습니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.setTeamMaxMembers(current, parsed)) {
                                manager.notifyTeam(current, Component.text("팀 정원이 ", NamedTextColor.WHITE)
                                        .append(Component.text(parsed + "명", NamedTextColor.AQUA))
                                        .append(Component.text("(으)로 변경되었습니다! (현재 " + current.getMembers().size() + "/" + parsed + "명)", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👥 팀 정원 바꾸기", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text("현재 인원 / 정원: ", NamedTextColor.GRAY)
                                                .append(Component.text(team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("새 팀 정원을 입력하세요 (" + team.getMembers().size() + " ~ " + TeamData.MAX_ALLOWED_MEMBERS + "명)", NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("max_members", Component.text("새 팀 정원 (숫자 입력)"))
                                        .initial(String.valueOf(team.getMaxMembers()))
                                        .maxLength(3)
                                        .width(200)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 📨 팀 입장 요청 보내기 Dialog (무단 입장 절대 불가, 요청 후 팀장 수락 필요)
     */
    public void openSendJoinRequestDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 입장 요청을 보낼 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData current = manager.getPlayerTeam(player.getUniqueId());
        List<ActionButton> teamButtons = new ArrayList<>();

        for (TeamData team : manager.getAllTeams()) {
            if (current != null && current.getId().equals(team.getId())) continue;

            String targetTeamId = team.getId();
            boolean locked = !team.isOpen();
            boolean full = team.isFull();
            boolean alreadyReq = manager.hasJoinRequest(team, player.getUniqueId());

            Component badge = locked
                    ? Component.text("🔒 ", NamedTextColor.RED)
                    : (full ? Component.text("[만원] ", NamedTextColor.RED) : Component.text("🔓 ", NamedTextColor.GREEN));

            Component suffix = alreadyReq
                    ? Component.text(" [요청됨]", NamedTextColor.YELLOW)
                    : Component.text(" (" + team.getMembers().size() + "/" + team.getMaxMembers() + ")", NamedTextColor.GRAY);

            Component label = badge
                    .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                    .append(suffix);

            teamButtons.add(ActionButton.builder(label)
                    .width(165)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData target = manager.getTeamById(targetTeamId);
                                if (target == null) {
                                    p.sendMessage(manager.prefix().append(Component.text("해당 팀이 존재하지 않습니다.", NamedTextColor.RED)));
                                    return;
                                }
                                sendJoinRequest(p, target);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (teamButtons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                            .body(List.of(DialogBody.plainMessage(Component.text("입장 요청을 보낼 수 있는 다른 팀이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📨 팀 입장 요청 보내기", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(Component.text("입장 요청을 보낼 팀을 선택하세요. 해당 팀장이 수락해야 합류됩니다. (🔒는 초대 전용)", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(teamButtons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 팀 입장 요청 발송 처리 + 대상 팀장에게 수락/거절 Dialog 팝업
     */
    public void sendJoinRequest(Player requester, TeamData targetTeam) {
        if (manager.isBlockedByServerLock(requester)) {
            requester.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 입장 요청을 보낼 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam == null) {
            requester.sendMessage(manager.prefix().append(Component.text("해당 팀을 찾을 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam.isMember(requester.getUniqueId())) {
            requester.sendMessage(manager.prefix().append(Component.text("이미 해당 팀에 소속되어 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (!targetTeam.isOpen()) {
            requester.sendMessage(manager.prefix().append(Component.text("🔒 '" + targetTeam.getName() + "' 팀은 초대 전용 상태입니다. 팀 초대를 받아 수락해야 입장할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (targetTeam.isFull()) {
            requester.sendMessage(manager.prefix().append(Component.text("'" + targetTeam.getName() + "' 팀의 정원이 가득 찼습니다! (" + targetTeam.getMembers().size() + "/" + targetTeam.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }
        if (!manager.addJoinRequest(targetTeam, requester.getUniqueId())) {
            requester.sendMessage(manager.prefix().append(Component.text("이미 '" + targetTeam.getName() + "' 팀에 입장 요청을 보냈습니다. 팀장의 수락을 기다려주세요.", NamedTextColor.YELLOW)));
            return;
        }

        requester.sendMessage(manager.prefix()
                .append(Component.text("[" + targetTeam.getName() + "]", targetTeam.getColor().getColor()))
                .append(Component.text(" 팀에 입장 요청을 보냈습니다! 팀장이 수락하면 합류됩니다.", NamedTextColor.GREEN)));

        Component teamAlert = Component.text("📩 ", NamedTextColor.YELLOW)
                .append(Component.text(requester.getName(), NamedTextColor.WHITE))
                .append(Component.text("님이 팀 입장 요청을 보냈습니다! ", NamedTextColor.YELLOW))
                .append(Component.text("(/team reqaccept " + requester.getName() + " 또는 패널에서 수락)", NamedTextColor.AQUA));
        manager.notifyTeam(targetTeam, teamAlert);

        Player leader = Bukkit.getPlayer(targetTeam.getLeader());
        if (leader != null && leader.isOnline()) {
            leader.playSound(leader.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
            openJoinRequestConfirmDialog(leader, targetTeam, requester.getUniqueId(), requester.getName());
        }
    }

    /**
     * 팀장에게 뜨는 입장 요청 수락/거절 팝업 Dialog
     */
    public void openJoinRequestConfirmDialog(Player leader, TeamData team, UUID requesterId, String requesterName) {
        ActionButton acceptBtn = ActionButton.builder(Component.text("✔ 요청 수락", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> acceptJoinRequestAction(p, requesterId, requesterName));
                    }
                }, oneUse()))
                .build();

        ActionButton denyBtn = ActionButton.builder(Component.text("✖ 요청 거절", NamedTextColor.RED))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> denyJoinRequestAction(p, requesterId, requesterName));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📩 팀 입장 요청 도착!", NamedTextColor.YELLOW))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text(requesterName, NamedTextColor.WHITE)
                                                .append(Component.text("님이 ", NamedTextColor.GRAY))
                                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                                .append(Component.text(" 팀에 입장 요청을 보냈습니다.", NamedTextColor.GRAY))
                                ),
                                DialogBody.plainMessage(
                                        Component.text("현재 팀 정원: " + team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.AQUA)
                                )
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(acceptBtn, denyBtn))
        );

        leader.showDialog(dialog);
    }

    /**
     * 📩 팀장용 대기 중인 입장 요청 관리 목록 Dialog
     */
    public void openManageJoinRequestsDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 수락/거절할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<UUID> requests = manager.getJoinRequests(team);
        List<ActionButton> buttons = new ArrayList<>();

        for (UUID reqId : requests) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(reqId);
            String reqName = op.getName() != null ? op.getName() : "알수없음";
            boolean online = op.isOnline();

            buttons.add(ActionButton.builder(
                    Component.text("✔ 수락: " + reqName, online ? NamedTextColor.GREEN : NamedTextColor.YELLOW))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                acceptJoinRequestAction(p, reqId, reqName);
                                openManageJoinRequestsDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());

            buttons.add(ActionButton.builder(
                    Component.text("✖ 거절: " + reqName, NamedTextColor.RED))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                denyJoinRequestAction(p, reqId, reqName);
                                openManageJoinRequestsDialog(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("📩 받은 입장 요청 관리", NamedTextColor.YELLOW))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 대기 중인 팀 입장 요청이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📩 받은 입장 요청 관리 (" + requests.size() + "건)", NamedTextColor.YELLOW))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("현재 팀 정원: " + team.getMembers().size() + " / " + team.getMaxMembers() + "명", NamedTextColor.AQUA)),
                                DialogBody.plainMessage(Component.text("수락할 플레이어 또는 거절할 플레이어를 선택하세요.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void acceptJoinRequestAction(Player approver, UUID requesterId, String requesterName) {
        if (manager.isBlockedByServerLock(approver)) {
            approver.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 요청을 수락할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(approver.getUniqueId());
        if (team == null) {
            approver.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(approver.getUniqueId()) && !approver.isOp()) {
            approver.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 수락할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (!manager.hasJoinRequest(team, requesterId)) {
            approver.sendMessage(manager.prefix().append(Component.text("해당 플레이어의 입장 요청이 존재하지 않습니다.", NamedTextColor.RED)));
            return;
        }

        TeamManager.JoinResult result = manager.approveJoinOrMove(requesterId, team);
        switch (result) {
            case SUCCESS -> {
                manager.notifyTeam(team, Component.text(requesterName + "님의 입장 요청이 수락되어 팀에 합류했습니다! ", NamedTextColor.GREEN)
                        .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.GRAY)));
            }
            case TEAM_FULL -> {
                approver.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 수락할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명) 팀 정원을 먼저 늘려주세요.", NamedTextColor.RED)));
            }
            case ALREADY_IN_TEAM -> {
                manager.removeJoinRequest(team, requesterId);
                approver.sendMessage(manager.prefix().append(Component.text("이미 같은 팀에 소속된 플레이어입니다.", NamedTextColor.YELLOW)));
            }
            default -> approver.sendMessage(manager.prefix().append(Component.text("입장 요청을 처리할 수 없습니다.", NamedTextColor.RED)));
        }
    }

    public void denyJoinRequestAction(Player approver, UUID requesterId, String requesterName) {
        TeamData team = manager.getPlayerTeam(approver.getUniqueId());
        if (team == null) {
            approver.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(approver.getUniqueId()) && !approver.isOp()) {
            approver.sendMessage(manager.prefix().append(Component.text("팀장만 입장 요청을 거절할 수 있습니다.", NamedTextColor.RED)));
            return;
        }
        if (manager.removeJoinRequest(team, requesterId)) {
            approver.sendMessage(manager.prefix().append(Component.text(requesterName + "님의 팀 입장 요청을 거절했습니다.", NamedTextColor.YELLOW)));
            Player onlineReq = Bukkit.getPlayer(requesterId);
            if (onlineReq != null && onlineReq.isOnline()) {
                onlineReq.sendMessage(manager.prefix()
                        .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                        .append(Component.text(" 팀에서 입장 요청을 거절했습니다.", NamedTextColor.RED)));
            }
        } else {
            approver.sendMessage(manager.prefix().append(Component.text("해당 플레이어의 입장 요청이 존재하지 않습니다.", NamedTextColor.RED)));
        }
    }

    /**
     * 👑 OP 관리자 패널
     */
    public void openOpAdminPanel(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        boolean opSpec = manager.isOpSpectator(player);
        boolean headDrop = manager.isEnemyHeadDropEnabled();
        boolean serverLocked = manager.isServerTeamLocked();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("OP 전체관전: ", NamedTextColor.GRAY).append(onOffTag(opSpec))
                                .append(Component.text("  |  적 머리 드롭: ", NamedTextColor.GRAY)).append(onOffTag(headDrop))
                                .append(Component.text("  |  팀 고정: ", NamedTextColor.GRAY)).append(onOffTag(serverLocked))
                ),
                DialogBody.plainMessage(Component.text("OP 전체관전 ON 시 모든 팀의 ESP(각 팀 색깔), 나침반 추적, 팀 채팅 관전이 활성화됩니다.", NamedTextColor.GRAY))
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(
                Component.text("👁 OP 전체관전: ", NamedTextColor.GOLD).append(onOffTag(opSpec)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean enabled = manager.toggleOpSpectator(p);
                            p.sendMessage(manager.prefix().append(Component.text(
                                    enabled ? "[OP] 모든 팀 관전 모드(전체 ESP + 나침반 + 팀 채팅 관전): ON"
                                            : "[OP] 모든 팀 관전 모드: OFF",
                                    enabled ? NamedTextColor.GOLD : NamedTextColor.YELLOW)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🧭 관전 나침반 소환", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            if (!manager.isOpSpectator(p) && !manager.hasTeam(p.getUniqueId())) {
                                manager.toggleOpSpectator(p);
                            }
                            plugin.getCompassManager().summonCompass(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("💀 적 머리 드롭: ", NamedTextColor.WHITE).append(onOffTag(headDrop)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = manager.toggleEnemyHeadDrop();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "적 팀원 처치 시 머리 드롭이 " + (next ? "활성화(ON)" : "비활성화(OFF)") + "되었습니다.",
                                    next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("🔐 서버 팀 고정: ", NamedTextColor.WHITE).append(onOffTag(serverLocked)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = manager.toggleServerTeamLocked();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    next ? "관리자가 팀 변경(생성·초대·요청·탈퇴·해체)을 잠갔습니다!"
                                            : "관리자가 팀 변경 잠금을 해제했습니다.",
                                    next ? NamedTextColor.RED : NamedTextColor.GREEN)));
                            openOpAdminPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎯 전체 타겟 선택", NamedTextColor.YELLOW))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openCompassTargetDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌐 월드보더 & 스폰 분포", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌍 전체 플레이어 원거리 분산", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpreadConfirmDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("📋 전체 팀 목록", NamedTextColor.WHITE))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamListDialog(p));
                    }
                }, oneUse()))
                .build());

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👑 OP 관리자 패널", NamedTextColor.GOLD))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }


    /**
     * 🌐 OP 전용: 월드보더(기본 10000x10000) & 스폰 분포도 설정 패널
     */
    public void openWorldControlPanel(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }

        WorldControlManager wcm = plugin.getWorldControlManager();
        long size = Math.round(wcm.getBorderSize());
        long liveSize = Math.round(wcm.getLiveBorderSize());
        long cx = Math.round(wcm.getBorderCenterX());
        long cz = Math.round(wcm.getBorderCenterZ());
        boolean autoSpread = wcm.isAutoSpreadEnabled();
        int effRadius = wcm.getEffectiveSpreadRadius();
        int minDist = wcm.getMinPlayerDistance();

        List<DialogBody> bodies = List.of(
                DialogBody.plainMessage(
                        Component.text("🌐 월드보더: ", NamedTextColor.AQUA)
                                .append(Component.text(size + " x " + size, NamedTextColor.WHITE))
                                .append(liveSize != size
                                        ? Component.text(" (현재 이동 중: " + liveSize + ")", NamedTextColor.YELLOW)
                                        : Component.empty())
                                .append(Component.text("  |  중심: X " + cx + ", Z " + cz, NamedTextColor.GRAY))
                ),
                DialogBody.plainMessage(
                        Component.text("📍 자동 원거리 스폰: ", NamedTextColor.GREEN).append(onOffTag(autoSpread))
                                .append(Component.text("  |  분포 반경: ±" + effRadius + "m  |  최소 거리: " + minDist + "m", NamedTextColor.GRAY))
                )
        );

        List<ActionButton> actions = new ArrayList<>();

        actions.add(ActionButton.builder(Component.text("🌐 월드보더 크기 변경", NamedTextColor.AQUA))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldBorderSizeDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("📏 스폰 분포 범위 설정", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpawnSpreadDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(
                Component.text("📍 자동 원거리 스폰: ", NamedTextColor.WHITE).append(onOffTag(autoSpread)))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            boolean next = wcm.toggleAutoSpread();
                            p.sendMessage(manager.prefix().append(Component.text(
                                    "자동 원거리 스폰이 " + (next ? "ON (신규 접속·침대 없는 리스폰 시 멀리 분산)" : "OFF") + "로 설정되었습니다.",
                                    next ? NamedTextColor.GREEN : NamedTextColor.YELLOW)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🌍 전체 플레이어 원거리 분산", NamedTextColor.GOLD))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openSpreadConfirmDialog(p));
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🧭 보더 중심 → 내 위치", NamedTextColor.YELLOW))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            wcm.setWorldBorderCenter(p.getLocation().getX(), p.getLocation().getZ());
                            p.sendMessage(manager.prefix().append(Component.text(
                                    "월드보더 중심이 현재 위치(X:" + p.getLocation().getBlockX() + ", Z:" + p.getLocation().getBlockZ() + ")로 변경되었습니다.",
                                    NamedTextColor.GREEN)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🎯 보더 중심 → (0, 0)", NamedTextColor.WHITE))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            wcm.setWorldBorderCenter(0.0, 0.0);
                            p.sendMessage(manager.prefix().append(Component.text("월드보더 중심이 (0, 0)으로 초기화되었습니다.", NamedTextColor.GREEN)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        actions.add(ActionButton.builder(Component.text("🔄 기본값 복원 (10000x10000)", NamedTextColor.RED))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            wcm.resetWorldBorderDefault();
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "월드보더(10000x10000, 중심 0,0) 및 스폰 분포도(±4500m, 최소거리 1500m)가 기본값으로 복원되었습니다.",
                                    NamedTextColor.YELLOW)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build());

        ActionButton backBtn = ActionButton.builder(Component.text("← OP 관리자 패널로", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openOpAdminPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌐 월드보더 & 스폰 분포 설정", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(actions).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 🌐 OP 전용: 월드보더 크기 & 축소 시간 설정 Dialog
     */
    public void openWorldBorderSizeDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();

        ActionButton applyBtn = ActionButton.builder(Component.text("적용하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawSize = view.getText("border_size");
                        String rawSec = view.getText("border_time");
                        runNextTick(() -> {
                            double size;
                            long seconds = 0L;
                            try {
                                size = Double.parseDouble(rawSize != null ? rawSize.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("월드보더 크기는 숫자(100 이상, 기본 10000)로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (size < WorldControlManager.MIN_BORDER_SIZE || size > WorldControlManager.MAX_BORDER_SIZE) {
                                p.sendMessage(manager.prefix().append(Component.text("월드보더 크기는 100 이상으로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (rawSec != null && !rawSec.trim().isEmpty()) {
                                try {
                                    seconds = Math.max(0L, Long.parseLong(rawSec.trim()));
                                } catch (NumberFormatException ex) {
                                    p.sendMessage(manager.prefix().append(Component.text("축소/확장 시간은 0 이상의 정수(초)로 입력해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                            }
                            wcm.setWorldBorderSize(size, seconds);
                            long rounded = Math.round(size);
                            String timeMsg = seconds > 0 ? " (" + seconds + "초 동안 서서히 변경)" : " (즉시 적용)";
                            Bukkit.broadcast(manager.prefix().append(Component.text(
                                    "🌐 월드보더 크기가 " + rounded + " x " + rounded + "로 설정되었습니다!" + timeMsg,
                                    NamedTextColor.AQUA)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌐 월드보더 크기 설정", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "현재 월드보더: " + Math.round(wcm.getBorderSize()) + " x " + Math.round(wcm.getBorderSize()) + " (기본값: 10000)",
                                        NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("border_size", Component.text("월드보더 크기 (예: 10000 = 10000x10000)"))
                                        .initial(String.valueOf(Math.round(wcm.getBorderSize())))
                                        .maxLength(10)
                                        .width(220)
                                        .build(),
                                DialogInput.text("border_time", Component.text("변경 시간(초, 0 입력 시 즉시 적용)"))
                                        .initial("0")
                                        .maxLength(6)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(applyBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 📏 OP 전용: 스폰 분포도 범위(반경) & 플레이어 간 최소 이격 거리 설정 Dialog
     */
    public void openSpawnSpreadDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();
        int maxPossibleRadius = Math.max(WorldControlManager.MIN_SPREAD_RADIUS, (int) Math.floor(wcm.getBorderSize() / 2.0) - 32);

        ActionButton saveBtn = ActionButton.builder(Component.text("저장하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawRadius = view.getText("spread_radius");
                        String rawMinDist = view.getText("spread_min_dist");
                        runNextTick(() -> {
                            int radius;
                            int minDist;
                            try {
                                radius = Integer.parseInt(rawRadius != null ? rawRadius.trim() : "");
                                minDist = Integer.parseInt(rawMinDist != null ? rawMinDist.trim() : "");
                            } catch (NumberFormatException ex) {
                                p.sendMessage(manager.prefix().append(Component.text("분포 반경과 최소 거리는 숫자로 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (radius < WorldControlManager.MIN_SPREAD_RADIUS) {
                                p.sendMessage(manager.prefix().append(Component.text("스폰 분포 반경은 최소 " + WorldControlManager.MIN_SPREAD_RADIUS + " 블록 이상이어야 합니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (minDist < 50) {
                                p.sendMessage(manager.prefix().append(Component.text("플레이어 간 최소 거리는 50 블록 이상이어야 합니다.", NamedTextColor.RED)));
                                return;
                            }
                            wcm.setSpreadSettings(radius, minDist);
                            p.sendMessage(manager.prefix().append(Component.text(
                                    "📏 스폰 분포도가 저장되었습니다! (분포 반경: ±" + wcm.getEffectiveSpreadRadius()
                                            + "m / 플레이어 간 최소 거리: " + wcm.getMinPlayerDistance() + "m)",
                                    NamedTextColor.GREEN)));
                            openWorldControlPanel(p);
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📏 스폰 분포도 범위 설정 (OP)", NamedTextColor.GREEN))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "현재 월드보더 기준 최대 분포 반경: ±" + maxPossibleRadius + "m", NamedTextColor.GRAY)),
                                DialogBody.plainMessage(Component.text(
                                        "분포 반경과 최소 거리를 크게 설정할수록 각 플레이어가 서로 엄청 멀리 떨어져 스폰됩니다.", NamedTextColor.GRAY))
                        ))
                        .inputs(List.of(
                                DialogInput.text("spread_radius", Component.text("스폰 분포 반경 (중심에서 ±블록, 기본 4500)"))
                                        .initial(String.valueOf(wcm.getEffectiveSpreadRadius()))
                                        .maxLength(8)
                                        .width(220)
                                        .build(),
                                DialogInput.text("spread_min_dist", Component.text("플레이어 간 최소 이격 거리 (블록, 기본 1500)"))
                                        .initial(String.valueOf(wcm.getMinPlayerDistance()))
                                        .maxLength(8)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(saveBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    /**
     * 🌍 OP 전용: 전체 플레이어 원거리 랜덤 분산 실행 확인 Dialog
     */
    public void openSpreadConfirmDialog(Player player) {
        if (!player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("OP(관리자) 권한이 필요합니다.", NamedTextColor.RED)));
            return;
        }
        WorldControlManager wcm = plugin.getWorldControlManager();

        ActionButton confirmBtn = ActionButton.builder(Component.text("🌍 지금 원거리 분산 실행", NamedTextColor.GREEN))
                .width(160)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            int count = wcm.spreadAllOnlinePlayers(p);
                            if (count == 0) {
                                p.sendMessage(manager.prefix().append(Component.text("분산할 온라인 플레이어가 없습니다. (OP 관전 모드 플레이어는 제외)", NamedTextColor.YELLOW)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openWorldControlPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🌍 전체 플레이어 원거리 분산 확인", NamedTextColor.GOLD))
                        .body(List.of(
                                DialogBody.plainMessage(Component.text(
                                        "접속 중인 모든 플레이어를 서로 멀리 떨어진 안전한 지상 좌표로 분산 텔레포트합니다.", NamedTextColor.WHITE)),
                                DialogBody.plainMessage(Component.text(
                                        "현재 설정: 반경 ±" + wcm.getEffectiveSpreadRadius() + "m / 플레이어 간 최소 거리 " + wcm.getMinPlayerDistance() + "m (OP 관전자는 제외)",
                                        NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        player.showDialog(dialog);
    }

    public void openKickDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀원을 강퇴할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀원을 강퇴할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            if (mId.equals(player.getUniqueId())) continue;
            OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
            String mName = op.getName() != null ? op.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("🚫 " + mName, NamedTextColor.RED))
                    .width(140)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null || !current.isMember(mId)) return;
                                manager.removePlayerFromCurrentTeam(mId, true, true);
                                manager.notifyTeam(current, Component.text(mName + "님이 팀에서 강퇴되었습니다.", NamedTextColor.YELLOW));
                                Player kicked = Bukkit.getPlayer(mId);
                                if (kicked != null && kicked.isOnline()) {
                                    kicked.sendMessage(manager.prefix().append(Component.text("[" + current.getName() + "] 팀에서 강퇴되었습니다.", NamedTextColor.RED)));
                                }
                                openTeamSettingsPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                            .body(List.of(DialogBody.plainMessage(Component.text("강퇴할 다른 팀원이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🚫 팀원 강퇴", NamedTextColor.RED))
                        .body(List.of(DialogBody.plainMessage(Component.text("팀에서 추방할 팀원을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openTransferLeaderDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀장을 위임할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> buttons = new ArrayList<>();
        for (UUID mId : team.getMembers()) {
            if (mId.equals(team.getLeader())) continue;
            OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
            String mName = op.getName() != null ? op.getName() : "알수없음";
            buttons.add(ActionButton.builder(Component.text("👑 " + mName, NamedTextColor.GOLD))
                    .width(140)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null) return;
                                if (manager.transferLeader(current, mId)) {
                                    manager.notifyTeam(current, Component.text("새 팀장이 ", NamedTextColor.WHITE)
                                            .append(Component.text(mName, NamedTextColor.GOLD))
                                            .append(Component.text("님으로 변경되었습니다!", NamedTextColor.WHITE)));
                                }
                                openTeamPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                            .body(List.of(DialogBody.plainMessage(Component.text("팀장을 넘겨줄 다른 팀원이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("👑 팀장 위임", NamedTextColor.GOLD))
                        .body(List.of(DialogBody.plainMessage(Component.text("새 팀장으로 임명할 팀원을 선택하세요.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openDisbandConfirmDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) return;
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 해체할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (!team.getLeader().equals(player.getUniqueId()) && !player.isOp()) {
            player.sendMessage(manager.prefix().append(Component.text("팀장만 팀을 해체할 수 있습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("💥 정말 해체하기", NamedTextColor.RED))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current != null && (current.getLeader().equals(p.getUniqueId()) || p.isOp())) {
                                manager.disbandTeam(current);
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton cancelBtn = ActionButton.builder(Component.text("취소", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("💥 팀 해체 확인", NamedTextColor.RED))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text("[" + team.getName() + "]", team.getColor().getColor())
                                                .append(Component.text(" 팀을 정말 해체하시겠습니까?", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("모든 팀원이 팀에서 해제되고 팀 나침반이 회수됩니다.", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, cancelBtn))
        );

        player.showDialog(dialog);
    }

    public void openCompassTargetDialog(Player player) {
        CompassManager cm = plugin.getCompassManager();
        boolean opSpec = manager.isOpSpectator(player);
        TeamData myTeam = manager.getPlayerTeam(player.getUniqueId());

        if (myTeam == null && !opSpec) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        CompassManager.TrackingTarget active = cm.getActiveTarget(player.getUniqueId());
        List<DialogBody> bodies = new ArrayList<>();
        List<ActionButton> buttons = new ArrayList<>();

        bodies.add(DialogBody.plainMessage(Component.text(
                opSpec ? "[OP 관전] 추적할 플레이어, 사망 위치 또는 SOS 핑을 선택하세요."
                        : "추적할 팀원, 사망 위치 또는 SOS 핑을 선택하세요.",
                NamedTextColor.GRAY)));

        List<UUID> trackables = cm.getTrackablePlayers(player);
        for (UUID targetId : trackables) {
            Player online = Bukkit.getPlayer(targetId);
            OfflinePlayer op = Bukkit.getOfflinePlayer(targetId);
            String name = online != null ? online.getName() : (op.getName() != null ? op.getName() : "알수없음");
            TeamData targetTeam = manager.getPlayerTeam(targetId);
            NamedTextColor color = targetTeam != null ? targetTeam.getColor().getColor() : NamedTextColor.WHITE;

            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.PLAYER
                    && targetId.equals(active.targetPlayerId);

            String distText;
            if (online == null || !online.isOnline()) {
                distText = "오프라인";
            } else if (!player.getWorld().equals(online.getWorld())) {
                distText = CompassManager.formatWorldName(online.getWorld());
            } else {
                distText = Math.round(player.getLocation().distance(online.getLocation())) + "m";
            }

            String prefix = (isSelected ? "✔ " : "")
                    + (opSpec && targetTeam != null ? "[" + targetTeam.getName() + "] " : "");

            Component label = Component.text(prefix + name, online != null ? color : NamedTextColor.DARK_GRAY)
                    .append(Component.text(" (" + distText + ")", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectPlayerTarget(p, targetId));
                        }
                    }, oneUse()))
                    .build());
        }

        List<CompassManager.DeathRecord> deaths = cm.getVisibleDeathRecords(player);
        for (CompassManager.DeathRecord rec : deaths) {
            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.DEATH_LOCATION
                    && rec.playerId.equals(active.targetPlayerId);

            UUID deadId = rec.playerId;
            Component label = Component.text((isSelected ? "✔ " : "") + "☠ 사망: " + rec.playerName, NamedTextColor.RED)
                    .append(Component.text(" (" + rec.getRemainingSeconds() + "초)", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectDeathTarget(p, deadId));
                        }
                    }, oneUse()))
                    .build());
        }

        List<CompassManager.SosPingRecord> pings = cm.getVisibleSosPings(player);
        for (CompassManager.SosPingRecord rec : pings) {
            boolean isSelected = active != null
                    && active.type == CompassManager.TargetType.SOS_PING
                    && rec.teamId.equals(active.teamId);

            String pingTeamId = rec.teamId;
            Component label = Component.text((isSelected ? "✔ " : "") + "⚠ SOS: " + rec.senderName, NamedTextColor.GOLD)
                    .append(Component.text(" (" + rec.getRemainingSeconds() + "초)", NamedTextColor.GRAY));

            buttons.add(ActionButton.builder(label)
                    .width(160)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> cm.selectSosTarget(p, pingTeamId));
                        }
                    }, oneUse()))
                    .build());
        }

        if (myTeam != null) {
            long sosCooldown = cm.getSosCooldownRemainingSeconds(player.getUniqueId());
            if (sosCooldown > 0L) {
                buttons.add(ActionButton.builder(Component.text("⏳ SOS 쿨타임 (" + sosCooldown + "초 남음)", NamedTextColor.GRAY))
                        .width(160)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> {
                                    if (cm.isSosOnCooldown(p.getUniqueId())) {
                                        cm.notifySosCooldown(p);
                                    } else {
                                        cm.triggerSosPing(p);
                                    }
                                });
                            }
                        }, oneUse()))
                        .build());
            } else {
                buttons.add(ActionButton.builder(Component.text("⚠ 내 위치 SOS 핑 보내기", NamedTextColor.YELLOW))
                        .width(160)
                        .action(DialogAction.customClick((view, audience) -> {
                            if (audience instanceof Player p) {
                                runNextTick(() -> cm.triggerSosPing(p));
                            }
                        }, oneUse()))
                        .build());
            }
        }

        ActionButton closeBtn = ActionButton.builder(Component.text("닫기", NamedTextColor.GRAY)).width(120).build();

        if (buttons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("🎯 나침반 타겟 선택", NamedTextColor.AQUA))
                            .body(List.of(DialogBody.plainMessage(Component.text("현재 추적 가능한 대상이 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(closeBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text(opSpec ? "🎯 [OP] 전체 타겟 선택" : "🎯 팀 나침반 타겟 선택",
                                opSpec ? NamedTextColor.GOLD : NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(closeBtn).build())
        );

        player.showDialog(dialog);
    }

    /**
     * 팀 생성 다이얼로그 (이름 + 정원 + 색깔 + 가입 방식 + 아군 공격 방지)
     */
    public void openCreateDialog(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 팀을 생성할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (manager.hasTeam(player.getUniqueId())) {
            player.sendMessage(manager.prefix().append(Component.text("이미 팀에 소속되어 있습니다.", NamedTextColor.RED)));
            return;
        }

        List<SingleOptionDialogInput.OptionEntry> colorOptions = new ArrayList<>();
        for (TeamColor tc : TeamColor.values()) {
            colorOptions.add(SingleOptionDialogInput.OptionEntry.create(
                    tc.name(),
                    Component.text("■ " + tc.getKoreanName(), tc.getColor()),
                    tc == TeamColor.AQUA
            ));
        }

        List<SingleOptionDialogInput.OptionEntry> privacyOptions = List.of(
                SingleOptionDialogInput.OptionEntry.create("OPEN", Component.text("🔓 입장 요청 허용 (팀장 수락 필요)", NamedTextColor.GREEN), true),
                SingleOptionDialogInput.OptionEntry.create("LOCKED", Component.text("🔒 초대 전용 (초대 수락으로만 입장)", NamedTextColor.RED), false)
        );

        List<SingleOptionDialogInput.OptionEntry> ffOptions = List.of(
                SingleOptionDialogInput.OptionEntry.create("PROTECTED", Component.text("🛡 아군 공격 방지 ON (팀원 보호)", NamedTextColor.GREEN), true),
                SingleOptionDialogInput.OptionEntry.create("ALLOW", Component.text("⚔ 아군 공격 방지 OFF (팀원 공격 가능)", NamedTextColor.RED), false)
        );

        ActionButton createBtn = ActionButton.builder(Component.text("팀 생성", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String rawName = view.getText("team_name");
                        String rawMax = view.getText("team_max");
                        String colorKey = view.getText("team_color");
                        String privacyKey = view.getText("team_privacy");
                        String ffKey = view.getText("team_ff");
                        runNextTick(() -> {
                            if (manager.isBlockedByServerLock(p)) {
                                p.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태입니다.", NamedTextColor.RED)));
                                return;
                            }
                            if (rawName == null || rawName.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("팀 이름을 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            int maxMembers = TeamData.DEFAULT_MAX_MEMBERS;
                            if (rawMax != null && !rawMax.trim().isEmpty()) {
                                try {
                                    maxMembers = Integer.parseInt(rawMax.trim());
                                } catch (NumberFormatException ex) {
                                    p.sendMessage(manager.prefix().append(Component.text("팀 정원은 숫자(" + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + ")로 입력해주세요.", NamedTextColor.RED)));
                                    return;
                                }
                                if (maxMembers < TeamData.MIN_MAX_MEMBERS || maxMembers > TeamData.MAX_ALLOWED_MEMBERS) {
                                    p.sendMessage(manager.prefix().append(Component.text("팀 정원은 " + TeamData.MIN_MAX_MEMBERS + "~" + TeamData.MAX_ALLOWED_MEMBERS + "명 사이여야 합니다.", NamedTextColor.RED)));
                                    return;
                                }
                            }
                            TeamColor selectedColor = TeamColor.parse(colorKey);
                            if (selectedColor == null) selectedColor = TeamColor.AQUA;
                            boolean open = !"LOCKED".equalsIgnoreCase(privacyKey);
                            boolean ffProtected = !"ALLOW".equalsIgnoreCase(ffKey);

                            TeamData created = manager.createTeam(rawName.trim(), selectedColor, open, ffProtected, maxMembers, p);
                            if (created != null) {
                                p.sendMessage(manager.prefix()
                                        .append(Component.text("[" + created.getName() + "]", created.getColor().getColor()))
                                        .append(Component.text(" 팀을 생성했습니다! (정원 " + created.getMaxMembers() + "명)", NamedTextColor.GREEN)));
                                openTeamPanel(p);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("팀 생성 실패! 이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("➕ 새 팀 생성", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("팀 이름, 팀 정원, 색깔(아군 전용 ESP), 가입 방식을 설정하세요.", NamedTextColor.GRAY))))
                        .inputs(List.of(
                                DialogInput.text("team_name", Component.text("팀 이름 (최대 16자)")).maxLength(16).width(220).build(),
                                DialogInput.text("team_max", Component.text("팀 정원 (1~100명)")).initial(String.valueOf(TeamData.DEFAULT_MAX_MEMBERS)).maxLength(3).width(220).build(),
                                DialogInput.singleOption("team_color", Component.text("팀 색깔"), colorOptions).width(220).build(),
                                DialogInput.singleOption("team_privacy", Component.text("가입 방식"), privacyOptions).width(220).build(),
                                DialogInput.singleOption("team_ff", Component.text("아군 공격 방지"), ffOptions).width(220).build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(createBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    public void openRenameDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        ActionButton confirmBtn = ActionButton.builder(Component.text("변경하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        String newName = view.getText("new_name");
                        runNextTick(() -> {
                            TeamData current = manager.getPlayerTeam(p.getUniqueId());
                            if (current == null) return;
                            if (newName == null || newName.trim().isEmpty()) {
                                p.sendMessage(manager.prefix().append(Component.text("새 팀 이름을 입력해주세요.", NamedTextColor.RED)));
                                return;
                            }
                            if (manager.renameTeam(current, newName.trim())) {
                                manager.notifyTeam(current, Component.text("팀 이름이 ", NamedTextColor.WHITE)
                                        .append(Component.text("[" + current.getName() + "]", current.getColor().getColor()))
                                        .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            } else {
                                p.sendMessage(manager.prefix().append(Component.text("이미 존재하는 이름이거나 16자를 초과했습니다.", NamedTextColor.RED)));
                            }
                        });
                    }
                }, oneUse()))
                .build();

        ActionButton backBtn = ActionButton.builder(Component.text("뒤로가기", NamedTextColor.GRAY))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✏ 팀 이름 변경", NamedTextColor.YELLOW))
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("현재 팀 이름: ", NamedTextColor.GRAY)
                                        .append(Component.text(team.getName(), team.getColor().getColor()))
                        )))
                        .inputs(List.of(
                                DialogInput.text("new_name", Component.text("새 팀 이름 (최대 16자)"))
                                        .initial(team.getName())
                                        .maxLength(16)
                                        .width(220)
                                        .build()
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(confirmBtn, backBtn))
        );

        player.showDialog(dialog);
    }

    public void openColorDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> colorButtons = new ArrayList<>();
        for (TeamColor tc : TeamColor.values()) {
            boolean isCurrent = (tc == team.getColor());
            Component label = Component.text((isCurrent ? "✔ " : "■ ") + tc.getKoreanName(), tc.getColor());
            colorButtons.add(ActionButton.builder(label)
                    .width(100)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                TeamData current = manager.getPlayerTeam(p.getUniqueId());
                                if (current == null) return;
                                manager.setTeamColor(current, tc);
                                manager.notifyTeam(current, Component.text("팀 색깔(아군 전용 ESP)이 ", NamedTextColor.WHITE)
                                        .append(Component.text(tc.getKoreanName(), tc.getColor()))
                                        .append(Component.text("(으)로 변경되었습니다!", NamedTextColor.WHITE)));
                                openTeamSettingsPanel(p);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamSettingsPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("🎨 팀 색깔 지정 (아군 전용 ESP)", NamedTextColor.AQUA))
                        .body(List.of(DialogBody.plainMessage(Component.text("선택한 색깔로 우리 팀원에게만 보이는 ESP와 이름표 색이 변경됩니다.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(colorButtons).columns(3).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void openInviteDialog(Player player) {
        TeamData team = manager.getPlayerTeam(player.getUniqueId());
        if (team == null) {
            player.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isFull()) {
            player.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 초대할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }

        List<ActionButton> playerButtons = new ArrayList<>();
        for (Player target : Bukkit.getOnlinePlayers()) {
            if (target.getUniqueId().equals(player.getUniqueId())) continue;
            if (team.isMember(target.getUniqueId())) continue;

            UUID targetId = target.getUniqueId();
            playerButtons.add(ActionButton.builder(Component.text(target.getName(), NamedTextColor.WHITE))
                    .width(130)
                    .action(DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player p) {
                            runNextTick(() -> {
                                Player onlineTarget = Bukkit.getPlayer(targetId);
                                if (onlineTarget == null) {
                                    p.sendMessage(manager.prefix().append(Component.text("플레이어가 오프라인입니다.", NamedTextColor.RED)));
                                    return;
                                }
                                sendInvite(p, onlineTarget);
                            });
                        }
                    }, oneUse()))
                    .build());
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 뒤로가기", NamedTextColor.GRAY))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        if (playerButtons.isEmpty()) {
            Dialog emptyDialog = Dialog.create(builder -> builder.empty()
                    .base(DialogBase.builder(Component.text("✉ 팀원 초대", NamedTextColor.GREEN))
                            .body(List.of(DialogBody.plainMessage(Component.text("초대할 수 있는 온라인 플레이어가 없습니다.", NamedTextColor.GRAY))))
                            .canCloseWithEscape(true)
                            .build())
                    .type(DialogType.notice(backBtn))
            );
            player.showDialog(emptyDialog);
            return;
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✉ 팀원 초대 (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.GREEN))
                        .body(List.of(DialogBody.plainMessage(Component.text("초대할 플레이어를 선택하세요. 상대가 수락해야 합류됩니다.", NamedTextColor.GRAY))))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.multiAction(playerButtons).columns(2).exitAction(backBtn).build())
        );

        player.showDialog(dialog);
    }

    public void sendInvite(Player inviter, Player target) {
        if (manager.isBlockedByServerLock(inviter)) {
            inviter.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 초대할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData team = manager.getPlayerTeam(inviter.getUniqueId());
        if (team == null) {
            inviter.sendMessage(manager.prefix().append(Component.text("소속된 팀이 없습니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isMember(target.getUniqueId())) {
            inviter.sendMessage(manager.prefix().append(Component.text("이미 같은 팀원입니다.", NamedTextColor.RED)));
            return;
        }
        if (team.isFull()) {
            inviter.sendMessage(manager.prefix().append(Component.text("팀 정원이 가득 차서 초대할 수 없습니다! (" + team.getMembers().size() + "/" + team.getMaxMembers() + "명)", NamedTextColor.RED)));
            return;
        }

        manager.invitePlayer(target.getUniqueId(), team);
        inviter.sendMessage(manager.prefix()
                .append(Component.text(target.getName() + "님에게 팀 초대를 보냈습니다.", NamedTextColor.GREEN)));

        target.sendMessage(manager.prefix()
                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                .append(Component.text(" 팀에서 초대가 왔습니다! ", NamedTextColor.WHITE))
                .append(Component.text("/team accept", NamedTextColor.YELLOW))
                .append(Component.text(" 로 수락할 수 있습니다.", NamedTextColor.WHITE)));

        target.playSound(target.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
        openInviteConfirmDialog(target, team, inviter.getName());
    }

    public void openInviteConfirmDialog(Player target, TeamData team, String inviterName) {
        ActionButton acceptBtn = ActionButton.builder(Component.text("✔ 수락하기", NamedTextColor.GREEN))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> acceptInviteAction(p));
                    }
                }, oneUse()))
                .build();

        ActionButton denyBtn = ActionButton.builder(Component.text("✖ 거절하기", NamedTextColor.RED))
                .width(130)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> {
                            manager.clearInvite(p.getUniqueId());
                            p.sendMessage(manager.prefix().append(Component.text("팀 초대를 거절했습니다.", NamedTextColor.YELLOW)));
                        });
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("✉ 팀 초대 도착!", NamedTextColor.AQUA))
                        .body(List.of(
                                DialogBody.plainMessage(
                                        Component.text(inviterName + "님이 ", NamedTextColor.WHITE)
                                                .append(Component.text("[" + team.getName() + "]", team.getColor().getColor()))
                                                .append(Component.text(" 팀으로 초대했습니다.", NamedTextColor.WHITE))
                                ),
                                DialogBody.plainMessage(Component.text("현재 정원: " + team.getMembers().size() + "/" + team.getMaxMembers() + "명 (수락 시 합류)", NamedTextColor.GRAY))
                        ))
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.confirmation(acceptBtn, denyBtn))
        );

        target.showDialog(dialog);
    }

    public void acceptInviteAction(Player player) {
        if (manager.isBlockedByServerLock(player)) {
            player.sendMessage(manager.prefix().append(Component.text("현재 서버 팀 고정(잠금) 상태라 합류할 수 없습니다.", NamedTextColor.RED)));
            return;
        }
        TeamData invitedTeam = manager.getPendingInvite(player.getUniqueId());
        if (invitedTeam == null) {
            player.sendMessage(manager.prefix().append(Component.text("받은 팀 초대가 없습니다.", NamedTextColor.RED)));
            return;
        }

        TeamManager.JoinResult result = manager.approveJoinOrMove(player.getUniqueId(), invitedTeam);
        switch (result) {
            case SUCCESS -> manager.notifyTeam(invitedTeam, Component.text(player.getName() + "님이 팀 초대를 수락해 합류했습니다! ", NamedTextColor.GREEN)
                    .append(Component.text("(" + invitedTeam.getMembers().size() + "/" + invitedTeam.getMaxMembers() + "명)", NamedTextColor.GRAY)));
            case TEAM_FULL -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("해당 팀의 정원이 가득 차서 합류할 수 없습니다! (" + invitedTeam.getMembers().size() + "/" + invitedTeam.getMaxMembers() + "명)", NamedTextColor.RED)));
            }
            case ALREADY_IN_TEAM -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("이미 해당 팀에 소속되어 있습니다.", NamedTextColor.YELLOW)));
            }
            default -> {
                manager.clearInvite(player.getUniqueId());
                player.sendMessage(manager.prefix().append(Component.text("팀에 합류할 수 없습니다.", NamedTextColor.RED)));
            }
        }
    }

    public void openTeamListDialog(Player player) {
        List<DialogBody> bodies = new ArrayList<>();

        if (manager.getAllTeams().isEmpty()) {
            bodies.add(DialogBody.plainMessage(Component.text("현재 생성된 팀이 없습니다.", NamedTextColor.GRAY)));
        } else {
            for (TeamData team : manager.getAllTeams()) {
                Component lockBadge = team.isOpen()
                        ? Component.text("🔓 ", NamedTextColor.GREEN)
                        : Component.text("🔒 ", NamedTextColor.RED);

                Component line = lockBadge
                        .append(Component.text("[" + team.getName() + "] ", team.getColor().getColor()))
                        .append(Component.text("(" + team.getMembers().size() + "/" + team.getMaxMembers() + "명): ",
                                team.isFull() ? NamedTextColor.RED : NamedTextColor.GRAY));

                List<UUID> members = team.getMembers();
                for (int i = 0; i < members.size(); i++) {
                    UUID mId = members.get(i);
                    OfflinePlayer op = Bukkit.getOfflinePlayer(mId);
                    String mName = op.getName() != null ? op.getName() : "알수없음";
                    boolean online = op.isOnline();
                    boolean isLeader = mId.equals(team.getLeader());

                    Component memberComp = Component.text((isLeader ? "★" : "") + mName, online ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY);
                    line = line.append(memberComp);
                    if (i < members.size() - 1) {
                        line = line.append(Component.text(", ", NamedTextColor.GRAY));
                    }
                }
                bodies.add(DialogBody.plainMessage(line, 340));
            }
        }

        ActionButton backBtn = ActionButton.builder(Component.text("← 팀 패널로 돌아가기", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player p) {
                        runNextTick(() -> openTeamPanel(p));
                    }
                }, oneUse()))
                .build();

        Dialog dialog = Dialog.create(builder -> builder.empty()
                .base(DialogBase.builder(Component.text("📋 전체 팀 목록 (🔓요청허용 / 🔒초대전용)", NamedTextColor.AQUA))
                        .body(bodies)
                        .canCloseWithEscape(true)
                        .build())
                .type(DialogType.notice(backBtn))
        );

        player.showDialog(dialog);
    }
}
