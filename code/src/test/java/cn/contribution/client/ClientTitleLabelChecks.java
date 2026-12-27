package cn.contribution.client;

import cn.contribution.title.TitleLabelPayload;

import net.minecraft.network.chat.Component;

import java.util.UUID;

public final class ClientTitleLabelChecks {
    private ClientTitleLabelChecks() {}

    public static void run() {
        var id = UUID.randomUUID();
        var other = UUID.randomUUID();
        var original = Component.literal("[队伍] Player").withColor(0x44FF55);
        ClientTitleLabels.receive(new TitleLabelPayload(id, "开荒先遣队"));
        var combined = ClientTitleLabels.decorate(id, original);
        if (!combined.getString().equals("「开荒先遣队」 [队伍] Player")
                || !combined.getSiblings().getLast().equals(original)
                || !original.getString().equals("[队伍] Player")
                || ClientTitleLabels.decorate(other, original) != original
                || ClientTitleLabels.decorate(id, null) != null)
            throw new AssertionError("Single name tag, style, hidden labels and UUID isolation");
        ClientTitleLabels.receive(new TitleLabelPayload(id, "奇械发明家"));
        if (!ClientTitleLabels.decorate(id, original).getString().equals("「奇械发明家」 [队伍] Player"))
            throw new AssertionError("Label replacement");
        ClientTitleLabels.receive(new TitleLabelPayload(id, ""));
        if (ClientTitleLabels.decorate(id, original) != original)
            throw new AssertionError("Unequip keeps the original name component");
        ClientTitleLabels.receive(new TitleLabelPayload(other, "奇械发明家"));
        ClientTitleLabels.receive(TitleLabelPayload.RESET);
        if (ClientTitleLabels.has(other))
            throw new AssertionError("Backend transfer leaked titles");
        ClientTitleLabels.receive(new TitleLabelPayload(other, "萌新引路人"));
        ClientTitleLabels.clear();
        if (ClientTitleLabels.has(other))
            throw new AssertionError("Disconnected client leaked titles");
    }
}
