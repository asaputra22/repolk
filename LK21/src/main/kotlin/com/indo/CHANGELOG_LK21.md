# Ringkasan Perbaikan LK21.kt

1. **Perbaikan variabel tidak terdefinisi (`$name`) pada `playcdn.de`**: Diganti menjadi `${this.name} ($serverName)` dan ditambahkan `User-Agent` pada `headers` link.
2. **Regex `datas` Hydrax lebih fleksibel**: Mendukung `const`/`let`/`var`, kutip tunggal/ganda, serta fallback ekstraksi token `datas`.
3. **Header lengkap pada `ExtractorLink` Hydrax**: Menambahkan `Origin: https://abyssplayer.com` dan `User-Agent` agar konsisten dengan request scraping.
4. **Akurasi status `foundAny` pada `loadExtractor`**: Hanya menandai `foundAny = true` jika callback benar-benar menerima link.
5. **Timeout & logging diagnostik**: Menambahkan `timeout = 25` pada panggilan `videonode.de/api.php` dan `enc-dec.app/api/dec-abyss`, serta `Log.w("LK21", ...)` pada blok `catch` agar kegagalan Hydrax/server tidak hilang tanpa jejak.
