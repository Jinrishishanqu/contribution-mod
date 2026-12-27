package cn.contribution.raid;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Bounded presentation channel. An input contains just the one-use page id and a slot. */
public final class RaidNetwork {
    private RaidNetwork() {}

    public record Board(RaidFrame frame) implements CustomPacketPayload {
        public static final Type<Board> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("contribution", "raid_board_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Board> CODEC =
                StreamCodec.of(
                        (buf, value) -> write(buf, value.frame), buf -> new Board(read(buf)));

        @Override
        public Type<Board> type() {
            return TYPE;
        }
    }

    public record Input(UUID token, int slot) implements CustomPacketPayload {
        public static final Type<Input> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath("contribution", "raid_input_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Input> CODEC =
                StreamCodec.of(
                        (buf, value) -> {
                            buf.writeUUID(value.token);
                            buf.writeByte(value.slot);
                        },
                        buf -> new Input(buf.readUUID(), buf.readUnsignedByte()));

        @Override
        public Type<Input> type() {
            return TYPE;
        }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Board.TYPE, Board.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Input.TYPE, Input.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
                Input.TYPE,
                (input, context) -> {
                    var engine = RaidEngine.current();
                    var player = context.player();
                    if (engine == null || !engine.online(player)) return;
                    if (input.slot() == 255) engine.console.closed(player, input.token());
                    else if (input.slot() < 54)
                        engine.console.click(player, input.token(), input.slot(), false);
                });
    }

    static boolean supports(ServerPlayer p) {
        return ServerPlayNetworking.canSend(p, Board.TYPE);
    }

    static void show(ServerPlayer p, RaidFrame frame) {
        ServerPlayNetworking.send(p, new Board(frame));
    }

    static void dismiss(ServerPlayer p, UUID token) {
        if (supports(p)) show(p, new RaidFrame(token, "", "", "", List.of()));
    }

    private static void write(RegistryFriendlyByteBuf buf, RaidFrame frame) {
        buf.writeUUID(frame.token());
        buf.writeUtf(frame.title(), 64);
        buf.writeUtf(frame.note(), 256);
        buf.writeUtf(frame.balance(), 100);
        buf.writeByte(frame.cells().size());
        for (var cell : frame.cells()) {
            buf.writeByte(cell.slot());
            buf.writeUtf(cell.icon(), 80);
            buf.writeUtf(cell.name(), 72);
            buf.writeUtf(cell.caption(), 156);
            buf.writeEnum(cell.tone());
            buf.writeBoolean(cell.action());
            buf.writeBoolean(cell.selected());
            buf.writeByte(cell.lines().size());
            for (var line : cell.lines()) buf.writeUtf(line, 256);
        }
    }

    private static RaidFrame read(RegistryFriendlyByteBuf buf) {
        var id = buf.readUUID();
        var title = buf.readUtf(64);
        var note = buf.readUtf(256);
        var balance = buf.readUtf(100);
        int size = buf.readUnsignedByte();
        if (size > 54) throw new IllegalArgumentException("Invalid raid board size");
        var items = new ArrayList<RaidFrame.Cell>(size);
        for (int i = 0; i < size; i++) {
            int slot = buf.readUnsignedByte();
            var icon = buf.readUtf(80);
            var name = buf.readUtf(72);
            var caption = buf.readUtf(156);
            var tone = buf.readEnum(RaidFrame.Tone.class);
            boolean action = buf.readBoolean(), active = buf.readBoolean();
            int n = buf.readUnsignedByte();
            if (n > 10) throw new IllegalArgumentException("Invalid raid tooltip size");
            var lore = new ArrayList<String>(n);
            for (int k = 0; k < n; k++) lore.add(buf.readUtf(256));
            items.add(new RaidFrame.Cell(slot, icon, name, caption, lore, tone, action, active));
        }
        return new RaidFrame(id, title, note, balance, items);
    }
}
