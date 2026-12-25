package smoke;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

import org.lwjgl.sdl.SDLVideo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/** Test-only Fabric mod. It has no dependency on the contribution JAR or internal fields. */
public final class UiSmokeProbe implements ClientModInitializer {
    private record Probe(String id, String command, String type, String title) {}

    private final List<Probe> plan = new ArrayList<>();
    private final long start = System.nanoTime();
    private final boolean modded = Boolean.getBoolean("smoke.modded");
    private final boolean maximized = Boolean.getBoolean("smoke.maximized");
    private boolean awaiting, capturing, finished, inputChecked;
    private boolean firstTick = true, firstWorld = true;
    private int ready, index, stable;
    private long sent;
    private static final Path TRACE = Path.of("checks.tsv");
    private static final Path PHASES = Path.of("phases.tsv");

    private void phase(String label) throws IOException {
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        Files.writeString(
                PHASES,
                elapsed + "\t" + label + "\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    @Override
    public void onInitializeClient() {
        try {
            phase("probe-initialized");
            for (String row : Files.readAllLines(Path.of("plan.tsv"))) {
                String[] f = row.split("\t", -1);
                plan.add(new Probe(f[0], f[1], f[2], f[3]));
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Missing test plan", ex);
        }
        ClientTickEvents.END_CLIENT_TICK.register(
                client -> {
                    if (finished) return;
                    try {
                        step(client);
                    } catch (Throwable failure) {
                        failure.printStackTrace();
                        finished = true;
                        client.stop();
                    }
                });
    }

    private void step(Minecraft client) throws Exception {
        if (firstTick) {
            firstTick = false;
            phase("first-tick");
        }
        if (firstWorld && client.level != null) {
            firstWorld = false;
            phase("world-attached");
        }
        long now = System.nanoTime();
        if (now - start > 300_000_000_000L)
            throw new IllegalStateException("Client watchdog at step " + index);
        if (capturing
                || client.level == null
                || client.player == null
                || client.getConnection() == null
                || client.gui.overlay() != null) return;
        if (client.gui.screen() instanceof PauseScreen) client.gui.setScreen(null);
        var w = client.getWindow();
        if (++ready < 75) {
            if (ready == 1 || ready == 20 || ready == 60) phase("ready-ticks-" + ready);
            if (maximized && (ready == 10 || ready == 50)) {
                phase("maximize-request");
                SDLVideo.SDL_MaximizeWindow(w.handle());
            }
            return;
        }
        if (ready == 75) {
            phase("verify-client-mode");
            if (FabricLoader.getInstance().isModLoaded("contribution") != modded)
                throw new IllegalStateException("Wrong client mode");
            if (!modded
                    && client.getResourceManager()
                            .getResource(
                                    Identifier.fromNamespaceAndPath(
                                            "contribution", "lang/en_us.json"))
                            .isPresent())
                throw new IllegalStateException("Unexpected contribution resource pack");
            System.out.println("SMOKE_CONNECTED modded=" + modded);
            phase("client-mode-verified");
        }
        if (index == plan.size()) {
            Files.writeString(Path.of("finished.txt"), Integer.toString(index));
            phase("request-stop");
            finished = true;
            client.stop();
            return;
        }
        Probe expected = plan.get(index);
        if (!awaiting) {
            phase("open-" + expected.id);
            if (client.gui.screen() != null) client.gui.setScreen(null);
            client.gui.toastManager().clear();
            client.getConnection().sendCommand(expected.command);
            sent = now;
            stable = 0;
            awaiting = true;
            System.out.println("SMOKE_REQUEST " + expected.id);
            return;
        }
        Screen screen = client.gui.screen();
        if (expected.type.equals("deny")) {
            if (screen != null)
                throw new IllegalStateException("Unexpected privileged screen at " + expected.id);
            if (now - sent > 2_000_000_000L && expected.id.equals("revoke")
                    && client.getConnection().getCommands().getRoot().getChild("deop") != null)
                throw new IllegalStateException("Server did not revoke test permissions");
            if (now - sent > 2_000_000_000L)
                finish(
                        expected,
                        "deny",
                        w.getWidth(),
                        w.getHeight(),
                        w.getGuiScaledWidth(),
                        w.getGuiScaledHeight());
            return;
        }
        if (now - sent > 18_000_000_000L)
            throw new IllegalStateException(
                    "Timed out at "
                            + expected.id
                            + " screen="
                            + (screen == null ? "none" : screen.getClass().getSimpleName())
                            + " titleMatches="
                            + (screen != null
                                    && screen.getTitle().getString().contains(expected.title)));
        if (screen == null
                || !List.of(expected.type.split(",")).contains(screen.getClass().getSimpleName())
                || !screen.getTitle().getString().contains(expected.title)) {
            stable = 0;
            return;
        }
        if (++stable < 12 || now - sent < 750_000_000L) return;
        if (modded && !inputChecked && expected.id.equals("long-query")) {
            String text = expected.command.substring("contribution hub find ".length());
            assertInput(screen, text);
            screen.resize(w.getGuiScaledWidth() + 1, w.getGuiScaledHeight() + 1);
            screen.resize(w.getGuiScaledWidth(), w.getGuiScaledHeight());
            assertInput(screen, text);
            inputChecked = true;
            System.out.println("SMOKE_EDIT_RETAINED");
            return;
        }
        if (maximized) {
            long flags = SDLVideo.SDL_GetWindowFlags(w.handle());
            if ((flags & SDLVideo.SDL_WINDOW_MAXIMIZED) == 0
                    || (flags & SDLVideo.SDL_WINDOW_FULLSCREEN) != 0)
                throw new IllegalStateException("Maximized window expected");
        }
        checkBounds(screen, w.getGuiScaledWidth(), w.getGuiScaledHeight());
        phase("capture-" + expected.id);
        capturing = true;
        Screenshot.grab(
                client.gameDirectory,
                expected.id + ".png",
                client.gameRenderer.mainRenderTarget(),
                1,
                msg ->
                        client.execute(
                                () -> {
                                    try {
                                        finish(
                                                expected,
                                                screen.getClass().getSimpleName(),
                                                w.getWidth(),
                                                w.getHeight(),
                                                w.getGuiScaledWidth(),
                                                w.getGuiScaledHeight());
                                    } catch (IOException ex) {
                                        throw new IllegalStateException(
                                                "Cannot record screenshot", ex);
                                    }
                                }));
    }

    private static void assertInput(ContainerEventHandler root, String expected) {
        var editor = findEditor(root);
        if (editor == null || !expected.equals(editor.getValue()))
            throw new IllegalStateException("Search input missing after layout");
    }

    private static EditBox findEditor(ContainerEventHandler root) {
        for (var node : root.children()) {
            if (node instanceof EditBox box) return box;
            if (node instanceof ContainerEventHandler nested) {
                EditBox box = findEditor(nested);
                if (box != null) return box;
            }
        }
        return null;
    }

    private static void checkBounds(Screen screen, int width, int height) {
        // Scroll containers intentionally hold children outside the clipped viewport.
        if (!List.of("ContributionScreen", "StockAnalysisScreen", "StockScreen", "ShopScreen")
                .contains(screen.getClass().getSimpleName())) return;
        var visible = new ArrayList<AbstractWidget>();
        for (var child : screen.children()) {
            if (!(child instanceof Button control) || !control.visible || !control.active) continue;
            if (control.getX() < 0
                    || control.getY() < 0
                    || control.getRight() > width
                    || control.getBottom() > height)
                throw new IllegalStateException("Button outside " + width + "x" + height);
            for (var other : visible) {
                if (other.getX() < control.getRight()
                        && control.getX() < other.getRight()
                        && other.getY() < control.getBottom()
                        && control.getY() < other.getBottom())
                    throw new IllegalStateException(
                            "Overlapping controls on " + screen.getClass().getSimpleName());
            }
            visible.add(control);
        }
    }

    private void finish(
            Probe expected, String actual, int width, int height, int guiWidth, int guiHeight)
            throws IOException {
        Files.writeString(
                TRACE,
                expected.id
                        + "\t"
                        + actual
                        + "\t"
                        + width
                        + "\t"
                        + height
                        + "\t"
                        + guiWidth
                        + "\t"
                        + guiHeight
                        + "\n",
                StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
        System.out.println("SMOKE_OBSERVED " + expected.id + " " + actual);
        capturing = false;
        awaiting = false;
        index++;
    }
}
