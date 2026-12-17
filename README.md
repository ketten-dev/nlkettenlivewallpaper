# Ketten Pixel Live Wallpaper — Organic Hardware

*A retro green pixel art live wallpaper for Android: a garden that grows out of a circuit board all day, in green monochrome on pure AMOLED black.*

Een live wallpaper voor Android in **groene monochrome pixel art**, met de look van een retro indie game. Uit een gloeiende printplaat groeit de hele dag een tuin, op diep AMOLED-zwart en scherp op de volledige resolutie van je scherm.

> **Status:** versie 2 is een volledige herbouw in Kotlin + LibGDX en wordt nu ontwikkeld op deze branch. De vorige app (3D ASCII, v1.7.0) staat op tag [`v1.7.0`](https://github.com/ketten-dev/nlkettenlivewallpaper/releases/tag/v1.7.0).

## Wat doet het?

- **Een tuin die met de dag meegroeit.** Om 7:00 een kiem, om 22:00 een vol scherm, en 's nachts krimpt hij langzaam terug. Elke dag groeit er net iets anders.
- **Vijf landschappen:** jungle, loofbos, dennenbos, varens en rododendrons, of paddenstoelen en mycelium.
- **Seizoenen:** sporen in de lente, vuurvliegjes in de zomer, vallende bladeren in de herfst, rijp in de winter.
- **Live weer uit je omgeving (optioneel):** regen, sneeuw, mist en onweer in pixel art.
- **Diepte:** de lagen en de printplaat verschuiven als je tussen startschermen swipet, en optioneel als je je telefoon kantelt.
- **Klok, datum en batterij** in een strak pixel-lettertype.
- **Zuinig:** zwarte pixels blijven uit op AMOLED, en de wallpaper staat stil als je scherm uit is of een app openstaat.
- **Privé:** geen advertenties, geen trackers, geen account. Zie de [privacyverklaring](docs/PRIVACY_POLICY.md).

Zes tinten groen, Bayer-dithering, een kleine solarpunk-wereld waarin natuur en elektronica samen groeien.

## Documentatie

| Bestand | Inhoud |
|---|---|
| [`docs/KETTEN_SDD.md`](docs/KETTEN_SDD.md) | Het ontwerp: architectuur, rendering, eisen en bouwfasen |
| [`docs/DECISIONS.md`](docs/DECISIONS.md) | Beslissingen die voor het ontwerp gaan |
| [`docs/play-store/STORE_LISTING.md`](docs/play-store/STORE_LISTING.md) | Teksten en antwoorden voor Google Play |
| [`docs/PRIVACY_POLICY.md`](docs/PRIVACY_POLICY.md) | Privacyverklaring (EN/NL) |

## Zelf bouwen

Het project is een LibGDX-project met de modules `core`, `android` en `lwjgl3` (desktop-preview).

```bash
git clone https://github.com/ketten-dev/nlkettenlivewallpaper.git
cd nlkettenlivewallpaper
./gradlew lwjgl3:run            # preview op je pc
./gradlew android:installDebug  # installeren op een gekoppelde telefoon
```

Minimaal Android 8.0 (API 26).

## Over Ketten

Ketten maakt organic hardware: elektronica, planten en software die samen groeien. Meer op **[ketten.nl](https://ketten.nl)**.
