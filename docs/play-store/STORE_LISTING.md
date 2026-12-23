# Google Play-vermelding — Ketten Pixel Live Wallpaper (v2)

Teksten om te plakken in de Play Console, plus de antwoorden voor de vragenlijsten. Versie 2 vervangt de vorige app (3D ASCII, v1.7.0) volledig. Dezelfde app in de Play Console, dus `nl.ketten.livewallpaper`.

## Vindbaarheid (zo werkt zoeken in Play)

Play heeft geen apart zoekwoordenveld. Gezocht wordt op de **app-naam** (zwaarst), de **korte beschrijving** en de **volledige beschrijving**. Daarom staan de woorden waar mensen op zoeken in gewone zinnen in de teksten hieronder: *pixel art, live wallpaper, retro, 8-bit, indie game, green, monochrome, AMOLED, dark, minimal, plants, nature, circuit board, solarpunk*.

Regels van Google die je anders een afwijzing opleveren:

- Geen opsommingen van losse zoekwoorden, en geen woord vaak herhalen.
- Geen merknamen van anderen (dus niet "Game Boy-stijl", hoe goed het ook zoekt).
- Geen "beste", "#1" of "gratis" in de app-naam.

---

## 1. Afbeeldingen (in `docs/play-store/`)

| Veld | Bestand | Status |
|---|---|---|
| App-icoon 512×512 | `app-icon-512.png` | **Nieuw:** de kettingschakel van ketten.nl als groene pixel art (`tools/make_icon.py`) |
| Feature graphic 1024×500 | `feature-graphic-1024x500.png` | **Nieuw** (22-12-2026): bomenlaan met KETTEN |
| Telefoonscreenshots 1080×1920 (8 per taal) | `phone-01` t/m `phone-07`, plus `phone-08-settings-en` of `-nl` | **Nieuw** (22-12-2026). 01–07 uit de desktop-export, 08 uit de app. Play weigert beelden langer dan twee keer de breedte, dus niet op 1080×2400 |
| Ontwikkelaarsicoon / -header | `developer-icon-512.png`, `developer-header-4096x2304.jpg` | Blijven |

---

## 2. Engels (standaard, `en-US`)

### App name (max 30 — 27)
```text
Ketten Pixel Live Wallpaper
```

### Short description (max 80 — 74)
```text
A glowing green garden grows from a circuit board all day on AMOLED black.
```

### Full description
```text
Ketten Pixel Live Wallpaper turns your home screen into a living garden. Plants grow out of a glowing circuit board all day long, in green and amber light on pure AMOLED black. Choose flowing lines, sharp at your screen's full resolution, or a retro pixel art style like an LED matrix.

PLAY WITH THE LIGHT
Tap one of the LEDs and its light climbs through the plants, or fades away. Tap the dome in the distance and a whole avenue of trees lights up. Switch everything off for a very dark night mode.

HOW IT GROWS
At 7:00 a small sprout appears. Through the day the garden grows layer by layer, from the far background to the foreground, until it fills your screen at 22:00. Overnight it slowly shrinks back. Every day grows a little differently.

FEATURES
• Five landscapes: jungle, deciduous forest, pine forest, ferns and undergrowth, or fungi and mycelium
• Four seasons: drifting spores in spring, fireflies in summer, falling leaves in autumn, frost in winter
• Two styles: flowing lines or pixels
• Lights you can tap, and a wave of light when you touch the screen (both can be switched off)
• Day, dusk and night lighting
• Gentle wind through the leaves
• Parallax depth when you swipe between home screens, plus optional tilt parallax using your phone's motion sensor
• Clock, date and battery level in a crisp 8-bit style font, high, in the middle or low on the screen, or hidden
• A small solarpunk world where nature and electronics grow together

LIGHT ON YOUR BATTERY
Black pixels stay switched off on OLED and AMOLED screens. The wallpaper stops completely when your screen is off or an app is open, and only animates what you switch on.

PRIVATE BY DESIGN
No ads, no trackers, no account. The app does not ask for your location and has no internet access.

Made by Ketten, organic hardware. More at ketten.nl
```

### Release notes v2.1.0 (max 500)
```text
The garden comes alive:
• Tap the lights! Switch the two LEDs and the avenue on or off and watch the light run through the plants
• All five landscapes redrawn: intertwined vines, spruces, jungle leaves and glowing mushrooms
• A new avenue of trees with a dome of light in the distance
• Choose flowing lines or pixels
• New: hide the logo and clock, wave of light when touched
```

### Release notes v2.0.0 (max 500)
```text
Completely rebuilt. The garden is now green pixel art that grows all day:
• Five landscapes, four seasons and day/night lighting
• Sharp pixels at your screen's full resolution
• Clock, date and battery in pixel font
• Lighter on your battery
```

---

## 3. Nederlands (`nl-NL`)

### App-naam (max 30 — 27)
```text
Ketten Pixel Live Wallpaper
```

### Korte beschrijving (max 80 — 80)
```text
Een gloeiende groene tuin groeit de hele dag uit een printplaat op AMOLED-zwart.
```

