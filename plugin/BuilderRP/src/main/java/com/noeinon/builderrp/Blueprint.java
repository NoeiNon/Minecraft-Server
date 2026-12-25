package com.noeinon.builderrp;

import org.bukkit.block.data.BlockData;

import java.util.ArrayList;
import java.util.List;

/**
 * Isi sebuah schematic di memori: ukuran, palet blok, dan indeks palet tiap posisi
 * (urutan y, z, x). Blok udara disimpan sebagai -1.
 */
public final class Blueprint {

    /** Satu blok di satu layer, relatif terhadap sudut denah SETELAH rotasi. */
    public record Cell(int dx, int dz, int palette) {
    }

    private final String id;
    private final int width;
    private final int height;
    private final int length;
    private final BlockData[] palette;
    private final int[] blocks;
    private final BlockData[][] rotatedPalettes = new BlockData[4][];
    private final int solidCount;

    public Blueprint(String id, int width, int height, int length, BlockData[] palette, int[] blocks) {
        this.id = id;
        this.width = width;
        this.height = height;
        this.length = length;
        this.palette = palette;
        this.blocks = blocks;
        int n = 0;
        for (int b : blocks) {
            if (b >= 0) {
                n++;
            }
        }
        this.solidCount = n;
        this.rotatedPalettes[0] = palette;
    }

    public String id() {
        return id;
    }

    public int height() {
        return height;
    }

    public int solidCount() {
        return solidCount;
    }

    /** Lebar (sumbu x) setelah rotasi 0-3 (tiap langkah 90 derajat searah jarum jam). */
    public int width(int rot) {
        return (rot & 1) == 0 ? width : length;
    }

    /** Panjang (sumbu z) setelah rotasi. */
    public int length(int rot) {
        return (rot & 1) == 0 ? length : width;
    }

    public int rawWidth() {
        return width;
    }

    public int rawLength() {
        return length;
    }

    /** Palet yang arah bloknya sudah diputar sesuai rotasi. */
    public synchronized BlockData[] palette(int rot) {
        int r = ((rot % 4) + 4) % 4;
        if (rotatedPalettes[r] == null) {
            BlockData[] out = new BlockData[palette.length];
            for (int i = 0; i < palette.length; i++) {
                out[i] = Rotations.rotate(palette[i], r);
            }
            rotatedPalettes[r] = out;
        }
        return rotatedPalettes[r];
    }

    /** Semua blok (bukan udara) pada layer y, dengan posisi sudah diputar. */
    public List<Cell> layer(int y, int rot) {
        List<Cell> out = new ArrayList<>();
        if (y < 0 || y >= height) {
            return out;
        }
        int r = ((rot % 4) + 4) % 4;
        for (int z = 0; z < length; z++) {
            for (int x = 0; x < width; x++) {
                int p = blocks[(y * length + z) * width + x];
                if (p < 0) {
                    continue;
                }
                int dx;
                int dz;
                switch (r) {
                    case 1 -> {
                        dx = length - 1 - z;
                        dz = x;
                    }
                    case 2 -> {
                        dx = width - 1 - x;
                        dz = length - 1 - z;
                    }
                    case 3 -> {
                        dx = z;
                        dz = width - 1 - x;
                    }
                    default -> {
                        dx = x;
                        dz = z;
                    }
                }
                out.add(new Cell(dx, dz, p));
            }
        }
        return out;
    }
}
