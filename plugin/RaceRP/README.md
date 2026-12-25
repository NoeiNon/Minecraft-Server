# RaceRP

Plugin ras fantasi untuk server roleplay (Paper/Purpur 1.21.11).
Semua ras, efek, debuff, dan kondisi diatur lewat `races.yml`, jadi merombak tidak perlu menulis ulang kode.

## Build

1. Buka folder ini di IntelliJ (File > Open). Pastikan **Gradle JVM = JDK 21**
   (Settings > Build Tools > Gradle).
2. Di terminal IntelliJ: `.\gradlew build`
3. Jar ada di `build/libs/RaceRP-0.1.0.jar`. Upload ke folder `plugins/` server, lalu restart.

Dikompilasi terhadap Paper API, jadi jar yang sama jalan di Paper maupun Purpur.

## Perintah

| Perintah | Fungsi | Izin |
|---|---|---|
| `/ras list` | daftar ras | semua |
| `/ras info [pemain]` | info ras (dan status kemampuan) | semua (pemain lain: admin) |
| `/ras choose <ras>` | pilih ras sendiri (untuk tes) | semua, bisa dimatikan di config |
| `/ras ability` atau **Shift + F** | pakai kemampuan aktif (Rush Feline) | semua |
| `/ras set <pemain> <ras>` | atur ras pemain, termasuk ras admin-only | `racerp.admin` |
| `/ras clear <pemain>` | hapus ras pemain | `racerp.admin` |
| `/ras reload` | muat ulang config dan races.yml | `racerp.admin` |

Alias: `/race`. Ras tiap pemain tersimpan permanen di data pemain (tidak hilang saat restart).

## Aturan ras yang sudah dirombak

| Kategori / Subras | Aturan |
|---|---|
| Aquatic (`siren`, `merrow`) | Dolphin's Grace (hilang saat combat PvP 1 menit) + Conduit Power (tetap). Kepala keluar air (hujan tidak dihitung): 0.5 hati tiap 2 detik tanpa efek api (`STARVE`). Kaki di darat: Slowness III. |
| Amphibie (`silkies`, `orkney`) | Conduit Power hanya saat di air. Moisture 30 menit (malam +5 menit = 35 menit, terik matahari 3x lebih cepat habis). Hujan melindungi kulit & memulihkan bleed setelah 5 detik. 5x hit PvP memicu kering/berdarah (0.5 hati tiap 1.5 detik). Reset moisture & bleed: kepala menyelam di air 5 detik. |
| Feline (`lynx`, `phantera`) | Speed hilang saat combat PvP (1 menit; mob diabaikan) + Night Vision otomatis di area gelap. **Lynx** terkena damage (0.5 hati tiap 2 detik) saat menyentuh air atau hujan (salju tidak berefek). **Phantera** punya Strength otomatis saat combat PvP (maks 1 menit, berhenti saat keluar combat, cooldown 5 menit). Keduanya punya pengurangan fall damage setara Feather Falling II tanpa stack sepatu Feather Falling dan tanpa memperlambat jatuh. |
| Canine (`canids`, `vulpean`) | Night Vision otomatis di area gelap. **Canids**: Strength hanya aktif saat combat PvP dan ada Canids lain dalam radius 10 blok. **Vulpean**: Speed hanya saat malam hari dan hilang saat combat PvP (mob diabaikan). |
| Bovidae (`cattle`, `sheep`) | Darkness saat malam hari atau di ruangan gelap/minim cahaya. **Cattle**: Resistance I tetap (tidak stack); 5 detik pertama combat PvP mendapat Speed II (5 detik, cooldown 5 menit) dan knockback balasan 1x saat terkena hit (reset saat masuk combat baru). **Sheep**: Jump Boost personal (hilang saat combat PvP); Resistance stack +1 level tiap 2 Sheep dalam radius 15 blok (maks Lv 5, tetap aktif saat combat). |
| Avian (`eagle`, `owl`) | Slow Falling + Night Vision saat malam/gelap. **Slowness I** saat di tanah dan **Slowness V** saat terkena air. **Shift + lompat** untuk lepas landas (Jump Boost V khusus takeoff) dengan pose **elytra** (bukan creative fly). **Stamina terbang 1m 30d**: berhenti sementara saat mendarat (sisa stamina harus dihabiskan dulu), dan setelah habis total baru cooldown **1m**. Speed maks `0.5` saat menekan `W`/`S`; bila tidak menekan `W`/`S`, melayang diam di tempat dan turun sangat lambat. Batas tinggi dinamis `30 blok` dari rata-rata Y permukaan. Kena air/hujan: tidak bisa terbang sampai kering **15 detik**. Hit PvP saat terbang: ke-1 mengurangi speed -50% lalu perlahan beralih ke Slow Falling; ke-2 menghapus Slow Falling (terjun bebas). Hit PvP sebelum terbang mengunci terbang selama combat (1 menit). **Eagle** punya ESP khusus **player** dalam radius **30 blok** (per-viewer, hanya saat terbang). |
| Ras lain (Crocodilia, Dragonian, dll) | Belum dirombak (dibiarkan apa adanya). |

Definisi:
- **Combat PvP** (`in_combat`): memukul atau dipukul **player** lain dalam `combat-seconds` terakhir (bawaan **60 detik / 1 menit**; reset ke penuh setiap ada hit PvP). Mob tidak dihitung.
- **Terkena hit PvP** (`recently_hit`): dipukul **player** lain dalam `hit-suppress-seconds` terakhir (bawaan **60 detik / 1 menit**).
- **Durasi efek**: `effect-duration-seconds` (bawaan **2 detik** / 40 tick), di-loop tanpa suara dan tanpa partikel.

## Menambah atau mengubah ras

Contoh ras baru di `races.yml`:

```yaml
  elf:
    display: "Elf"
    category: nymph
    description: "Penjaga hutan."
    effects:
      - type: night_vision
        when: [night]
      - type: regeneration
        when: [sunlight]
        unless: [in_combat]
    drains:
      - id: iron_sickness
        when: [on_fire]
        damage: 1.0
        interval-seconds: 3
```

Kondisi yang tersedia: `in_water, underwater, wet, on_land, in_rain, on_ground, airborne, flying, gliding,
sneaking, sprinting, in_combat, recently_hit, day, night, sunlight, overworld, nether, end, low_health, hungry, on_fire`.
Awali dengan `!` untuk kebalikan, gabungkan dengan `+` untuk "dan". Salah ketik kondisi akan muncul sebagai peringatan di konsol saat startup atau `/ras reload`.

## Untuk menu karakter nanti

`RaceManager#setRace(Player, Race)` dan `RaceEngine#update(Player)` adalah titik masuk dari menu pembuatan karakter.
Setelah menu jadi, set `allow-self-choose: false` di `config.yml`.
