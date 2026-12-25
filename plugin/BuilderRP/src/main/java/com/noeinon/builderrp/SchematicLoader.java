package com.noeinon.builderrp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.data.BlockData;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.logging.Logger;

/** Membaca schematic format Sponge (.schem versi 2 dan 3, hasil WorldEdit / FAWE). */
public final class SchematicLoader {

    private SchematicLoader() {
    }

    public static Blueprint load(String id, Path file, Logger log) throws IOException {
        Map<String, Object> root;
        try (InputStream in = Files.newInputStream(file)) {
            root = Nbt.readGzip(in);
        }
        Map<String, Object> schem = Nbt.compound(root.get("Schematic"));
        if (schem == null) {
            schem = root;
        }
        int version = Nbt.intOf(schem.get("Version"), 0);
        if (version != 2 && version != 3) {
            throw new IOException("Bukan format Sponge .schem v2/v3 (Version=" + version + ")");
        }
        int w = Nbt.intOf(schem.get("Width"), 0) & 0xFFFF;
        int h = Nbt.intOf(schem.get("Height"), 0) & 0xFFFF;
        int l = Nbt.intOf(schem.get("Length"), 0) & 0xFFFF;
        if (w == 0 || h == 0 || l == 0) {
            throw new IOException("Ukuran schematic kosong");
        }
        if ((long) w * h * l > 60_000_000L) {
            throw new IOException("Schematic terlalu besar (" + w + "x" + h + "x" + l + ")");
        }

        Map<String, Object> paletteTag;
        byte[] data;
        if (version == 3) {
            Map<String, Object> blocks = Nbt.compound(schem.get("Blocks"));
            if (blocks == null) {
                throw new IOException("Schematic v3 tanpa bagian Blocks");
            }
            paletteTag = Nbt.compound(blocks.get("Palette"));
            data = blocks.get("Data") instanceof byte[] b ? b : null;
        } else {
            paletteTag = Nbt.compound(schem.get("Palette"));
            data = schem.get("BlockData") instanceof byte[] b ? b : null;
        }
        if (paletteTag == null || data == null) {
            throw new IOException("Palet atau data blok tidak ditemukan");
        }

        // Palet: "minecraft:oak_stairs[facing=north]" -> indeks
        int maxIndex = -1;
        for (Object v : paletteTag.values()) {
            maxIndex = Math.max(maxIndex, Nbt.intOf(v, -1));
        }
        BlockData[] palette = new BlockData[maxIndex + 1];
        boolean[] isAir = new boolean[maxIndex + 1];
        int unknown = 0;
        for (Map.Entry<String, Object> en : paletteTag.entrySet()) {
            int idx = Nbt.intOf(en.getValue(), -1);
            if (idx < 0) {
                continue;
            }
            BlockData bd;
            try {
                bd = Bukkit.createBlockData(en.getKey());
            } catch (IllegalArgumentException ex) {
                unknown++;
                log.warning("[" + id + "] blok tidak dikenal, dilewati: " + en.getKey());
                bd = Material.AIR.createBlockData();
            }
            palette[idx] = bd;
            isAir[idx] = bd.getMaterial().isAir();
        }
        for (int i = 0; i < palette.length; i++) {
            if (palette[i] == null) {
                palette[i] = Material.AIR.createBlockData();
                isAir[i] = true;
            }
        }

        // BlockData: varint per blok, urutan (y * length + z) * width + x
        int total = w * h * l;
        int[] blocks = new int[total];
        int pos = 0;
        for (int i = 0; i < total; i++) {
            int value = 0;
            int shift = 0;
            while (true) {
                if (pos >= data.length) {
                    throw new IOException("Data blok terpotong");
                }
                int b = data[pos++] & 0xFF;
                value |= (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    break;
                }
                shift += 7;
                if (shift > 35) {
                    throw new IOException("Varint rusak");
                }
            }
            blocks[i] = value >= 0 && value < palette.length && !isAir[value] ? value : -1;
        }
        if (unknown > 0) {
            log.warning("[" + id + "] " + unknown + " jenis blok tidak dikenal dianggap udara.");
        }
        return new Blueprint(id, w, h, l, palette, blocks);
    }
}
