package smoke;

import com.mojang.blaze3d.platform.NativeImage;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import org.lwjgl.sdl.SDLVideo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Lab-only client entrypoint. Accepts scripted game inputs only inside its own disposable instance.
 */
public final class UiSmokeProbe implements ClientModInitializer {
    private long start = System.nanoTime();
    private int num;
    private double goalX, goalZ;
    private int walking;
    private boolean done;
    private boolean isolated;
    private BlockPos dig;
    private Direction face;
    private int mineTicks;
    private net.minecraft.world.level.block.state.BlockState miningState;
    private double highest;
    private boolean watchCasts;
    private String clipName;
    private long clipStart, clipDuration, lastFrame, nextFrame, interval;
    private final ArrayList<String> frameTimes = new ArrayList<>();

    private record Sample(Path file, CompletableFuture<NativeImage> pixels) {}

    private final ArrayList<Sample> samples = new ArrayList<>();
    private CompletableFuture<Void> saving = CompletableFuture.completedFuture(null);
    private int limit;

    // Bound one short lab shoot by actual framebuffer bytes. Encode PNGs on a
    // worker after the action, never during it. Each native buffer has one owner.
    private static void writeSamples(List<Sample> batch) {
        Exception failure = null;
        for (var sample : batch) {
            try (var image = sample.pixels().join()) {
                if (failure == null) {
                    Files.createDirectories(sample.file().getParent());
                    image.writeToFile(sample.file().toFile());
                }
            } catch (Exception problem) {
                if (failure == null) failure = problem;
            }
        }
        if (failure != null) throw new IllegalStateException("Recording failed", failure);
    }

