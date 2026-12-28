/** Exact design odds under independent RNG draws, not a sample of maps.
 * Each barrel has distinct items, so per-slot probabilities add without double counting.
 */
import assert from "node:assert/strict";

const verifyTokens = (java, tokens) => {
    const flat = java.replace(/\s+/g, " ");
    for (const token of tokens)
        assert(flat.includes(token), "请重新核对搜获池 " + token);
};

function equalWeights(items, weight = 1) {
    assert(items.length);
    return items.map(item => [item, weight / items.length]);
}

function total(pool) {
    return pool.reduce((s, [, probability]) => s + probability, 0);
}

// Same eight retries and stable fallback as RaidCache.different. The fallback
// contains only parts even when the medium-tier pool also contains a bandage.
function distinct(pool, fallback, a, b = null) {
    const excluded = pool.filter(([item]) => item === a || item === b);
    const q = total(excluded);
    const tail = q ** 8;
    const normalized = (1 - tail) / (1 - q);
    const last = fallback.find(item => item !== a && item !== b);
    assert(last);
    return pool.filter(([item]) => item !== a && item !== b)
        .map(([item, p]) => [item, p * normalized + (item === last ? tail : 0)]);
}

export function probabilities(entries, mission, cache) {
    verifyTokens(mission, [
        "tier == 2 && p < 15", "tier == 2 && p < 27", "tier == 1 && p < 6",
        "TROPHIES.get(rng.nextInt(4))", "rng.nextInt(0, 11)", "rng.nextInt(8, 22)",
        "rng.nextInt(20, SALVAGE.size())", "Goods.BADGE, Goods.COMPASS, Goods.RECORD, Goods.BLUEPRINT",
        "roll < 40 ? Goods.HELIX : roll < 72 ? Goods.AMBER : roll < 92 ? Goods.GEODE : Goods.CYAN",
        "int start = tier == 0 ? 0 : 8", "i < start + 3"
    ]);
    verifyTokens(cache, [
        "random.nextInt(100) < 12 + tier * 18", "tier >= 1 || random.nextInt(5) == 0",
        "different(random, tier == 2 ? 1 : 0)", "tier == 2 && random.nextInt(6) == 0",
        "random.nextInt(4) == 0 ? sideTool(random, first) : different(random, 0)",
        "int skip = TOOLS.indexOf(first)", "i < 8", "g != contents[PRIMARY] && g != contents[12]"
    ]);
    const byId = id => {
        const match = entries.find(t => t.id === id);
        assert(match, id);
        return match;
    };
    const parts = entries.filter(t => t.type === "零件");
    const tools = entries.filter(t => t.type === "战术道具");
    const equipment = entries.filter(t => t.type === "防具" || t.type === "武器");
    assert.equal(parts.length, 30);
    const primary = [
        equalWeights(parts.slice(0, 11)),
        [[byId("bandage"), .06], ...equalWeights(parts.slice(8, 22), .94)],
        [[byId("blueprint"), .12], ...equalWeights(["badge","compass","record","blueprint"].map(byId), .15),
            ...equalWeights(parts.slice(20), .73)],
        [[byId("helix"), .40], [byId("amber"), .32], [byId("geode"), .20], [byId("cyan"), .08]]
    ];
    for (const e of entries) {
        e.chances = [0,0,0,0];
        e.whole = [0,0,0,0];
    }
    for (const [tier,pool] of primary.entries()) {
        assert(Math.abs(total(pool)-1) < 1e-10);
        const toolRate = tier === 3 ? .25 : .12 + tier * .18;
        const third = [ .2, 1, 1, 0 ][tier];
        for (const [main,p] of pool) {
            main.chances[tier] += p;
            main.whole[tier] += p;
            const second = [
                ...equalWeights(tools.filter(t => t !== main), toolRate),
                ...distinct(primary[0], parts, main).map(([item,q]) => [item,q*(1-toolRate)])
            ];
            for (const [extra,q] of second) {
                extra.whole[tier] += p*q;
                if (!third) continue;
                const side = tier === 2 ? distinct(primary[1], parts.slice(8), main, extra)
                    : distinct(primary[0], parts, main, extra);
                for (const [item,value] of side) item.whole[tier] += third*p*q*value;
            }
        }
        if (tier === 2) {
            for (const [item,p] of equalWeights(equipment, 1/6)) item.whole[tier] += p;
        }
        const sum = entries.reduce((s,t) => s+t.whole[tier], 0);
        assert(Math.abs(sum-[2.2,3,3+1/6,2][tier]) < 1e-10);
        assert(entries.every(t => t.whole[tier] >= t.chances[tier] && t.whole[tier] <= 1));
    }
}
