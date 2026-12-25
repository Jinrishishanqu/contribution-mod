"""Hand-built work sessions, in accepted actions per busy hour before downtime.

A single session has one coherent work order. Weights are scenarios, not telemetry.
"""
from random import Random

WORK = {
    "建筑": [
        (3, {"place/stone":1350,"place/oak_slab":400,"mine/stone":250}),
        (3, {"place/stone_bricks":1040,"place/stone":420,"place/oak_slab":120}),
        (2, {"place/glass":800,"place/sea_lantern":120,"place/stone":270}),
        (1, {"mine/oak_log":420,"place/oak_slab":600}),
    ],
    "红石工程": [
        (3, {"place/redstone_wire":460,"place/repeater":96,"place/comparator":78,"place/piston":130}),
        (2, {"craft/observer":192,"place/observer":150,"place/sticky_piston":96,"place/redstone_wire":180}),
        (2, {"craft/crafter":48,"craft/dropper":110,"place/hopper":160,"place/comparator":64}),
        (1, {"place/rail":470,"place/powered_rail":148,"place/redstone_wire":90}),
    ],
    "掘进": [
        (5, {"mine/stone":16000}), (2, {"mine/deepslate":1800}),
        (1, {"mine/end_stone":3100}), (1, {"mine/sand":8000}),
        (1, {"mine/obsidian":150}),
    ],
    "石层采钻": [
        (3, {"mine/stone":3000,"premium/diamond_ore":32}),
        (2, {"mine/deepslate":1350,"mine/stone":580,"premium/diamond_ore":21}),
    ],
    "下界采矿": [(1, {"mine/netherrack":8000,"premium/ancient_debris":12})],
    "探索": [
        (4, {"event/explore/biome":6,"event/explore/structure":3,
             "event/logistics/distance/elytra":20000000000,"event/entity/kill_hostile":62}),
        (2, {"event/collect/archaeology":12,"event/explore/structure":2}),
        (2, {"event/explore/vault":4,"event/entity/kill_hostile":135}),
        (1, {"event/collect/fishing":46}),
    ],
    "轻度协作": [
        (4, {"event/service/villager_trade":142,"event/modify/anvil_repair":5}),
        (3, {"place/powered_rail":160,"place/rail":560}),
        (2, {"craft/hopper":190,"place/hopper":142,"place/sea_lantern":94}),
        (1, {"event/collect/fishing":62}),
    ],
    "农业": [
        *((2, {"mine/"+crop:1050,"place/"+crop:1050}) for crop in
          ("wheat","carrots","potatoes","nether_wart")),
        (2, {"event/entity/breed":50,"event/entity/shear":104}),
        (1, {"event/entity/honey":26,"event/farm/till":270}),
        (1, {"mine/oak_log":900}),
    ],
    "挂机": [(1,{})],
}


class Projects:
    """Continue part of the same player's project on a later visit."""
    def __init__(self, seed):
        self.rng = Random(seed + 12001)
        self.last = {}

    def select(self, player, day, role):
        prev, profile = self.last.get((player, role), (-100, None))
        if day - prev > 5 or self.rng.random() >= .55:
            weights, choices = zip(*WORK[role])
            profile = self.rng.choices(choices, weights)[0]
        self.last[player, role] = (day, profile)
        return profile
