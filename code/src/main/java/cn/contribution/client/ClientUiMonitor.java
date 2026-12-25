package cn.contribution.client;

import cn.contribution.telemetry.ClientJournal;
import cn.contribution.ui.UiPage;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Optional local diagnostics. No outgoing payload or global chat/command hook. */
final class ClientUiMonitor {
    private static final ClientUiObservation DATA = new ClientUiObservation(ClientJournal::event);
    private static final ClientUiObservation.ExportGate EXPORTS =
            new ClientUiObservation.ExportGate();
    private static Screen active;
    private static boolean applying;
    private static boolean exporting;
    private static long start;

    private ClientUiMonitor() {}

    static void initialize() {
        ClientJournal.start(
                FabricLoader.getInstance().getGameDir().resolve("contribution/telemetry/client"));
        ClientLifecycleEvents.CLIENT_STOPPING.register(
                client -> {
                    disconnected();
                    ClientJournal.stop();
                });
        ClientCommandRegistrationCallback.EVENT.register(
                (dispatcher, context) ->
                        dispatcher.register(
                                ClientCommands.literal("contributionexport")
                                        .executes(
                                                command -> {
                                                    var source = command.getSource();
                                                    if (!ClientJournal.enabled()) {
                                                        source.sendError(
                                                                Component.literal(
                                                                        "客户端记录未开启或不可用，请检查游戏目录下"
                                                                            + " contribution/telemetry/client/settings.json，修改后重启客户端。"));
                                                        return 0;
                                                    }
                                                    if (exporting) {
                                                        source.sendFeedback(
                                                                Component.literal(
                                                                        "本地诊断包正在导出，请稍候。"));
                                                        return 0;
                                                    }
                                                    long remaining =
                                                            EXPORTS.acquire(System.nanoTime());
                                                    if (remaining > 0) {
                                                        source.sendError(
                                                                Component.literal(
                                                                        "每 30 秒可导出一次，请在 "
                                                                                + remaining
                                                                                + " 秒后重试。"));
                                                        return 0;
                                                    }
                                                    exporting = true;
                                                    source.sendFeedback(
                                                            Component.literal("正在本地导出贡献值客户端诊断包。"));
                                                    try {
                                                        ClientJournal.export()
                                                                .whenComplete(
                                                                        (file, failure) ->
                                                                                source.getClient()
                                                                                        .execute(
                                                                                                () -> {
                                                                                                    exporting =
                                                                                                            false;
                                                                                                    if (failure
                                                                                                                    != null
                                                                                                            || file
                                                                                                                    == null)
                                                                                                        source
                                                                                                                .sendError(
                                                                                                                        Component
                                                                                                                                .literal(
                                                                                                                                        "导出失败，请检查本地日志设置和可用磁盘空间。"));
                                                                                                    else
                                                                                                        source
                                                                                                                .sendFeedback(
                                                                                                                        Component
                                                                                                                                .literal(
                                                                                                                                        "已导出到游戏目录下的"
                                                                                                                                            + " contribution/telemetry/client/exports/"
                                                                                                                                                + file
                                                                                                                                                        .getFileName()));
                                                                                                }));
                                                    } catch (RuntimeException failure) {
                                                        exporting = false;
                                                        source.sendError(
                                                                Component.literal(
                                                                        "无法启动本地导出，请检查客户端日志设置。"));
                                                        return 0;
                                                    }
                                                    return 1;
                                                })));
        if (ClientJournal.enabled())
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK
                    .register(
                            client -> {
                                if (DATA.waitingForDialog()) DATA.expire(System.nanoTime());
                            });
        if (ClientJournal.enabled())
            ScreenEvents.AFTER_INIT.register(
                    (client, screen, width, height) -> {
                        UiPage page = page(screen);
                        if (page == null) return;
                        boolean changed = active != screen;
                        active = screen;
                        long now = System.nanoTime();
                        DATA.open(page, now);
                        if (changed && screen instanceof ServerPageScreen)
                            DATA.dialogResponse(page, now);
                        ScreenEvents.remove(screen)
                                .register(
                                        removed -> {
                                            if (active != removed) return;
                                            active = null;
                                            DATA.close(System.nanoTime());
                                            if (!applying && !DATA.waitingForDialog())
                                                DATA.cancel();
                                        });
                        ScreenEvents.beforeExtract(screen)
                                .register(
                                        (view, g, x, y, delta) -> {
                                            start = System.nanoTime();
                                            DATA.open(page(view), start);
                                        });
                        ScreenEvents.afterExtract(screen)
                                .register(
                                        (view, g, x, y, delta) -> {
                                            if (active == view)
                                                DATA.frame(
                                                        start,
                                                        System.nanoTime(),
                                                        client.isWindowActive());
                                        });
                    });
    }

    private static UiPage page(Screen screen) {
        return switch (screen) {
            case ContributionScreen view -> view.observedPage();
            case ShopScreen view -> view.observedPage();
            case ShopAdminScreen ignored -> UiPage.EDITOR;
            case SkinPreviewScreen ignored -> UiPage.PREVIEW;
            case StockScreen view -> view.observedPage();
            case StockAnalysisScreen ignored -> UiPage.DETAIL;
            case ServerPageScreen view -> view.observedPage();
            case StockReviewScreen ignored -> UiPage.REVIEW;
            case StockSectorScreen ignored -> UiPage.SECTORS;
            case StockReceiptScreen ignored -> UiPage.RECEIPT;
            case WeaponSkinScreen view -> view.observedPage();
            case null, default -> null;
        };
    }

    static void dialogRequest() {
        if (active != null) DATA.dialogRequest(System.nanoTime());
    }

    static void request() {
        if (active != null) DATA.request(System.nanoTime());
    }

    static void apply(UiPage target, Runnable update) {
        if (target == null || !ClientJournal.enabled()) {
            update.run();
            return;
        }
        Screen before = active;
        applying = true;
        try {
            update.run();
        } finally {
            applying = false;
        }
        if (active == null || active != Minecraft.getInstance().gui.screen()) return;
        UiPage actual = page(active);
        boolean notice =
                target == UiPage.NOTICE
                        && (actual == UiPage.EDITOR
                                || actual == UiPage.CATALOG
                                || actual == UiPage.SHOP_ADMIN);
        if (notice
                || actual == target && (before != active || active instanceof ContributionScreen))
            DATA.dialogResponse(target, System.nanoTime());
    }

    static void disconnected() {
        active = null;
        DATA.cancel();
        DATA.close(System.nanoTime());
    }
}
