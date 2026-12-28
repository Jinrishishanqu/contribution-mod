package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Theme;

import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Single use buttons with server-side intent. Never interpret an item name, slot contents or client
 * price.
 */
final class RaidConsole {
    private record View(
            ServerPlayer player,
            UUID token,
            boolean chest,
            int expires,
            Map<Integer, Runnable> clicks,
            Runnable refresh) {}

    private final Map<UUID, View> pages = new HashMap<>();
    private final Map<UUID, Runnable> deferred = new LinkedHashMap<>();
    private final Map<UUID, Theme> selected = new HashMap<>();
    private final Map<UUID, RaidRoute> routes = new HashMap<>();
    final RaidEngine engine;
    private int tick;

    RaidConsole(RaidEngine engine) {
        this.engine = engine;
    }

    Theme theme(ServerPlayer p) {
        return selected.get(p.getUUID());
    }

    void select(ServerPlayer p, Theme theme) {
        if (theme == null) selected.remove(p.getUUID());
        else selected.put(p.getUUID(), theme);
    }

    RaidRoute route(ServerPlayer p) {
        return routes.getOrDefault(p.getUUID(), RaidRoute.EXIT);
    }

    void route(ServerPlayer p, RaidRoute route) {
        routes.put(p.getUUID(), route);
    }

    void disconnected(UUID id) {
        forget(id);
        selected.remove(id);
        routes.remove(id);
    }

    void desk(ServerPlayer p, int index) {
        if (!p.containerMenu.getCarried().isEmpty()) return;
        load(
                p,
                false,
                index == 0
                        ? RaidPages.Page.STOCK
                        : index == 2 ? RaidPages.Page.STORE : RaidPages.Page.HOME);
    }

    void watch(ServerPlayer player, Runnable refresh) {
        pages.computeIfPresent(
                player.getUUID(),
                (id, view) ->
                        new View(
                                view.player(),
                                view.token(),
                                view.chest(),
                                view.expires(),
                                view.clicks(),
                                refresh));
    }

    void refresh(UUID id) {
        var view = pages.get(id);
        if (view != null && view.refresh() != null && !expired(view)) view.refresh().run();
    }

    void departing(ServerPlayer player) {
        var v = pages.get(player.getUUID());
        if (v != null) {
            if (v.chest() && player.containerMenu instanceof RaidChest) player.closeContainer();
            else if (!v.chest()) RaidNetwork.dismiss(player, v.token());
        }
        forget(player.getUUID());
    }

    void forget(UUID id) {
        pages.remove(id);
        deferred.remove(id);
    }

    void tick(int ticks) {
        tick = ticks;
        if (!deferred.isEmpty()) {
            var work = List.copyOf(deferred.values());
            deferred.clear();
            work.forEach(Runnable::run);
        }
        if (ticks % 100 == 0) pages.values().removeIf(v -> expired(v));
    }

    private boolean expired(View v) {
        return tick - v.expires() >= 0 || !engine.online(v.player());
    }

    boolean valid(ServerPlayer p, UUID token) {
        var v = pages.get(p.getUUID());
        return v != null && v.player() == p && v.token().equals(token) && !expired(v);
    }

    void closed(ServerPlayer p, UUID token) {
        var v = pages.get(p.getUUID());
        if (v != null && v.player() == p && v.token().equals(token)) pages.remove(p.getUUID());
    }

    void click(ServerPlayer p, UUID token, int slot, boolean chest) {
        if (!valid(p, token)) return;
        var id = p.getUUID();
        var v = pages.get(id);
        if (v.chest() != chest) return;
        var action = v.clicks().get(slot);
        if (action == null) return;
        pages.remove(id);
        deferred.put(
                id,
                () -> {
                    if (!engine.online(p) || pages.containsKey(id)) return;
                    if (p.containerMenu instanceof RaidChest) p.closeContainer();
                    action.run();
                    if (!chest && !pages.containsKey(id) && !engine.orderPending(id))
                        RaidNetwork.dismiss(p, token);
                });
    }

    void send(ServerPlayer p, boolean vanilla, RaidFrame frame, Map<Integer, Runnable> actions) {
        if (!engine.online(p)) return;
        boolean chest = vanilla || !RaidNetwork.supports(p);
        pages.put(
                p.getUUID(),
                new View(p, frame.token(), chest, tick + 2400, Map.copyOf(actions), null));
        if (chest) RaidChest.show(p, this, frame);
        else RaidNetwork.show(p, frame);
    }

    void report(ServerPlayer p, RaidAccount account, RaidRun.Report result, int earned) {
        if (!p.hasDisconnected() && p.containerMenu == p.inventoryMenu)
            new RaidPages(this, p, account, false).receipt(result, earned);
    }

    void open(ServerPlayer p, boolean vanilla) {
        var session = engine.active(p);
        if (session != null) {
            if (p.containerMenu instanceof RaidLootMenu) p.closeContainer();
            if (!session.live) {
                RaidEngine.tell(p, "地图装配中 · " + session.ground.progress() + "%");
                return;
            }
            new RaidPages(this, p, null, vanilla).bag(session, false);
            return;
        }
        load(p, vanilla, RaidPages.Page.HOME);
    }

    void load(ServerPlayer p, boolean vanilla, RaidPages.Page page) {
        if (deferred.containsKey(p.getUUID())) return;
        engine.query(p, account -> new RaidPages(this, p, account, vanilla).show(page, 0));
    }
}
