"""Beta modpack (StationAPI) names to Tekkit (1.12.2) names.

StationAPI saves blocks and items by name: vanilla ones under its own flattened names (minecraft:grass_block,
minecraft:oak_planks...), ModLoader mods as mod_<Mod>:<number> and StationAPI mods by their own names. Each
entry maps to a Tekkit registry name and metadata (None: keep the old metadata). Anything not listed is dropped
and counted in the converter's report. Matches were checked against Tekkit's item dump (tekkitbots-test/*/items.txt).
"""

# StationAPI's own number <-> name table for vanilla Beta 1.7.3
# (net.modificationstation.stationapi...StationFlatteningItemStackSchema in StationAPI 2.0.0-alpha.6.4)
STATION_VANILLA = [
    'minecraft:air', 'minecraft:stone', 'minecraft:grass_block', 'minecraft:dirt', 'minecraft:cobblestone',
    'minecraft:oak_planks', 'minecraft:sapling', 'minecraft:bedrock', 'minecraft:flowing_water', 'minecraft:water',
    'minecraft:flowing_lava', 'minecraft:lava', 'minecraft:sand', 'minecraft:gravel', 'minecraft:gold_ore',
    'minecraft:iron_ore', 'minecraft:coal_ore', 'minecraft:log', 'minecraft:leaves', 'minecraft:sponge',
    'minecraft:glass', 'minecraft:lapis_ore', 'minecraft:lapis_block', 'minecraft:dispenser', 'minecraft:sandstone',
    'minecraft:note_block', 'minecraft:red_bed', 'minecraft:powered_rail', 'minecraft:detector_rail',
    'minecraft:sticky_piston', 'minecraft:cobweb', 'minecraft:grass', 'minecraft:dead_bush', 'minecraft:piston',
    'minecraft:piston_head', 'minecraft:wool', 'minecraft:moving_piston', 'minecraft:dandelion', 'minecraft:rose',
    'minecraft:brown_mushroom', 'minecraft:red_mushroom', 'minecraft:gold_block', 'minecraft:iron_block',
    'minecraft:double_slab', 'minecraft:slab', 'minecraft:bricks', 'minecraft:tnt', 'minecraft:bookshelf',
    'minecraft:mossy_cobblestone', 'minecraft:obsidian', 'minecraft:torch', 'minecraft:fire', 'minecraft:spawner',
    'minecraft:oak_stairs', 'minecraft:chest', 'minecraft:redstone_wire', 'minecraft:diamond_ore',
    'minecraft:diamond_block', 'minecraft:crafting_table', 'minecraft:wheat', 'minecraft:farmland', 'minecraft:furnace',
    'minecraft:furnace_lit', 'minecraft:oak_sign', 'minecraft:oak_door', 'minecraft:ladder', 'minecraft:rail',
    'minecraft:cobblestone_stairs', 'minecraft:oak_wall_sign', 'minecraft:lever', 'minecraft:oak_pressure_plate',
    'minecraft:iron_door', 'minecraft:stone_pressure_plate', 'minecraft:redstone_ore', 'minecraft:redstone_ore_lit',
    'minecraft:redstone_torch', 'minecraft:redstone_torch_lit', 'minecraft:stone_button', 'minecraft:snow',
    'minecraft:ice', 'minecraft:snow_block', 'minecraft:cactus', 'minecraft:clay', 'minecraft:sugar_cane',
    'minecraft:jukebox', 'minecraft:oak_fence', 'minecraft:carved_pumpkin', 'minecraft:netherrack',
    'minecraft:soul_sand', 'minecraft:glowstone', 'minecraft:nether_portal', 'minecraft:jack_o_lantern',
    'minecraft:cake', 'minecraft:repeater', 'minecraft:repeater_lit', 'minecraft:locked_chest', 'minecraft:oak_trapdoor']
