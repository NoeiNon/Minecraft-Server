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

## Aturan ras yang sudah dibuat

| Ras | Aturan |
|---|---|
| Aquatic | Dolphin's Grace (hilang saat terkena hit) + Conduit Power (tetap). Di darat: damage berkala + tampilan terbakar. Fire Resistance tidak menolong karena damage-nya bukan api (tipe `DRY_OUT`). |
| Amphibie | Conduit Power. Hilang jika terkena hit saat di darat. |
| Feline | Tidak ada efek pasif. Kemampuan **Rush** (Speed II): aktif 30 detik, cooldown 15 detik setelah selesai. Kena hit atau masuk combat: Rush langsung berhenti dan semua efek hilang. |
| Canine | Speed (hilang saat terkena hit) + Strength (tetap). |
| Bovidae | Jump Boost (hilang saat combat) + Resistance I + Weakness I. |
| Avian | Slowness hanya saat di tanah. Damage jatuh dikurangi 75% (hilang saat terkena hit). Bisa terbang, tapi tidak saat combat. |
| Crocodilia | Resistance I. |
| Dragonian | Resistance I + Slow Falling (hilang saat combat). |
| Kelpie, Elf, Dark Elf, Fairy, Human | Belum ada efek (kosong, tinggal diisi). |
| 7 Heavenly Virtue, 7 Deadly Sins | Ras admin-only, belum ada efek. Hanya Charity, Lust, dan Sloth yang namanya diberikan. Sisanya memakai nama kanonik sementara. |

Definisi:
- **Terkena hit** (`recently_hit`): dipukul makhluk lain dalam `hit-suppress-seconds` terakhir (bawaan 10 detik).
- **Combat** (`in_combat`): memukul atau dipukul dalam `combat-seconds` terakhir (bawaan 10 detik).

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
