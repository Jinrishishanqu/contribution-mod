package smoke;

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

/**
 * Lab-only client entrypoint. Accepts scripted game inputs only inside its own disposable instance.
 */
public final class UiSmokeProbe implements ClientModInitializer {
    private long start = System.nanoTime();
    private int num;
    private double goalX, goalZ;
    private int walking;
    private boolean done;

    @Override
    public void onInitializeClient() {
        if (FabricLoader.getInstance().isModLoaded("contribution")
                != Boolean.getBoolean("smoke.modded"))
            throw new IllegalStateException("Wrong test client");
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> {
                    if (done) return;
                    try {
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
                            case "testExit" -> "tp RailFox 520.5 81 57.5";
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
            case "compass" -> {
                var stack = p.getInventory().getItem(8);
                var point =
                        stack.get(net.minecraft.core.component.DataComponents.LODESTONE_TRACKER);
                if (point == null || point.target().isEmpty()) return "-";
                var pos = point.target().get().pos();
                return pos.getX() + " " + pos.getZ();
            }
            case "mobs", "talk", "strike" -> {
                var mobs =
                        mc.level.getEntities(
                                p,
                                p.getBoundingBox().inflate(56),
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
            case "slot" ->
                    mc.gameMode.handleContainerInput(
                            p.containerMenu.containerId,
                            Integer.parseInt(a[1]),
                            0,
                            ContainerInput.valueOf(a[2]),
                            p);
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
            case "shot" ->
                    Screenshot.grab(
                            mc.gameDirectory,
                            a[1] + ".png",
                            mc.gameRenderer.mainRenderTarget(),
                            1,
                            msg -> {});
            default -> throw new IllegalArgumentException(text);
        }
        return state;
    }
}