### Volledige beschrijving
```text
Ketten Pixel Live Wallpaper maakt van je startscherm een levende tuin. Uit een gloeiende printplaat groeien de hele dag planten, in groen en amber licht op diep AMOLED-zwart. Kies vloeiende lijnen, scherp op de volledige resolutie van je scherm, of een retro pixel art-stijl als een ledmatrix. Een bewegende achtergrond die rustig blijft.

SPEEL MET HET LICHT
Tik op een van de leds en het licht klimt door de planten, of dooft langzaam uit. Tik op de lichtkoepel in de verte en een hele bomenlaan licht op. Zet alles uit voor een heel donkere nachtstand.

ZO GROEIT HET
Om 7:00 verschijnt een kleine kiem. In de loop van de dag groeit de tuin laag voor laag, van de verre achtergrond naar de voorgrond, tot hij om 22:00 je scherm vult. 's Nachts krimpt hij langzaam terug. Elke dag groeit er net iets anders.

FUNCTIES
• Vijf landschappen: jungle, loofbos, dennenbos, varens en ondergroei, of paddenstoelen en mycelium
• Vier seizoenen: zwevende sporen in de lente, vuurvliegjes in de zomer, vallende bladeren in de herfst, rijp in de winter
• Twee stijlen: vloeiende lijnen of pixels
• Lampjes die je aantikt, en een lichtgolf als je het scherm aanraakt (allebei uit te zetten)
• Licht voor dag, schemer en nacht
• Rustige wind door de bladeren
• Diepte-effect als je tussen startschermen swipet, en optioneel ook als je je telefoon kantelt
• Klok, datum en batterij in een strak 8-bit lettertype, hoog, in het midden of laag in beeld, of verborgen
• Een kleine solarpunk-wereld waarin natuur en elektronica samen groeien

ZUINIG MET JE BATTERIJ
Zwarte pixels blijven uit op OLED- en AMOLED-schermen. De achtergrond staat helemaal stil als je scherm uit is of een app openstaat, en beweegt alleen wat jij aanzet.

PRIVACY
Geen advertenties, geen trackers, geen account. De app vraagt niet om je locatie en heeft geen toegang tot internet.

Gemaakt door Ketten, organic hardware. Meer op ketten.nl
```

### Release notes v2.1.0 (max 500)
```text
De tuin komt tot leven:
• Tik op de lampjes! Zet de twee leds en de laan aan of uit en zie het licht door de planten lopen
• Alle vijf landschappen opnieuw getekend: verstrengelde ranken, sparren, junglebladeren en gloeiende paddenstoelen
• Een nieuwe bomenlaan met een lichtkoepel in de verte
• Kies vloeiende lijnen of pixels
• Nieuw: logo en klok verbergen, lichtgolf bij aanraking
```

### Release notes v2.0.0 (max 500)
```text
Helemaal opnieuw gebouwd. De tuin is nu groene pixel art die de hele dag groeit:
• Vijf landschappen, vier seizoenen en licht voor dag en nacht
• Scherpe pixels op de volledige resolutie van je scherm
• Klok, datum en batterij in pixel-lettertype
• Zuiniger met je batterij
```

---

## 4. Ontwikkelaarsprofiel

Ongewijzigd ten opzichte van v1: website `https://ketten.nl`, e-mail `info@ketten.nl`, promotietekst EN/NL zoals eerder ingevuld.

---

## 5. Vragenlijsten in de Play Console

| Onderdeel | Antwoord |
|---|---|
| App of game | App |
| Gratis of betaald | Gratis |
| Categorie | Personalisatie |
| Privacybeleid-URL | `https://ketten.nl/wallpaper/privacy` (inhoud: `docs/PRIVACY_POLICY.md`, **bijgewerkt op 22-12-2026**; ketten.nl neemt deze tekst vanzelf over) |
| App-toegang | Alles toegankelijk zonder inloggen |
| Advertenties | Nee. Je eigen merk en een link naar je eigen site tellen niet als advertentie |
| Contentclassificatie (IARC) | Geen geweld, geen interactie tussen gebruikers, geen locatie, geen aankopen → PEGI 3 |
| Doelgroep | 13+ (vermijdt de extra Families-review) |
| **Data safety (gegevensveiligheid)** | Verzamelt of deelt de app gegevens? **Nee.** De app heeft geen internettoegang en vraagt geen locatie. Stond hier eerder *Globale locatie*, haal dat dan weg. |
| Advertentie-ID | Nee |

---

## 6. Release-volgorde (persoonlijk account)

1. Interne test met de eerste v2-build (`versionCode 10`).
2. Gesloten test: minimaal 12 testers, 14 dagen aaneengesloten aangemeld. Start zodra fase 6 van het SDD werkt; updates tijdens de test mogen.
3. Productietoegang aanvragen en daarna uitrollen naar productie.

---

## 7. Op ketten.nl

`https://ketten.nl/wallpaper` leest de Nederlandse teksten uit hoofdstuk 3, de banner, het app-icoon, het privacybeleid en de beelden hieronder rechtstreeks van `main`. Een wijziging op `main` staat na ongeveer 5 tot 10 minuten op de site. Het versienummer en "Nieuw in" volgen de nieuwste GitHub-release. Teksten over een functie die nog niet uit is, horen dus op een branch tot de release.

Laat koppen en codeblokken staan, want die leest de site. De tabel bepaalt welke beelden op de site staan, in welke volgorde en met welke beschrijving (voor schermlezers en Google). De bestandsnaam eindigt op de maat, zoals `-1080x1920.png`.

| Beeld (in `docs/play-store/`) | Beschrijving |
|---|---|
| `phone-01-evening-ferns-1080x1920.png` | Volgroeide ranken en varens in de avond |
| `phone-02-tap-the-light-1080x1920.png` | Licht klimt na een tik door de linkerrank |
| `phone-03-mushrooms-1080x1920.png` | Gloeiende paddenstoelen op de printplaat |
| `phone-04-jungle-1080x1920.png` | Jungle met grote bladeren en bloemen |
| `phone-05-autumn-forest-1080x1920.png` | Herfstbos met amberkleurig eikenblad |
| `phone-06-pine-forest-pixels-1080x1920.png` | Dennenbos in pixelstijl |
| `phone-07-morning-1080x1920.png` | De tuin in de ochtend, met kleine kiemen |
| `phone-08-settings-nl-1080x1920.png` | Het instellingenscherm in het Nederlands |
