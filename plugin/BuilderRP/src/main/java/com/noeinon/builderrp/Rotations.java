package com.noeinon.builderrp;

import org.bukkit.Axis;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Wall;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Memutar arah blok (tangga, pintu, pagar, dll) searah jarum jam, kelipatan 90 derajat. */
public final class Rotations {

    private static final List<BlockFace> RING = List.of(
            BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
            BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST,
            BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST,
            BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST);

    private Rotations() {
    }

    public static BlockData rotate(BlockData data, int steps) {
        BlockData out = data.clone();
        for (int i = 0; i < ((steps % 4) + 4) % 4; i++) {
            out = rotateOnce(out);
        }
        return out;
    }

    private static BlockData rotateOnce(BlockData d) {
        if (d instanceof Directional dir) {
            BlockFace n = cw(dir.getFacing());
            if (dir.getFaces().contains(n)) {
                dir.setFacing(n);
            }
        }
        if (d instanceof Rotatable rot) {
            int i = RING.indexOf(rot.getRotation());
            if (i >= 0) {
                rot.setRotation(RING.get((i + 4) % 16));
            }
        }
        if (d instanceof Orientable ori) {
            if (ori.getAxis() == Axis.X) {
                ori.setAxis(Axis.Z);
            } else if (ori.getAxis() == Axis.Z) {
                ori.setAxis(Axis.X);
            }
        }
        if (d instanceof Wall wall) {
            Wall.Height n = wall.getHeight(BlockFace.NORTH);
            Wall.Height e = wall.getHeight(BlockFace.EAST);
            Wall.Height s = wall.getHeight(BlockFace.SOUTH);
            Wall.Height w = wall.getHeight(BlockFace.WEST);
            wall.setHeight(BlockFace.EAST, n);
            wall.setHeight(BlockFace.SOUTH, e);
            wall.setHeight(BlockFace.WEST, s);
            wall.setHeight(BlockFace.NORTH, w);
        } else if (d instanceof MultipleFacing mf) {
            Set<BlockFace> had = new HashSet<>(mf.getFaces());
            for (BlockFace f : mf.getAllowedFaces()) {
                mf.setFace(f, false);
            }
            for (BlockFace f : had) {
                BlockFace n = cw(f);
                if (mf.getAllowedFaces().contains(n)) {
                    mf.setFace(n, true);
                }
            }
        }
        return d;
    }

    private static BlockFace cw(BlockFace f) {
        return switch (f) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> f;
        };
    }
}
