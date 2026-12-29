import assert from "node:assert/strict";
import {canvas} from "../art/pixel-canvas.mjs";

// Wiki tables and the pack exporter agree on the offsets, independently of the
// order used to display, price or balance items. Each page loads just one PNG.
export function grid(kind, ids) {
    const unit = kind === "items" ? 16 : 32;
    const columns = 256 / unit;
    assert(["items", "foes"].includes(kind));
    const keys = [...ids].sort();
    assert.equal(keys.length, new Set(keys).size);
    const slots = new Map(keys.map((key, i) =>
        [key, {x: i % columns * unit, y: Math.floor(i / columns) * unit}]));
    return {kind, slots, unit, width: 256, height: Math.ceil(keys.length / columns) * unit};
}

export function atlasPng(kind, sprites) {
    const {width, height, unit, slots} = grid(kind, sprites.keys());
    const palette = {}, sheet = canvas(width, height, palette);
    const colors = new Map();
    for (const [key, {x, y}] of slots) {
        const face = sprites.get(key);
        assert.equal(face.rows.length, unit, key);
        const pixels = face.rows.map(row => {
            assert.equal(row.length, unit, key);
            return Array.from(row, pixel => {
                if (pixel === ".") return ".";
                const color = face.colors[pixel];
                assert(Number.isInteger(color), key);
                if (!colors.has(color)) {
                    const char = String.fromCharCode(512 + colors.size);
                    colors.set(color, char);
                    palette[char] = color;
                }
                return colors.get(color);
            }).join("");
        });
        sheet.paint(x, y, pixels);
    }
    return sheet.png();
}
