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
| Feature graphic 1024×500 | *(nieuw maken)* | De oude toonde "3D ASCII" en is verwijderd |
| Telefoonscreenshots (min. 2, liefst 4–6) | *(nieuw maken)* | Uit de desktop-export van de agent: ochtend/avond, twee biomen, sneeuw of regen, instellingenscherm |
| Ontwikkelaarsicoon / -header | `developer-icon-512.png`, `developer-header-4096x2304.jpg` | Blijven |

---

## 2. Engels (standaard, `en-US`)

### App name (max 30 — 27)
```text
Ketten Pixel Live Wallpaper
```

### Short description (max 80 — 79)
```text
A retro green pixel art garden that grows all day on pure AMOLED black. No ads.
```

### Full description
```text
Ketten Pixel Live Wallpaper turns your home screen into a living pixel art garden. Plants grow out of a glowing circuit board all day long, drawn in green monochrome on pure AMOLED black. It looks like a scene from a retro indie game, rendered sharp at your screen's full resolution.

HOW IT GROWS
At 7:00 a small sprout appears. Through the day the garden grows layer by layer, from the far background to the foreground, until it fills your screen at 22:00. Overnight it slowly shrinks back. Every day grows a little differently.

FEATURES
• Five landscapes: jungle, deciduous forest, pine forest, ferns and rhododendrons, or fungi and mycelium
• Four seasons: drifting spores in spring, fireflies in summer, falling leaves in autumn, frost in winter
• Live weather from your area: rain, snow, fog and thunderstorms appear in the scene (optional)
• Day, dusk and night lighting
• Gentle wind through the leaves
• Parallax depth when you swipe between home screens, plus optional tilt parallax using your phone's motion sensor
• Clock, date and battery level in a crisp 8-bit style font, placed where your app icons don't cover it
• Classic dithering in six shades of green, a small solarpunk world where nature and electronics grow together

LIGHT ON YOUR BATTERY
Black pixels stay switched off on OLED and AMOLED screens. The wallpaper stops completely when your screen is off or an app is open, and only animates what you switch on.

PRIVATE BY DESIGN
No ads, no trackers, no account. Live weather only uses your approximate location (city level), and only if you allow it. Rather not? Pick the weather yourself.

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
• Live weather from your area (optional)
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

### Korte beschrijving (max 80 — 72)
```text
Retro groene pixel art-tuin die de hele dag groeit op diep AMOLED-zwart.
```

### Volledige beschrijving
```text
Ketten Pixel Live Wallpaper maakt van je startscherm een levende pixel art-tuin. Uit een gloeiende printplaat groeien de hele dag planten, getekend in groen monochroom op diep AMOLED-zwart. Het ziet eruit als een scène uit een retro indie game, scherp op de volledige resolutie van je scherm. Een bewegende achtergrond die rustig blijft.

ZO GROEIT HET
Om 7:00 verschijnt een kleine kiem. In de loop van de dag groeit de tuin laag voor laag, van de verre achtergrond naar de voorgrond, tot hij om 22:00 je scherm vult. 's Nachts krimpt hij langzaam terug. Elke dag groeit er net iets anders.

FUNCTIES
• Vijf landschappen: jungle, loofbos, dennenbos, varens en rododendrons, of paddenstoelen en mycelium
• Vier seizoenen: zwevende sporen in de lente, vuurvliegjes in de zomer, vallende bladeren in de herfst, rijp in de winter
• Live weer uit jouw omgeving: regen, sneeuw, mist en onweer verschijnen in de scène (optioneel)
• Licht voor dag, schemer en nacht
• Rustige wind door de bladeren
• Diepte-effect als je tussen startschermen swipet, en optioneel ook als je je telefoon kantelt
• Klok, datum en batterij in een strak 8-bit lettertype, op een plek waar je app-iconen ze niet bedekken
• Klassieke dithering in zes tinten groen: een kleine solarpunk-wereld waarin natuur en elektronica samen groeien

ZUINIG MET JE BATTERIJ
Zwarte pixels blijven uit op OLED- en AMOLED-schermen. De achtergrond staat helemaal stil als je scherm uit is of een app openstaat, en beweegt alleen wat jij aanzet.

PRIVACY
Geen advertenties, geen trackers, geen account. Live weer gebruikt alleen je globale locatie (op stadsniveau), en alleen als je dat toestaat. Liever niet? Kies het weer dan zelf.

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
• Live weer uit jouw omgeving (optioneel)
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
| Privacybeleid-URL | `https://ketten.nl/wallpaper/privacy` (inhoud: `docs/PRIVACY_POLICY.md`, **bijgewerkt voor v2**) |
| App-toegang | Alles toegankelijk zonder inloggen |
| Advertenties | Nee. Je eigen merk en een link naar je eigen site tellen niet als advertentie |
| Contentclassificatie (IARC) | Geen geweld, geen interactie tussen gebruikers, locatie wordt niet met andere gebruikers gedeeld, geen aankopen → PEGI 3 |
| Doelgroep | 13+ (vermijdt de extra Families-review) |
| **Data safety (gewijzigd t.o.v. v1)** | Verzamelt de app gegevens? **Ja.** Type: *Locatie → Globale locatie*. Verzameld: ja. Gedeeld: nee. Optioneel: ja. Doel: app-functionaliteit. Versleuteld onderweg: ja (HTTPS). Lees bij "gedeeld" de definities in het formulier na: het doorgeven aan een dienst die alleen het weer terugstuurt, telt volgens Google meestal niet als delen. |
| Advertentie-ID | Nee |

---

## 6. Release-volgorde (persoonlijk account)

1. Interne test met de eerste v2-build (`versionCode 10`).
2. Gesloten test: minimaal 12 testers, 14 dagen aaneengesloten aangemeld. Start zodra fase 6 van het SDD werkt; updates tijdens de test mogen.
3. Productietoegang aanvragen en daarna uitrollen naar productie.