STATION_BLOCK_NUM = {n: i for i, n in enumerate(STATION_VANILLA)}
STATION_ITEMS = ['iron_shovel', 'iron_pickaxe', 'iron_axe', 'flint_and_steel', 'apple', 'bow', 'arrow', 'coal', 'diamond',
    'iron_ingot', 'gold_ingot', 'iron_sword', 'wooden_sword', 'wooden_shovel', 'wooden_pickaxe', 'wooden_axe',
    'stone_sword', 'stone_shovel', 'stone_pickaxe', 'stone_axe', 'diamond_sword', 'diamond_shovel', 'diamond_pickaxe',
    'diamond_axe', 'stick', 'bowl', 'mushroom_stew', 'golden_sword', 'golden_shovel', 'golden_pickaxe', 'golden_axe',
    'string', 'feather', 'gunpowder', 'wooden_hoe', 'stone_hoe', 'iron_hoe', 'diamond_hoe', 'golden_hoe', 'wheat_seeds',
    'wheat', 'bread', 'leather_helmet', 'leather_chestplate', 'leather_leggings', 'leather_boots', 'chainmail_helmet',
    'chainmail_chestplate', 'chainmail_leggings', 'chainmail_boots', 'iron_helmet', 'iron_chestplate', 'iron_leggings',
    'iron_boots', 'diamond_helmet', 'diamond_chestplate', 'diamond_leggings', 'diamond_boots', 'golden_helmet',
    'golden_chestplate', 'golden_leggings', 'golden_boots', 'flint', 'porkchop', 'cooked_porkchop', 'painting',
    'golden_apple', 'oak_sign', 'oak_door', 'bucket', 'water_bucket', 'lava_bucket', 'minecart', 'saddle', 'iron_door',
    'redstone', 'snowball', 'oak_boat', 'leather', 'milk_bucket', 'brick', 'clay_ball', 'sugar_cane', 'paper', 'book',
    'slime_ball', 'chest_minecart', 'furnace_minecart', 'egg', 'compass', 'fishing_rod', 'clock', 'glowstone_dust',
    'cod', 'cooked_cod', 'dye', 'bone', 'sugar', 'cake', 'red_bed', 'repeater', 'cookie', 'map', 'shears']
STATION_ITEM_NUM = {'minecraft:' + n: 256 + i for i, n in enumerate(STATION_ITEMS)}
STATION_ITEM_NUM.update({'minecraft:music_disc_13': 2256, 'minecraft:music_disc_cat': 2257})
# a block's item has the block's number
for n, i in STATION_BLOCK_NUM.items():
    STATION_ITEM_NUM.setdefault(n, i)
STATION_ITEM_NUM['minecraft:redstone_torch_lit'] = 76  # the item is the lit torch

# ---------------------------------------------------------------- mod blocks: old name -> (Tekkit name, meta or None)
# IC2 1.00 (Beta) block ids are the defaults in its IC2.cfg; IC2 Classic in Tekkit keeps the same meta order
# for machines, generators and storage blocks.
IC2_BLOCKS = {
    'blockOreCopper': ('ic2:blockmetal', 0), 'blockOreTin': ('ic2:blockmetal', 1), 'blockOreUran': ('ic2:blockmetal', 2),
    'blockRubWood': ('ic2:blockrubwood', 0), 'blockRubLeaves': ('ic2:leaves', 0), 'blockRubSapling': ('ic2:blockrubsapling', 0),
    'blockRubber': ('ic2:blockrubber', 0), 'blockHarz': ('ic2:blockharz', 0),
    'blockMetal': ('ic2:blockmetal', {0: 7, 1: 8, 2: 9, 3: 10}),                      # copper, tin, bronze, uranium
    'blockMachine': ('ic2:blockmachinelv', {0: 0, 1: 1, 2: 2, 3: 3, 4: 4, 5: 5}),     # casing, iron/electric furnace, macerator, extractor, compressor
    'blockGenerator': ('ic2:blockgenerator', {0: 0, 1: 1, 2: 2, 3: 3, 4: 4}),         # generator, geothermal, water mill, solar, wind mill
    'blockElectric': ('ic2:blockelectric', {0: 0, 1: 1, 2: 2}),                       # BatBox, MFE, MFSU
}
IC2_BLOCK_DEFAULTS = {'blockOreCopper': 249, 'blockOreTin': 248, 'blockOreUran': 247, 'blockRubWood': 243,
                      'blockRubLeaves': 242, 'blockRubSapling': 241, 'blockRubber': 234, 'blockHarz': 240,
                      'blockMetal': 224, 'blockMachine': 250, 'blockGenerator': 246, 'blockElectric': 227}

