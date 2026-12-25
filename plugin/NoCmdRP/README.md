# NoCmdRP

Plugin ringan untuk Paper/Purpur 1.21.11 yang memblokir **seluruh command** dan **daftar command (tab-complete / peek / `/`)** bagi player biasa (tanpa permission `nocmdrp.bypass`).

## Fitur
- Menyembunyikan seluruh daftar command dari tombol `/` dan `Tab` (`PlayerCommandSendEvent`).
- Memblokir probing/tab-complete sync maupun async (`TabCompleteEvent`, `AsyncTabCompleteEvent`).
- Memblokir eksekusi seluruh command di level `LOWEST` (`PlayerCommandPreprocessEvent`), termasuk command bernamespace seperti `/bukkit:pl`, `/minecraft:me`, `/paper:version`.
- Whitelist opsional di `config.yml` (`allowed-commands: []` = blokir total semua command).
- OP otomatis bisa melewati semua aturan (`nocmdrp.bypass`, `default: op`).

## Perintah Admin
- `/nocmdrp reload` (`nocmdrp.admin`, `default: op`) — memuat ulang `config.yml` dan langsung menyinkronkan ulang daftar command semua pemain yang sedang online.

## Build
```powershell
.\gradlew build
```
Jar keluar di `build/libs/NoCmdRP-0.1.0.jar`.

## Catatan
Kalau nanti memakai **LuckPerms** atau memberi player biasa akses ke perintah tertentu (misalnya `/ras` / `/race`), cukup tambahkan ID command-nya ke `allowed-commands` di `plugins/NoCmdRP/config.yml`, lalu jalankan `/nocmdrp reload`.
