# Ketten Pixel Live Wallpaper — Organic Hardware

*A glowing green live wallpaper for Android: a garden that grows out of a circuit board all day, in green and amber light on pure AMOLED black.*

Een live wallpaper voor Android in **gloeiend groen en amber**. Uit een printplaat groeit de hele dag een tuin, op diep AMOLED-zwart en scherp op de volledige resolutie van je scherm.

> **Status:** versie 2 (`2.1.0`, `versionCode 11`) is een volledige herbouw in Kotlin + LibGDX. De vorige app (3D ASCII, v1.7.0) staat op tag [`v1.7.0`](https://github.com/ketten-dev/nlkettenlivewallpaper/releases/tag/v1.7.0).

## Wat doet het?

- **Een tuin die met de dag meegroeit.** Om 7:00 een kiem, om 22:00 een vol scherm, en 's nachts krimpt hij langzaam terug. Elke dag groeit er net iets anders.
- **Vijf landschappen:** jungle, loofbos, dennenbos, varens en ondergroei, of paddenstoelen en mycelium, in vloeiende lijnen of in pixelstijl.
- **Seizoenen:** sporen in de lente, vuurvliegjes in de zomer, vallende bladeren in de herfst, rijp in de winter.
- **Lampjes om mee te spelen:** tik op een led of op de lichtkoepel achterin en het licht loopt door de planten of dooft.
- **Diepte:** de lagen en de printplaat verschuiven als je tussen startschermen swipet, en optioneel als je je telefoon kantelt.
- **Klok, datum en batterij** in een strak pixel-lettertype.
- **Zuinig:** zwarte pixels blijven uit op AMOLED, en de wallpaper staat stil als je scherm uit is of een app openstaat.
- **Privé:** geen advertenties, geen trackers, geen account, geen locatie en geen internettoegang. Zie de [privacyverklaring](docs/PRIVACY_POLICY.md).

Een kleine solarpunk-wereld waarin natuur en elektronica samen groeien.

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