    private void capture(Minecraft mc) {
        if (clipName == null) return;
        long elapsed = (System.nanoTime() - clipStart + 500_000L) / 1_000_000L;
        if (elapsed >= clipDuration || frameTimes.size() >= limit) {
            clipName = null;
            var batch = List.copyOf(samples);
            samples.clear();
            saving = CompletableFuture.runAsync(() -> writeSamples(batch));
            return;
        }
        // 15 samples/s at 20 client ticks/s, with no burst after a stalled frame.
        if (elapsed < nextFrame || !frameTimes.isEmpty() && elapsed - lastFrame < 28) return;
        String file =
                clipName + "-" + String.format(java.util.Locale.ROOT, "%03d", frameTimes.size());
        frameTimes.add(file + " " + elapsed);
        lastFrame = elapsed;
        nextFrame = (elapsed / interval + 1) * interval;
        var pixels = new CompletableFuture<NativeImage>();
        samples.add(
                new Sample(
                        mc.gameDirectory.toPath().resolve("screenshots").resolve(file + ".png"),
                        pixels));
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), pixels::complete);
    }

    private String observedBody = "";
    private final java.util.ArrayDeque<String> castHistory = new java.util.ArrayDeque<>();
    private String lastCastSample = "";
    private int lastCastTick = -1;

    // Keep a small, in-memory diagnostic trail while observing one lab enemy. A player
    // teleport can cross tracking range and client section boundaries in the same tick.
    private void diagnoseCasts(Minecraft mc) {
        if (observedBody.isEmpty()) return;
        var player = mc.player;
        var rows = new StringBuilder();
        for (var entity : mc.level.entitiesForRendering()) {
            if (!(entity instanceof net.minecraft.world.entity.monster.Zoglin root)) continue;
            if (root.distanceToSqr(player) > 38 * 38) continue;
            rows.append(root.getId())
                    .append("/")
                    .append(root.getName().getString())
                    .append("/")
                    .append(root.getPassengers().size())
                    .append("/")
                    .append(root.isAlive() ? "alive" : "dead")
                    .append("/")
                    .append(root.blockPosition().toShortString())
                    .append(";");
        }
        String current = rows.toString();
        if (current.equals(lastCastSample) && lastCastTick + 20 > player.tickCount) return;
        lastCastSample = current;
        lastCastTick = player.tickCount;
        if (castHistory.size() >= 45) castHistory.removeFirst();
        castHistory.addLast(
                lastCastTick + " @" + player.blockPosition().toShortString() + ": " + current);
    }

    private final java.util.Set<String> observedCasts = new java.util.LinkedHashSet<>();

    // A 35-tick combo can fit entirely between two file polls during screenshot encoding.
    // Observe the actual replicated names once per client tick, only during the lab's fight.
    private void observeCasts(Minecraft client) {
        if (!watchCasts || client.player == null || client.level == null) return;
        diagnoseCasts(client);
        for (var e :
                client.level.getEntities(
                        client.player,
                        client.player.getBoundingBox().inflate(20),
                        candidate ->
                                candidate instanceof net.minecraft.world.entity.Mob
                                        && candidate.hasCustomName())) {
            if (!e.isAlive()) continue;
            if (!observedBody.isEmpty()
                    && e.getPassengers().stream()
                            .noneMatch(
                                    passenger -> {
                                        if (!(passenger
                                                instanceof
                                                net.minecraft.world.entity.Display.ItemDisplay
                                                        prop)) return false;
                                        var model =
                                                prop.getItemStack()
                                                        .get(
                                                                net.minecraft.core.component
                                                                        .DataComponents
                                                                        .CUSTOM_MODEL_DATA);
                                        return model != null
                                                && model.strings().contains(observedBody);
                                    })) continue;
            String label = e.getCustomName().getString();
            if (label.contains(" · 蓄力") || label.contains(" · 破绽")) observedCasts.add(label);
        }
    }

    @Override
    public void onInitializeClient() {
        if (FabricLoader.getInstance().isModLoaded("contribution")
                != Boolean.getBoolean("smoke.modded"))
            throw new IllegalStateException("Wrong test client");
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> {
                    if (done) return;
                    try {
                        if (!isolated && !Boolean.getBoolean("smoke.interactive")) {
                            long handle = client.getWindow().handle();
                            boolean applied = SDLVideo.SDL_SetWindowFocusable(handle, false);
                            boolean flag =
                                    (SDLVideo.SDL_GetWindowFlags(handle)
                                                    & SDLVideo.SDL_WINDOW_NOT_FOCUSABLE)
                                            != 0;
                            System.out.println(
                                    "LAB_WINDOW background=" + applied + " unfocusable=" + flag);
                            isolated = true;
                        }
                        observeCasts(client);
                        capture(client);
                        if (!Boolean.getBoolean("smoke.interactive")
                                && System.nanoTime() - start > 960_000_000_000L)
                            throw new IllegalStateException("Probe idle");
                        if (!Boolean.getBoolean("smoke.interactive")
                                && client.gui.screen() instanceof PauseScreen)
                            client.gui.setScreen(null);
                        if (walking > 0 && client.player != null) {
                            double dx = goalX - client.player.getX(),
                                    dz = goalZ - client.player.getZ();
                            if (dx * dx + dz * dz < .36 * .36
                                    || --walking == 0
                                    || client.gui.screen() != null) {
                                walking = 0;
                                client.options.keyUp.setDown(false);
                            } else {
                                client.player.setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
                                client.player.setXRot(0);
                                client.options.keyUp.setDown(true);
                            }
                        }
                        if (client.player != null)
                            highest = Math.max(highest, client.player.getY());
                        if (dig != null && client.player != null && client.gameMode != null) {
                            if (client.level.getBlockState(dig) != miningState
                                    || --mineTicks <= 0) {
                                client.gameMode.stopDestroyBlock();
                                dig = null;
                            } else client.gameMode.continueDestroyBlock(dig, face);
                        }
                        Path file = Path.of("request-" + num);
                        if (!Files.isRegularFile(file)) return;
                        String text = Files.readString(file);
                        String reply = step(client, text);
                        Path tmp = Path.of("probe-output.tmp");
                        Files.writeString(tmp, reply, StandardOpenOption.CREATE_NEW);
                        Files.move(tmp, Path.of("reply-" + num));
                        num++;
                        start = System.nanoTime();
                    } catch (Throwable t) {
                        t.printStackTrace();
                        done = true;
                        client.stop();
                    }
                });
    }

    private String step(Minecraft mc, String text) {
        var p = mc.player;
        var screen = mc.gui.screen();
        String[] a = text.split(" ");
        String state =
                (screen == null ? "-" : screen.getClass().getSimpleName())
                        + " "
                        + (p == null
                                ? "-"
                                : p.getUUID()
                                        + " "
                                        + p.getX()
                                        + " "
                                        + p.getY()
                                        + " "
                                        + p.getZ()
                                        + " "
                                        + p.getHealth()
                                        + " "
                                        + p.getInventory().getSelectedSlot())
                        + " "
                        + (screen == null ? "" : screen.getTitle().getString());
        switch (a[0]) {
            case "stop" -> {
                done = true;
                mc.stop();
            }
            case "status" -> {}
            case "overlay" -> {
                try {
                    var hud = mc.gui.hud;
                    var field = hud.getClass().getDeclaredField("overlayMessageString");
                    field.setAccessible(true);
                    var message = (net.minecraft.network.chat.Component) field.get(hud);
                    return message == null ? "" : message.getString();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            case "watch-casts" -> {
                observedCasts.clear();
                lastCastTick = -1;
                castHistory.clear();
                observedBody = a.length > 1 ? "contribution:raid/beast_" + a[1] + "_0" : "";
                watchCasts = true;
            }
            case "casts" -> {
                return String.join("\n", observedCasts);
            }
            case "cast-log" -> {
                return String.join("\n", castHistory);
            }
            case "stop-casts" -> watchCasts = false;
            case "clear-hover" -> {
                if (mc.gui.screen() == null || Boolean.getBoolean("smoke.interactive"))
                    throw new IllegalStateException("Requires an automated menu test");
                // Feed only this lab client's UI. Never move the desktop pointer.
                mc.mouseHandler.onMove(mc.getWindow().handle(), 0, 0, 0, 0);
            }
            case "maximize" -> SDLVideo.SDL_MaximizeWindow(mc.getWindow().handle());
            case "window" -> {
                var w = mc.getWindow();
                long flags = SDLVideo.SDL_GetWindowFlags(w.handle());
                boolean max =
                        (flags & SDLVideo.SDL_WINDOW_MAXIMIZED) != 0
                                && (flags & SDLVideo.SDL_WINDOW_FULLSCREEN) == 0;
                return w.getWidth() + " " + w.getHeight() + " " + max;
            }
            case "reconnect" -> {
                if (mc.getConnection() != null || mc.getSingleplayerServer() != null) return "busy";
                String address = "127.0.0.1:" + Integer.parseInt(a[1]);
                var info =
                        new net.minecraft.client.multiplayer.ServerData(
                                "Lab",
                                address,
                                net.minecraft.client.multiplayer.ServerData.Type.OTHER);
                net.minecraft.client.gui.screens.ConnectScreen.startConnecting(
                        new net.minecraft.client.gui.screens.TitleScreen(),
                        mc,
                        net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(
                                address),
                        info,
                        false,
                        null);
                return "connecting";
            }
            case "world" ->
                    mc.createWorldOpenFlows()
                            .openWorld(
                                    a[1],
                                    () -> {
                                        throw new IllegalStateException("Failed to open save");
                                    });
            case "leave" -> {
                // Like Minecraft.disconnectFromWorld, notify the connection before unloading
                // scenes.
                if (mc.level != null)
                    mc.level.disconnect(
                            net.minecraft.network.chat.Component.literal("Leave test world"));
                if (mc.isLocalServer()) mc.disconnectWithSavingScreen();
                else mc.disconnectWithProgressScreen();
                mc.gui.setScreen(new net.minecraft.client.gui.screens.TitleScreen());
            }
            case "integrated" -> {
                var server = mc.getSingleplayerServer();
                if (server == null) return "no integrated world";
                return "levels "
                        + server.levelKeys().size()
                        + " "
                        + server.getWorldData().getLevelName();
            }
            case "testCredit", "testInventory", "testExit" -> {
                var server = mc.getSingleplayerServer();
                if (server == null) throw new IllegalStateException("Expected local lab world");
                var command =
                        switch (a[0]) {
                            case "testCredit" ->
                                    "contribution admin balance add RailFox 12 lab true";
                            case "testInventory" -> "give RailFox minecraft:iron_ingot 3";
                            case "testExit" -> "tp RailFox 551.5 81 -109.5";
                            default -> throw new IllegalStateException();
                        };
                server.execute(
                        () ->
                                server.getCommands()
                                        .performPrefixedCommand(
                                                server.createCommandSourceStack(), command));
            }
            case "command" -> mc.getConnection().sendCommand(text.substring(8));
            case "close" -> {
                if (screen != null) screen.onClose();
            }
            case "walkNorth" -> {
                goalX = p.getX();
                goalZ = Double.parseDouble(a[1]);
                walking = 350;
            }
            case "walk" -> {
                goalX = Double.parseDouble(a[1]);
                goalZ = Double.parseDouble(a[2]);
                walking = 470;
            }
            case "movement" -> {
                return walking == 0 ? "stopped" : "walking";
            }
            case "reloadResources" -> mc.reloadResourcePacks();
            case "translation" -> {
                return net.minecraft.network.chat.Component.translatable(a[1]).getString();
            }
            case "aim" -> {
                var pos =
                        new BlockPos(
                                Integer.parseInt(a[1]),
                                Integer.parseInt(a[2]),
                                Integer.parseInt(a[3]));
                var d = Vec3.atCenterOf(pos).subtract(p.getEyePosition());
                p.setYRot((float) Math.toDegrees(Math.atan2(-d.x, d.z)));
                p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
            }
            case "mode" -> {
                return mc.gameMode.getPlayerMode().getName();
            }
            case "height" -> {
                double old = highest;
                highest = p.getY();
                return "" + old;
            }
            case "stats" -> {
                var s = new StringBuilder();
                for (var attribute :
                        java.util.List.of(
                                net.minecraft.world.entity.ai.attributes.Attributes.STEP_HEIGHT,
                                net.minecraft.world.entity.ai.attributes.Attributes
                                        .SAFE_FALL_DISTANCE,
                                net.minecraft.world.entity.ai.attributes.Attributes
                                        .BLOCK_INTERACTION_RANGE,
                                net.minecraft.world.entity.ai.attributes.Attributes.SNEAKING_SPEED,
                                net.minecraft.world.entity.ai.attributes.Attributes
                                        .KNOCKBACK_RESISTANCE,
                                net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED))
                    s.append(p.getAttributeValue(attribute)).append(" ");
                return s.toString();
            }
            case "charged" -> {
                var charge =
                        p.getMainHandItem()
                                .get(
                                        net.minecraft.core.component.DataComponents
                                                .CHARGED_PROJECTILES);
                return String.valueOf(charge != null && !charge.isEmpty());
            }
            case "draw" -> {
                return Integer.toString(p.getTicksUsingItem());
            }
            case "aim-check" -> {
                var stateLine =
                        new StringBuilder().append(p.getYRot()).append(" ").append(p.getXRot());
                for (var e :
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(20),
                                e0 ->
                                        e0
                                                        instanceof
                                                        net.minecraft.world.entity.projectile.arrow
                                                                .AbstractArrow
                                                || e0 instanceof net.minecraft.world.entity.Mob
                                                        && e0.hasCustomName())) {
                    stateLine
                            .append("\n")
                            .append(e.getName().getString())
                            .append(" ")
                            .append(e.getYRot())
                            .append(" ")
                            .append(e.getX())
                            .append(" ")
                            .append(e.getY())
                            .append(" ")
                            .append(e.getZ());
                }
                return stateLine.toString();
            }
            case "hold-use" -> mc.options.keyUse.setDown(a[1].equals("yes"));
            case "halt" -> {
                walking = 0;
                mc.options.keySprint.setDown(false);
                mc.options.keyUp.setDown(false);
            }
            case "sprint" -> mc.options.keySprint.setDown(a[1].equals("yes"));
            case "jump" -> mc.options.keyJump.setDown(a[1].equals("yes"));
            case "sneak" -> mc.options.keyShift.setDown(a[1].equals("yes"));
            case "cooling" -> {
                return String.valueOf(p.getCooldowns().isOnCooldown(p.getMainHandItem()));
            }
            case "dig" -> {
                var hit = p.pick(p.blockInteractionRange(), 1F, false);
                if (!(hit instanceof BlockHitResult target)
                        || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK)
                    return "miss";
                var pos = target.getBlockPos();
                face = target.getDirection();
                boolean ok = mc.gameMode.startDestroyBlock(pos, face);
                if (ok) {
                    miningState = mc.level.getBlockState(pos);
                    dig = pos;
                    mineTicks = 85;
                }
                return ok + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
            }
            case "near" -> {
                var block =
                        net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                .getOptional(
                                        net.minecraft.resources.Identifier.withDefaultNamespace(
                                                a[1]))
                                .orElseThrow();
                int h = Integer.parseInt(a[2]);
                var spots = new java.util.ArrayList<BlockPos>();
                var at = new BlockPos.MutableBlockPos();
                int cx = p.getBlockX(), cz = p.getBlockZ();
                for (int x = cx - 60; x <= cx + 60; x++)
                    for (int z = cz - 60; z <= cz + 60; z++)
                        if (mc.level.getBlockState(at.set(x, h, z)).is(block))
                            spots.add(at.immutable());
                spots.sort(
                        java.util.Comparator.comparingDouble(
                                k -> p.distanceToSqr(Vec3.atCenterOf(k))));
                var out = new StringBuilder();
                for (var k : spots) out.append(k.getX()).append(" ").append(k.getZ()).append("\n");
                return out.toString();
            }
            case "interact" -> {
                var target = p.pick(p.blockInteractionRange(), 1F, false);
                if (!(target instanceof BlockHitResult hit)
                        || hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK)
                    return "miss";
                var pos = hit.getBlockPos();
                mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
                return pos.getX() + " " + pos.getY() + " " + pos.getZ();
            }
            case "look" -> {
                p.setYRot(Float.parseFloat(a[1]));
                p.setXRot(Float.parseFloat(a[2]));
            }
            case "fixed-view" -> {
                // A local camera anchor for the isolated arena only. Don't spawn it in
                // either level, tell the server about it, or change the target player.
                if (Boolean.getBoolean("smoke.interactive") || mc.level == null || p == null)
                    throw new IllegalStateException("Requires the automated motion test");
                if (a.length == 1) {
                    mc.setCameraEntity(p);
                    return mc.getCameraEntity() == p ? "player" : "unexpected";
                }
                var anchor =
                        new net.minecraft.world.entity.Marker(
                                net.minecraft.world.entity.EntityTypes.MARKER, mc.level);
                anchor.snapTo(
                        Double.parseDouble(a[1]),
                        Double.parseDouble(a[2]),
                        Double.parseDouble(a[3]),
                        Float.parseFloat(a[4]),
                        Float.parseFloat(a[5]));
                mc.setCameraEntity(anchor);
                return mc.getCameraEntity() == anchor ? "fixed" : "unexpected";
            }
            case "perspective" ->
                    mc.options.setCameraType(net.minecraft.client.CameraType.valueOf(a[1]));
            case "gear-id" -> {
                var stack = p.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.valueOf(a[1]));
                var wear = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
                return wear == null || wear.assetId().isEmpty()
                        ? "-"
                        : wear.assetId().get().identifier().toString();
            }
            case "compass" -> {
                var stack = p.getInventory().getItem(8);
                var point =
                        stack.get(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER);
                if (point == null || point.target().isEmpty()) return "-";
                var pos = point.target().get().pos();
                return pos.getX() + " " + pos.getZ();
            }
            case "scene" -> {
                var rows = new StringBuilder();
                for (var e :
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(24),
                                e0 ->
                                        e0
                                                instanceof
                                                net.minecraft.world.entity.Display.ItemDisplay)) {
                    var prop = (net.minecraft.world.entity.Display.ItemDisplay) e;
                    var appearance =
                            prop.getItemStack()
                                    .get(
                                            net.minecraft.core.component.DataComponents
                                                    .CUSTOM_MODEL_DATA);
                    if (prop.hasCustomName())
                        rows.append(prop.getCustomName().getString()).append("\n");
                    if (appearance != null)
                        rows.append(appearance.strings())
                                .append(" ")
                                .append(e.isPassenger())
                                .append(" ")
                                .append(e.getYRot())
                                .append("\n");
                }
                return rows.length() == 0 ? "-" : rows.toString();
            }
            case "outlines" -> {
                for (var root :
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(38),
                                e ->
                                        e instanceof net.minecraft.world.entity.monster.Zoglin
                                                && e.isAlive()
                                                && e.getBbWidth() > 1.6)) {
                    long count =
                            root.getPassengers().stream()
                                    .filter(e -> e.isCurrentlyGlowing())
                                    .count();
                    return root.isCurrentlyGlowing() + " " + count;
                }
                return "-";
            }
            case "rigs" -> {
                var data = new StringBuilder();
                for (var root :
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(38),
                                e ->
                                        e instanceof net.minecraft.world.entity.monster.Zoglin
                                                && e.isAlive())) {
                    data.append(root.getName().getString())
                            .append(" @ ")
                            .append(root.getX())
                            .append(" ")
                            .append(root.getY())
                            .append(" ")
                            .append(root.getZ())
                            .append(" ")
                            .append(root.getYRot())
                            .append(" ")
                            .append(root.getBbWidth())
                            .append("x")
                            .append(root.getBbHeight())
                            .append(" hidden=")
                            .append(root.isInvisible())
                            .append(" parts=")
                            .append(root.getPassengers().size())
                            .append(" pick=")
                            .append(mc.crosshairPickEntity == root)
                            .append(" ")
                            .append(((net.minecraft.world.entity.LivingEntity) root).getHealth())
                            .append(" max=")
                            .append(
                                    ((net.minecraft.world.entity.LivingEntity) root)
                                            .getMaxHealth());
                    for (var e : root.getPassengers()) {
                        if (!(e instanceof net.minecraft.world.entity.Display.ItemDisplay prop))
                            continue;
                        var desc =
                                prop.getItemStack()
                                        .get(
                                                net.minecraft.core.component.DataComponents
                                                        .CUSTOM_MODEL_DATA);
                        if (desc != null)
                            data.append(" ")
                                    .append(
                                            desc.strings()
                                                    .getFirst()
                                                    .replace("contribution:raid/beast_", ""));
                    }
                    data.append("\n");
                }
                return data.length() > 0 ? data.toString() : "-";
            }
            case "issued" -> {
                var data = new StringBuilder();
                for (var slot : p.containerMenu.slots) {
                    var stack = slot.getItem();
                    if (stack.isEmpty()) continue;
                    var name = stack.get(net.minecraft.core.component.DataComponents.ITEM_NAME);
                    var custom = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
                    var appearance =
                            stack.get(
                                    net.minecraft.core.component.DataComponents.CUSTOM_MODEL_DATA);
                    data.append(slot.index)
                            .append(" ")
                            .append(name == null ? "-" : name.getString())
                            .append(" custom=")
                            .append(custom == null ? "-" : custom.getString())
                            .append(" hover=")
                            .append(stack.getHoverName().getString())
                            .append(" italic=")
                            .append(stack.getStyledHoverName().getStyle().isItalic())
                            .append(" model=")
                            .append(appearance == null ? "-" : appearance.strings())
                            .append("\n");
                }
                return data.toString();
            }
            case "art" -> {
                var items =
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(24),
                                e -> e instanceof net.minecraft.world.entity.Display.ItemDisplay);
                return items.size() + " " + items.stream().filter(e -> e.isPassenger()).count();
            }
            case "mobs", "talk", "strike" -> {
                var mobs =
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(a[0].equals("mobs") ? 112 : 56),
                                e -> e instanceof net.minecraft.world.entity.Mob && e.isAlive());
                mobs.sort(java.util.Comparator.comparingDouble(entity -> entity.distanceToSqr(p)));
                var rows = new StringBuilder();
                for (var e : mobs) {
                    var mob = (net.minecraft.world.entity.Mob) e;
                    if (a[0].equals("talk")
                            && mob instanceof net.minecraft.world.entity.npc.villager.Villager
                            && e.distanceToSqr(p) < 10) {
                        var hit =
                                new net.minecraft.world.phys.EntityHitResult(
                                        e, e.position().add(0, 1.4, 0));
                        mc.gameMode.interact(p, e, hit, InteractionHand.MAIN_HAND);
                        return "talk";
                    }
                    if (a[0].equals("strike")
                            && e.distanceToSqr(p) <= 9
                            && p.hasLineOfSight(e)
                            && p.getAttackStrengthScale(.5F) > .92F
                            && !(mob instanceof net.minecraft.world.entity.npc.villager.Villager)) {
                        var delta = e.getEyePosition().subtract(p.getEyePosition());
                        p.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                        p.setXRot(
                                (float)
                                        -Math.toDegrees(
                                                Math.atan2(delta.y, Math.hypot(delta.x, delta.z))));
                        mc.gameMode.attack(p, e);
                        p.swing(
                                InteractionHand.MAIN_HAND,
                                p.getMainHandItem().getAttackAnimation(),
                                false);
                        return "strike " + e.getName().getString() + " " + mob.getHealth();
                    }
                    rows.append(mob.getName().getString())
                            .append(" ")
                            .append(mob.getHealth())
                            .append(" ")
                            .append(e.getX())
                            .append(" ")
                            .append(e.getY())
                            .append(" ")
                            .append(e.getZ())
                            .append("\n");
                }
                return rows.toString();
            }
            case "effects" -> {
                var result = new StringBuilder();
                for (var effect : p.getActiveEffects())
                    result.append(effect.getEffect().toString())
                            .append(" ")
                            .append(effect.getDuration())
                            .append(" ");
                return result.toString();
            }
            case "drop" ->
                    mc.getConnection()
                            .send(
                                    new net.minecraft.network.protocol.game
                                            .ServerboundPlayerActionPacket(
                                            net.minecraft.network.protocol.game
                                                    .ServerboundPlayerActionPacket.Action.DROP_ITEM,
                                            BlockPos.ZERO,
                                            Direction.DOWN));
            case "hud" -> {
                if (mc.gui.hud.isHidden() != a[1].equals("off")) mc.gui.hud.toggle();
            }
            case "select" -> p.getInventory().setSelectedSlot(Integer.parseInt(a[1]));
            case "use" -> mc.gameMode.useItem(p, InteractionHand.MAIN_HAND);
            case "block" -> {
                var pos =
                        new BlockPos(
                                Integer.parseInt(a[1]),
                                Integer.parseInt(a[2]),
                                Integer.parseInt(a[3]));
                mc.gameMode.useItemOn(
                        p,
                        InteractionHand.MAIN_HAND,
                        new BlockHitResult(
                                Vec3.atCenterOf(pos).add(0, .5, 0), Direction.UP, pos, false));
            }
            case "floorPatch" -> {
                // Lab movement oracle: inspect only blocks already in the client's view.
                int radius = 43;
                int cx = p.getBlockX(), cz = p.getBlockZ();
                var out = new StringBuilder(cx + " " + cz + "\n");
                var at = new BlockPos.MutableBlockPos();
                for (int z = cz - radius; z <= cz + radius; z++) {
                    for (int x = cx - radius; x <= cx + radius; x++) {
                        boolean clear =
                                !mc.level.getBlockState(at.set(x, 80, z)).isAir()
                                        && mc.level.getBlockState(at.set(x, 81, z)).isAir()
                                        && mc.level.getBlockState(at.set(x, 82, z)).isAir();
                        out.append(clear ? '.' : '#');
                    }
                    out.append('\n');
                }
                return out.toString();
            }
            case "peek" -> {
                var pos =
                        new BlockPos(
                                Integer.parseInt(a[1]),
                                Integer.parseInt(a[2]),
                                Integer.parseInt(a[3]));
                return mc.level.getBlockState(pos).toString();
            }
            case "lore" -> {
                var stack = p.containerMenu.slots.get(Integer.parseInt(a[1])).getItem();
                var lore = stack.get(net.minecraft.core.component.DataComponents.LORE);
                var lines = new StringBuilder();
                if (lore != null)
                    for (var line : lore.lines()) lines.append(line.getString()).append('\n');
                return lines.toString();
            }
            case "cursor" -> {
                var held = p.containerMenu.getCarried();
                return held.isEmpty() ? "-" : held.getHoverName().getString();
            }
            case "read" -> {
                var items = new StringBuilder();
                int i = 0;
                for (var slot : p.containerMenu.slots) {
                    var stack = slot.getItem();
                    if (!stack.isEmpty())
                        items.append(i)
                                .append(' ')
                                .append(stack.getCount())
                                .append(' ')
                                .append(stack.getHoverName().getString())
                                .append('\n');
                    i++;
                }
                return items.toString();
            }
            case "slot", "pick" -> {
                int slot = Integer.parseInt(a[1]);
                var menu = p.containerMenu;
                if (slot != -999 && (slot < 0 || slot >= menu.slots.size()))
                    return "stale " + state + " size=" + menu.slots.size();
                boolean named = a[0].equals("pick");
                if (named) {
                    if (slot < 0
                            || !(screen
                                    instanceof
                                    net.minecraft.client.gui.screens.inventory.ContainerScreen open)
                            || open.getMenu() != menu
                            || slot >= 54) return "stale " + state + " size=" + menu.slots.size();
                    String expected = text.split(" ", 3)[2];
                    String shown = menu.getSlot(slot).getItem().getHoverName().getString();
                    if (!shown.equals(expected) && !shown.equals("◆ " + expected))
                        return "stale " + state + " expected=" + expected + " actual=" + shown;
                }
                mc.gameMode.handleContainerInput(
                        menu.containerId,
                        slot,
                        0,
                        named ? ContainerInput.PICKUP : ContainerInput.valueOf(a[2]),
                        p);
            }
            case "buttons" -> {
                var result = new StringBuilder();
                if (screen != null)
                    for (var child : screen.children())
                        if (child instanceof AbstractWidget w)
                            result.append(w.getMessage().getString())
                                    .append("|")
                                    .append(w.getX())
                                    .append("|")
                                    .append(w.getY())
                                    .append("|")
                                    .append(w.getWidth())
                                    .append("|")
                                    .append(w.getHeight())
                                    .append("|")
                                    .append(w.active)
                                    .append("\n");
                return result.toString();
            }
            case "click" -> {
                var btn =
                        new MouseButtonEvent(
                                Double.parseDouble(a[1]),
                                Double.parseDouble(a[2]),
                                new MouseButtonInfo(
                                        com.mojang.blaze3d.platform.InputConstants
                                                .MOUSE_BUTTON_LEFT,
                                        0));
                if (!screen.mouseClicked(btn, false))
                    throw new IllegalStateException("Click not accepted " + text);
                screen.mouseReleased(btn);
            }
            case "film" -> {
                if (clipName != null || !saving.isDone() || !a[1].matches("[a-z_]+"))
                    throw new IllegalArgumentException(text);
                saving.join();
                clipDuration = Long.parseLong(a[2]);
                if (clipDuration < 1000 || clipDuration > 12000)
                    throw new IllegalArgumentException(text);
                long bytes = 4L * mc.getWindow().getWidth() * mc.getWindow().getHeight();
                limit = (int) Math.min(95L, (704L << 20) / Math.max(1L, bytes));
                if (limit < 10) throw new IllegalStateException("Framebuffer too large");
                interval = Math.max(66L, Math.ceilDiv(clipDuration, (long) limit));
                nextFrame = 0;
                frameTimes.clear();
                clipName = a[1];
                clipStart = System.nanoTime();
                capture(mc);
            }
            case "take" -> {
                return clipName == null ? String.join("\n", frameTimes) : "pending";
            }
            case "saved" -> {
                if (clipName != null || !saving.isDone()) return "pending";
                saving.join();
                return "complete";
            }
            case "shot" -> {
                Screenshot.grab(
                        mc.gameDirectory,
                        a[1] + ".png",
                        mc.gameRenderer.mainRenderTarget(),
                        1,
                        msg -> {});
            }
            default -> throw new IllegalArgumentException(text);
        }
        return state;
    }
}
