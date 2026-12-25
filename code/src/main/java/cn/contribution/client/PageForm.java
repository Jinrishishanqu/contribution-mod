package cn.contribution.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.input.InputControlHandlers;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.action.Action;
import net.minecraft.server.dialog.input.SingleOptionInput;
import net.minecraft.server.dialog.input.TextInput;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.IntFunction;

/**
 * Keep live editors (including the selection and IME state) when the window is resized. Vanilla
 * still resolves templates and creates the click events at the time of the press.
 */
final class PageForm {
    private final Map<String, Action.ValueGetter> values = new HashMap<>();
    private final List<IntFunction<LayoutElement>> rows = new ArrayList<>();

    PageForm(Screen screen, Font font, List<Input> inputs) {
        for (int i = 0; i < inputs.size(); ) {
            int count = columns(inputs, i);
            var cells = new ArrayList<IntFunction<LayoutElement>>();
            for (int j = 0; j < count; j++) cells.add(field(screen, font, inputs.get(i++)));
            rows.add(
                    w -> {
                        var group = LinearLayout.horizontal().spacing(6);
                        int size = (w + 6) / count - 6;
                        for (var cell : cells) group.addChild(cell.apply(size));
                        return group;
                    });
        }
    }

    private static int columns(List<Input> inputs, int i) {
        if (i + 2 < inputs.size()
                && inputs.get(i).key().equals("x")
                && inputs.get(i + 1).key().equals("y")
                && inputs.get(i + 2).key().equals("z")) return 3;
        if (i + 1 < inputs.size()
                && inputs.get(i).control() instanceof SingleOptionInput
                && inputs.get(i + 1).control() instanceof SingleOptionInput) return 2;
        return 1;
    }

    private IntFunction<LayoutElement> field(Screen screen, Font font, Input input) {
        if (input.control() instanceof TextInput text && text.multiline().isEmpty()) {
            var editor = new UiKit.Field(font, 0, 0, text.width(), 20, text.label());
            editor.setMaxLength(text.maxLength());
            editor.setValue(text.initial());
            values.put(input.key(), Action.ValueGetter.of(editor::getValue));
            return w -> {
                var box = LinearLayout.vertical().spacing(3);
                if (text.labelVisible()) {
                    if (w >= 220 && text.maxLength() >= 16 && font.width(text.label()) < w - 76) {
                        var heading = LinearLayout.horizontal();
                        heading.addChild(new StringWidget(text.label(), font));
                        var counter = new StringWidget(70, 9, Component.empty(), font);
                        heading.addChild(
                                counter, s -> s.paddingLeft(w - 70 - font.width(text.label())));
                        editor.setResponder(
                                value -> counter.setMessage(length(value, text.maxLength())));
                        counter.setMessage(length(editor.getValue(), text.maxLength()));
                        box.addChild(heading);
                    } else box.addChild(new MultiLineTextWidget(text.label(), font).setMaxWidth(w));
                } else editor.setHint(text.label());

                editor.setWidth(w);
                box.addChild(editor);
                return box;
            };
        }
        if (input.control() instanceof SingleOptionInput choice && !choice.entries().isEmpty()) {
            var options = choice.entries();
            int[] selected = {choice.initial().map(options::indexOf).orElse(0)};
            values.put(input.key(), Action.ValueGetter.of(() -> options.get(selected[0]).id()));
            return w -> {
                var box = LinearLayout.vertical().spacing(3);
                if (choice.labelVisible())
                    box.addChild(new MultiLineTextWidget(choice.label(), font).setMaxWidth(w));
                var row = LinearLayout.horizontal().spacing(3);
                var label =
                        UiKit.button(
                                        options.get(selected[0]).displayOrDefault(),
                                        b -> {
                                            selected[0] = (selected[0] + 1) % options.size();
                                            b.setMessage(
                                                    options.get(selected[0]).displayOrDefault());
                                        })
                                .size(w - 50, 20)
                                .tooltip(Tooltip.create(Component.literal("选择下一项")))
                                .build();
                row.addChild(
                        UiKit.button(
                                        Component.literal("<"),
                                        b -> {
                                            selected[0] =
                                                    Math.floorMod(selected[0] - 1, options.size());
                                            label.setMessage(
                                                    options.get(selected[0]).displayOrDefault());
                                        })
                                .size(22, 20)
                                .tooltip(Tooltip.create(Component.literal("上一项")))
                                .build());
                row.addChild(label);
                row.addChild(
                        UiKit.button(
                                        Component.literal(">"),
                                        b -> {
                                            selected[0] = (selected[0] + 1) % options.size();
                                            label.setMessage(
                                                    options.get(selected[0]).displayOrDefault());
                                        })
                                .size(22, 20)
                                .tooltip(Tooltip.create(Component.literal("下一项")))
                                .build());
                box.addChild(row);
                return box;
            };
        }
        var nativeRow = LinearLayout.vertical();
        InputControlHandlers.createHandler(
                input.control(),
                screen,
                (widget, value) -> {
                    nativeRow.addChild(widget);
                    values.put(input.key(), value);
                });
        return w -> nativeRow;
    }

    private static Component length(String value, int limit) {
        return Component.literal(value.length() + " / " + limit)
                .withColor((value.length() >= limit ? UiKit.GOLD : UiKit.MUTED) & 0xffffff);
    }

    void arrange(LinearLayout group, int width) {
        for (var row : rows) group.addChild(row.apply(width));
    }

    Optional<ClickEvent> resolve(Optional<Action> action) {
        return action.flatMap(a -> a.createAction(values));
    }
}
