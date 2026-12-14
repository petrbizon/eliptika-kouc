# Eliptika kouč

Android appka (Pixel, Android 13+) pro eliptický trenažér bez chytrého rozhraní:

- **tep** ze standardního BLE snímače (služba Heart Rate `0x180D`) – hrudní pás nebo hodinky, které tep vysílají
- **odpor 1–8** se nastavuje kolečkem na stroji a tlačítky −/+ v appce; kouč s ním počítá
- **kadence** z krokoměru telefonu (telefon v kapse), volitelné
- **české hlasové povzbuzování** přes Android TTS: hlídání tepové zóny, rady „přidej/uber odpor“, hlášení času a tepu, shrnutí
- programy: volný trénink, spalování (zóna 2), kondice (zóna 3), intervaly 6× 2 min, kopec 1→8→2

## Build

Push do repa → GitHub Actions (`.github/workflows/build.yml`) → artefakt `eliptika-kouc-apk` s `app-debug.apk`.

APK je podepsané pevným debug klíčem `app/debug.keystore`, takže každá nová verze jde nainstalovat přes starou.

Lokálně: Android Studio, nebo `gradle assembleDebug` (Gradle 8.11, JDK 17, Android SDK 35).

## Kde co je

| Soubor | Co dělá |
|---|---|
| `Coach.java` | veškerá logika trénování a hlášek (čistá Java, bez Androidu) |
| `Program.java` | definice programů – úseky, odpor, cílové zóny |
| `Phrases.java` | povzbudivé hlášky, čeština (minuta/minuty/minut) |
| `HrClient.java` | BLE skenování, připojení, notifikace tepu, automatické znovupřipojení |
| `Speaker.java` | TTS s českým hlasem |
| `MainActivity.java` | obrazovka, krokoměr, nastavení |

Maximální tep se dopočítá z věku vzorcem 208 − 0,7 × věk (Tanaka), dá se přepsat v Nastavení.
Kalorie jsou odhad z tepu (Keytel 2005), ber je orientačně.
# eliptika-kouc
