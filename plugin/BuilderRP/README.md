# BuilderRP

Plugin Paper/Purpur 1.21.x untuk sistem **builder roleplay**: schematic (rumah yang dibeli) tetap di server,
builder hanya melihat **hologram blueprint** per layer dan membangunnya blok demi blok.
File schematic tidak pernah dikirim ke pemain.

## Build
```
.\gradlew build        # jar ada di build\libs\BuilderRP-0.1.1.jar
```
Taruh jar di `plugins/` server, restart, lalu taruh file `.schem` di `plugins/BuilderRP/schematics/`.

## Alur RP
1. Klien beli tanah dan memilih rumah (mis. Rumah A), lalu memanggil builder.
2. Builder: `/bld menu <nama klien>` -> klik rumahnya -> dapat item **Blueprint**.
3. Klik kanan tanah dengan Blueprint -> hologram terpasang (denah tengah di titik yang diklik).
4. **Stick**: klik kanan = maju, klik kiri = mundur (sesuai arah hadap), Shift+klik kanan = naik, Shift+klik kiri = turun.
   `/bld rotate` = putar 90 derajat. `/bld lock` jika posisi sudah pas.
5. Bangun mengikuti hologram. **Putih** = belum dipasang, **merah** = salah blok. Blok yang benar menghilang dari hologram.
   Klik kanan udara dengan Blueprint = layer naik, Shift+klik kanan = layer turun. Layer pindah otomatis jika sudah selesai.
6. `/bld progress` = persentase selesai.

## Perintah
| Perintah | Fungsi | Izin |
|---|---|---|
| `/bld menu [klien]` | pilih rumah, ambil Blueprint | `builderrp.builder` |
| `/bld layer <nomor/up/down>` | ganti layer | builder |
| `/bld rotate`, `lock`, `unlock` | putar / kunci posisi | builder |
| `/bld progress` | progres bangunan terdekat | builder |
| `/bld sites`, `item <n>`, `remove <n>` | daftar, ambil ulang item, hapus blueprint | builder |
| `/bld give <pemain> <id> [klien]` | beri Blueprint | `builderrp.admin` |
| `/bld list`, `/bld reload` | daftar schematic, muat ulang | admin |

Beri izin lewat LuckPerms, mis. `lp group builder permission set builderrp.builder true`.

## Format schematic
Didukung: **.schem** (Sponge v2/v3, hasil WorldEdit / FAWE). `.schematic` lama dan `.litematic` belum didukung:
buka di WorldEdit (`//schem load`, `//schem save nama`) untuk mengubahnya menjadi `.schem`.

## Nama dan deskripsi di menu
Edit `plugins/BuilderRP/catalog.yml` (kunci = nama file tanpa `.schem`, huruf kecil, spasi jadi `_`).

## Catatan keamanan
- Schematic hanya dibaca server; yang dikirim ke klien hanyalah entitas hologram untuk builder pemilik, per layer.
- Builder yang sengaja merekam layar tetap bisa menyalin desain. Itu tidak bisa dicegah oleh plugin.
- Menu saat ini berupa inventory; nanti bisa diganti HUD/LocoUI yang memanggil logika yang sama.
