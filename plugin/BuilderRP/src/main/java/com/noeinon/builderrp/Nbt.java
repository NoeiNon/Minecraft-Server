package com.noeinon.builderrp;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/** Pembaca NBT minimal (cukup untuk file schematic .schem). Compound = Map, list = List, array = byte[]/int[]/long[]. */
public final class Nbt {

    private Nbt() {
    }

    /** Membaca file NBT ber-gzip dan mengembalikan isi compound akar. */
    public static Map<String, Object> readGzip(InputStream raw) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            int type = in.readUnsignedByte();
            if (type != 10) {
                throw new IOException("Akar NBT bukan compound");
            }
            in.readUTF();   // nama akar, diabaikan
            return readCompound(in);
        }
    }

    private static Map<String, Object> readCompound(DataInputStream in) throws IOException {
        Map<String, Object> map = new HashMap<>();
        while (true) {
            int type = in.readUnsignedByte();
            if (type == 0) {
                return map;
            }
            String name = in.readUTF();
            map.put(name, readValue(in, type));
        }
    }

    private static Object readValue(DataInputStream in, int type) throws IOException {
        switch (type) {
            case 1:
                return in.readByte();
            case 2:
                return in.readShort();
            case 3:
                return in.readInt();
            case 4:
                return in.readLong();
            case 5:
                return in.readFloat();
            case 6:
                return in.readDouble();
            case 7: {
                byte[] b = new byte[checkLength(in.readInt())];
                in.readFully(b);
                return b;
            }
            case 8:
                return in.readUTF();
            case 9: {
                int elem = in.readUnsignedByte();
                int len = checkLength(in.readInt());
                List<Object> list = new ArrayList<>();
                for (int i = 0; i < len; i++) {
                    list.add(readValue(in, elem));
                }
                return list;
            }
            case 10:
                return readCompound(in);
            case 11: {
                int[] a = new int[checkLength(in.readInt())];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readInt();
                }
                return a;
            }
            case 12: {
                long[] a = new long[checkLength(in.readInt())];
                for (int i = 0; i < a.length; i++) {
                    a[i] = in.readLong();
                }
                return a;
            }
            default:
                throw new IOException("Tipe NBT tidak dikenal: " + type);
        }
    }

    private static int checkLength(int len) throws IOException {
        if (len < 0 || len > 200_000_000) {
            throw new IOException("Panjang array NBT tidak wajar: " + len);
        }
        return len;
    }

    // ---- helper baca angka dengan tipe apa pun

    public static int intOf(Object o, int def) {
        return o instanceof Number n ? n.intValue() : def;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> compound(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : null;
    }
}