STATION_MOD_BLOCKS = {
    'buildcraft:oil_still': ('buildcraftenergy:fluid_block_oil', 0),
    'buildcraft:oil_flowing': ('buildcraftenergy:fluid_block_oil', None),
    'buildcraft:frame': ('buildcraftbuilders:frame', 0),
    'buildcraft:quarry': ('buildcraftbuilders:quarry', 'facing'),
    'buildcraft:stirling_engine': ('buildcraftcore:engine', 1),     # BC 1.12 engines: 0 redstone, 1 stirling, 2 combustion
    'buildcraft:redstone_engine': ('buildcraftcore:engine', 0),
    'buildcraft:combustion_engine': ('buildcraftcore:engine', 2),
    'buildcraft:tank': ('buildcraftfactory:tank', 0),
    'buildcraft:pump': ('buildcraftfactory:pump', 0),
    'buildcraft:mining_well': ('buildcraftfactory:mining_well', 0),
    'buildcraft:auto_workbench': ('buildcraftfactory:autoworkbench_item', 0),
    'buildcraft:filler': ('buildcraftbuilders:filler', 0),
    'buildcraft:builder': ('buildcraftbuilders:builder', 0),
    'buildcraft:architect': ('buildcraftbuilders:architect', 0),
    'buildcraft:marker': ('buildcraftcore:marker_volume', 0),
    'ironchests:iron_chest': ('ironchest:iron_chest', 0),
}
HORIZONTAL_META = {'south': 0, 'west': 1, 'north': 2, 'east': 3}
FACING_BYTE = {'down': 0, 'up': 1, 'north': 2, 'south': 3, 'west': 4, 'east': 5}

# ---------------------------------------------------------------- mod items: old name -> (Tekkit name, meta)
IC2_ITEMS = {  # IC2.cfg name -> Tekkit (IC2 Classic) item
    'itemRubber': ('ic2:itemmisc', 450), 'itemHarz': ('ic2:itemharz', 0),
    'itemIngotCopper': ('ic2:itemmisc', 50), 'itemIngotTin': ('ic2:itemmisc', 51), 'itemIngotBronze': ('ic2:itemmisc', 52),
    'itemIngotAdvIron': ('ic2:itemmisc', 53), 'itemIngotUran': ('ic2:itemmisc', 55), 'itemIngotAlloy': ('ic2:itemmisc', 56),
    'itemOreUran': ('ic2:itemmisc', 180),
    'itemDustIron': ('ic2:itemmisc', 0), 'itemDustGold': ('ic2:itemmisc', 1), 'itemDustCopper': ('ic2:itemmisc', 2),
    'itemDustTin': ('ic2:itemmisc', 3), 'itemDustBronze': ('ic2:itemmisc', 4), 'itemDustCoal': ('ic2:itemmisc', 6),
    'itemScrap': ('ic2:itemmisc', 200), 'itemScrapbox': ('ic2:itemscrapbox', 0),
    'itemPartCoalBall': ('ic2:itemmisc', 250), 'itemPartIndustrialDiamond': ('ic2:itemmisc', 253),
    'itemPartCarbonPlate': ('ic2:itemmisc', 256), 'itemPartAlloy': ('ic2:itemmisc', 257), 'itemPartIridium': ('ic2:itemmisc', 258),
    'itemPartCircuit': ('ic2:itemmisc', 451), 'itemPartCircuitAdv': ('ic2:itemmisc', 452),
    'itemTreetap': ('ic2:itemtreetap', 0), 'itemToolWrench': ('ic2:itemtoolwrench', 0),
    'itemCellEmpty': ('ic2:itemcellempty', 0), 'itemCellWater': ('ic2:itemcellempty', 1), 'itemCellLava': ('ic2:itemcellempty', 2),
    'itemToolBronzePickaxe': ('ic2:itemtoolbronzepickaxe', 0), 'itemToolBronzeAxe': ('ic2:itemtoolbronzeaxe', 0),
    'itemToolBronzeSpade': ('ic2:itemtoolbronzespade', 0), 'itemToolBronzeSword': ('ic2:itemtoolbronzesword', 0),
    'itemToolBronzeHoe': ('ic2:itemtoolbronzehoe', 0), 'itemArmorRubBoots': ('ic2:itemarmorrubboots', 0),
    'itemArmorBronzeHelmet': ('ic2:itemarmorbronzehelmet', 0), 'itemArmorBronzeChestplate': ('ic2:itemarmorbronzechestplate', 0),
    'itemArmorBronzeLegs': ('ic2:itemarmorbronzelegs', 0), 'itemArmorBronzeBoots': ('ic2:itemarmorbronzeboots', 0),
}
BC_PIPE_MATERIAL = {'wooden': 'wood', 'cobblestone': 'cobble', 'stone': 'stone', 'iron': 'iron', 'golden': 'gold',
                    'diamond': 'diamond', 'obsidian': 'obsidian', 'sandstone': 'sandstone', 'quartz': 'quartz',
                    'emerald': 'emerald', 'lapis': 'lapis', 'clay': 'clay', 'void': 'void'}
STATION_MOD_ITEMS = {
    'buildcraft:wooden_gear': ('buildcraftcore:gear_wood', 0), 'buildcraft:stone_gear': ('buildcraftcore:gear_stone', 0),
    'buildcraft:iron_gear': ('buildcraftcore:gear_iron', 0), 'buildcraft:gold_gear': ('buildcraftcore:gear_gold', 0),
    'buildcraft:diamond_gear': ('buildcraftcore:gear_diamond', 0), 'buildcraft:wrench': ('buildcraftcore:wrench', 0),
    'ironchests:iron_chest': ('ironchest:iron_chest', 0),
}
for name, (to, m) in STATION_MOD_BLOCKS.items():  # a block's item
    if isinstance(m, int):
        STATION_MOD_ITEMS.setdefault(name, (to, m))
for old, new in BC_PIPE_MATERIAL.items():
    for kind in ('item', 'fluid', 'power'):
        STATION_MOD_ITEMS['buildcraft:%s_%s_pipe' % (old, kind)] = ('buildcrafttransport:pipe_%s_%s' % (new, kind), 0)


def read_ic2_cfg(path):
    """IC2.cfg -> {block id: name}, {item id as saved (config + 256): name}."""
    blocks, items, sect = {}, {}, None
    try:
        for line in open(path, encoding='utf8', errors='replace'):
            s = line.strip()
            if s.endswith('{'):
                sect = s[:-1].strip()
            elif '=' in s and sect in ('block', 'item'):
                k, v = s.split('=', 1)
                if v.strip().isdigit():
                    (blocks if sect == 'block' else items)[int(v) + (256 if sect == 'item' else 0)] = k.strip()
    except OSError:
        pass
    if not blocks:
        blocks = {v: k for k, v in IC2_BLOCK_DEFAULTS.items()}
    return blocks, items

# Mo' Creatures: the Beta mod's entity names -> Tekkit's (lower case, a few renamed)
MOCREATURES = {'ogre': 'greenogre', 'wildwolf': 'wwolf', 'fireogre': 'fireogre', 'caveogre': 'caveogre',
               'horse': 'wildhorse', 'polarbear': 'wildpolarbear', 'bear': 'grizzlybear', 'bigcat': 'lion',
               'fishy': 'fishy', 'scorpion': 'dirtscorpion'}
