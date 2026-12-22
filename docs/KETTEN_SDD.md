# Software Design Document (SDD): KETTEN Bio-Circuit Live Wallpaper

| | |
|---|---|
| **Versie** | 3.23 |
| **Datum** | 17 december 2026 |
| **Eigenaar** | KETTEN (www.ketten.nl) |
| **Platform** | Android, Kotlin + LibGDX, gebouwd in Android Studio |
| **Distributie** | Google Play (officiële release) |
| **Doel** | Batterijvriendelijke live wallpaper: procedureel groeiende, geditherde groene pixelart op AMOLED-zwart, op de volledige schermresolutie. |

---

## 0. Leeswijzer voor de bouw-agent

- Dit document is de bron van waarheid. Lees eerst `docs/DECISIONS.md`: beslissingen van de eigenaar daarin gaan voor dit document. Wijk je zelf af, noteer dan daar wat en waarom.
- Bouw per fase (§12). Een fase is af als de REQ-tests van die fase slagen.
- **Coördinaten:** genormaliseerd, oorsprong linksonder, y omhoog (LibGDX-conventie). `h` = fractie van de schermhoogte, `w` = fractie van de schermbreedte. `0.57h` ligt dus iets boven het midden.
- Geen hardcoded pixelmaten in de layout: alles in fracties van het scherm of in art-pixels (§4.3).
- Per frame geen allocaties, geen bestands-I/O en geen generatie van geometrie.
- Geen SDK's van derden voor analytics, advertenties of crashrapportage. Crashes en ANR's komen uit Android Vitals in de Play Console.
- Nooit keystores, sleutels of wachtwoorden aanmaken of in de repository zetten. De release-signing leest uit `keystore.properties`, dat in `.gitignore` staat en door de eigenaar wordt aangeleverd.
- `applicationId` is `nl.ketten.livewallpaper`: de app bestaat al in de Play Console en deze versie is daar een update van. Wijzig hem nooit. Gebruik dezelfde naam als Kotlin-package en `namespace`.
- **Git:** het project staat in een bestaande repository. Werk op de branch die de eigenaar aanwijst (standaard `rewrite-libgdx`). Commit na elke afgeronde stap met een bericht `Fase N: <wat>`; de tests van die stap slagen vóór de commit. Niet pushen, niet mergen naar `main`, geen force-push en geen history herschrijven: dat doet de eigenaar. Zorg dat `.gitignore` minimaal `keystore.properties`, `*.jks`, `*.keystore`, `local.properties`, `build/` en `.gradle/` bevat.

---

## 1. Doel, scope en niet-doelen

### 1.1 Doel

Een levend, organisch-elektronisch tafereel op het Android-startscherm (en optioneel het vergrendelscherm). Vanuit een printplaat (PCB) onderin groeit vegetatie elke dag van achter naar voren in vier dieptelagen. Het tafereel reageert op tijdstip, seizoen en weer, en toont tijd, datum en batterij onder het logo **KETTEN — ORGANIC // HARDWARE —**.

### 1.2 In scope

- Kotlin + LibGDX, modules `core/`, `android/`, `lwjgl3/` (desktop-preview).
- Procedurele vegetatie in vier dieptelagen op een procedurele printplaat, met dagelijkse groei (07:00–22:00) en krimp (22:00–07:00).
- Vijf biomen: Jungle, Loofbos, Dennenbos, Lage vegetatie (varens/rododendrons), Microbiologie (fungi/mycelium).
- Seizoenen, dag/schemer/nacht, wind, deeltjes.
- Perspectief en parallax: via de launcher-swipe (altijd) en via de gyro (opt-in).
- Weer: live via de globale locatie (standaard, na toestemming van de gebruiker), met handmatig gekozen weer als terugval.
- HUD-blok met logo, tijd, datum, batterij en een optionele contactregel, in drie posities.
- Instellingenscherm met preview-bediening, een duidelijke "terug naar live" en een blok "Over KETTEN" met een link naar de website (§3.5). Het instellingenscherm is ook de launcher-activiteit, met een knop **"Instellen als achtergrond"**.
- Desktop-preview met toetsbediening en export van frames naar PNG (ook voor geautomatiseerde tests).
- Release in Google Play als Android App Bundle (§8.1).

### 1.3 Niet-doelen

- Verplichte netwerkverbindingen of cloud. Zonder live weer werkt de app volledig offline.
- 3D-engine of physics. Het blijft 2D/2.5D met projectie en sinusvervorming.
- Handgetekende sprite-sets per bioom en seizoen.
- Automatische seizoenen voor het zuidelijk halfrond (het seizoen is wel handmatig in te stellen).
- Interactie door te tikken op de wallpaper.

---

## 2. Architectuur

LibGDX multi-module-project, opgezet met **gdx-liftoff** (Kotlin, platforms Android + LWJGL3, extensie FreeType). Package en `applicationId`: `nl.ketten.livewallpaper` (§0). Het skelet staat al in de repository (fase 0): LibGDX 1.14.2, `minSdkVersion 26`, `versionCode 10`, `versionName "2.0.0"`, een `KettenWallpaperApp` die alleen zwart tekent, en de standaard `AndroidLauncher` van liftoff. Maak het project niet opnieuw aan. Fase 1 t/m 6 zijn ook al gebouwd (zie `docs/DECISIONS.md`): wallpaper-service, `SettingsActivity` met de knop "Instellen als achtergrond", HUD met live batterij, rendering op aanvraag, intensiteit-FBO, palet-pass met Bayer-dithering, `pixelSize`, frame-export, `renderTests`, de procedurele printplaat (`PcbGenerator`, `PcbRenderer`, `shaders/pcb.*`), `DepthModel`, de launcher-swipe, `GrowthClock` en de vegetatie van `LOW_VEGETATION` (`VegetationGenerator`, `VegetationRenderer`, `shaders/veg.*`, atlas `assets/veg/`), uit fase 5 `SceneClock`, het lichtmodel, seizoenen, wind en deeltjes (`ParticleSystem`, `ParticleRenderer`), en uit fase 6 `WallpaperSettings`, het instellingenscherm, het `PREVIEW`-label, het vergrendelscherm en "Over KETTEN". De Android-build en lint zijn schoon; REQ-16, de swipe, de groei en de framerate van de animatie moeten nog op een toestel worden gecontroleerd. Ga verder met fase 7.

| Module | Verantwoordelijkheid | Belangrijkste klassen |
|---|---|---|
| `core/` | Platformonafhankelijk: state, berekeningen, generatie, rendering, HUD | `KettenWallpaperApp` (ApplicationListener), `StateResolver`, `GrowthClock`, `DepthModel`, `VegetationGenerator`, `PcbGenerator`, `SceneRenderer`, `PalettePass`, `ParticleSystem`, `WeatherFx`, `HudRenderer`, `PlatformBridge` (interface) |
| `android/` | Koppeling met Android | `KettenLiveWallpaperService` (extends `AndroidLiveWallpaperService`), `AndroidPlatformBridge`, `RenderScheduler`, `GyroController`, `WeatherWorker` + `WeatherRepository`, `SettingsActivity` (ook launcher-activiteit) |
| `lwjgl3/` | Desktop-preview en frame-export | `DesktopLauncher`, `DesktopPlatformBridge` (nepdata, bediend met toetsen) |

**Regels**

- `core/` kent Android niet. Alles wat van het platform komt (batterij, tijdgebeurtenissen, instellingen, gyro, weer, cutout, vergrendelscherm) loopt via `PlatformBridge`.
- `GrowthClock`, `StateResolver` en `DepthModel` zijn pure functies zonder GL. Ze zijn volledig unit-testbaar op de JVM.
- Geometrie wordt alleen gegenereerd bij: start, nieuwe dag (07:00), wijziging van bioom, seizoen of HUD-positie, en schermformaat. Grote generaties lopen op een werkthread en worden daarna op de GL-thread geüpload.

### 2.1 LibGDX-configuratie (Android)

```kotlin
class KettenLiveWallpaperService : AndroidLiveWallpaperService() {
    override fun onCreateApplication() {
        super.onCreateApplication()
        val config = AndroidApplicationConfiguration().apply {
            useAccelerometer = false        // LibGDX-sensoren uit: gyro regelen we zelf (§3.1)
            useGyroscope = false
            useCompass = false
            useRotationVectorSensor = false
            r = 8; g = 8; b = 8; a = 0      // geen RGB565: paletkleuren moeten exact zijn
            numSamples = 0                  // geen MSAA: pixelart
        }
        initialize(AndroidWallpaperAdapter(KettenWallpaperApp(AndroidPlatformBridge(this))), config)
    }
}
```

`AndroidWallpaperAdapter` implementeert `AndroidWallpaperListener` (`offsetChange`, `previewStateChange`) en geeft dat door aan de core. Renderen gebeurt op aanvraag: `Gdx.graphics.setContinuousRendering(false)`, waarbij `RenderScheduler` `requestRendering()` aanroept (§7). Verifieer in fase 1 dat dit op de wallpaper-backend werkt.

---

## 3. Externe interfaces en data

### 3.1 Android-gebeurtenissen en bronnen

| Bron | Implementatie |
|---|---|
| **Batterij** | Dynamisch geregistreerde receiver op `ACTION_BATTERY_CHANGED` (sticky, dus direct een waarde). Percentage = `EXTRA_LEVEL * 100 / EXTRA_SCALE`; `-1` als onbekend. |
| **Tijd en datum** | Dynamisch geregistreerd: `ACTION_TIME_TICK` (kan niet via het manifest), `ACTION_TIME_CHANGED`, `ACTION_DATE_CHANGED`, `ACTION_TIMEZONE_CHANGED`. Geen polling. |
| **Zichtbaarheid** | Bij onzichtbaar: rendering stopt (0 fps), gyro wordt afgemeld, deeltjes bevriezen. Bij zichtbaar: state opnieuw berekenen en één frame renderen. |
| **Launcher-swipe** | `offsetChange(xOffset, …)` levert 0..1. Niet elke launcher stuurt dit; dan geldt 0.5. Altijd actief en vrijwel gratis. |
| **Preview** | `previewStateChange(isPreview)`. De preview-engine en de actieve engine moeten allebei correct werken (zie §9). |
| **Vergrendelscherm** | `KeyguardManager.isKeyguardLocked()` controleren bij zichtbaar worden en bij `ACTION_USER_PRESENT`. Bepaalt `hudVisible` (§5.4). |
| **Display-cutout** | `Display.getCutout()` (API 29+) voor de punch-hole; op API 26–28 een vaste bovenmarge van 48 dp. |
| **Gyro (opt-in)** | `Sensor.TYPE_GAME_ROTATION_VECTOR` (geen magnetometer, dus zuiniger en zonder kompasdrift); terugval op `TYPE_ROTATION_VECTOR`; ontbreken beide, dan is de optie uitgeschakeld. Bemonstering `SENSOR_DELAY_UI`. **Alleen geregistreerd als de optie aan staat én de wallpaper zichtbaar is.** Laagdoorlaatfilter; de neutrale stand schuift langzaam (±3 s) mee met hoe de gebruiker de telefoon vasthoudt, zodat alleen kantelen beweging geeft. Uitvoer genormaliseerd naar −1..1 per as (±25° = ±1), afgekapt. |
| **Weer** | Android heeft geen openbare API voor het weer dat het systeem of de Google-app toont; de app haalt het zelf op. `WeatherWorker` via WorkManager: periodiek elke 60 min, alleen met netwerk, en **alleen ingepland als er opgeslagen coördinaten zijn**. Bron: **MET Norway Locationforecast 2.0** (`https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=..&lon=..`), gratis, ook voor commercieel gebruik, wereldwijd, zonder API-key. Verplicht volgens de voorwaarden van MET: een eigen `User-Agent` (`KettenWallpaper/<versionName> https://www.ketten.nl`), coördinaten met hooguit 4 decimalen (wij gebruiken er 2), en de cacheheaders respecteren (`Expires`, en `If-Modified-Since` bij een volgend verzoek). Het weer is het `symbol_code` van het eerste tijdstip in `next_1_hours`. Locatie: de grove apparaatlocatie (`ACCESS_COARSE_LOCATION`, standaard) óf een zelf ingevulde plaatsnaam, omgezet met `android.location.Geocoder` (zonder locatierechten; is `Geocoder.isPresent()` onwaar, dan is de plaatsnaamoptie niet beschikbaar). **De apparaatlocatie wordt alleen bepaald terwijl `SettingsActivity` op de voorgrond staat** (bij de onboarding, bij elke keer openen van de app, en via de knop "Locatie bijwerken") en als coördinaten op 2 decimalen opgeslagen. De worker gebruikt alleen die opgeslagen coördinaten. `ACCESS_BACKGROUND_LOCATION` wordt nooit gevraagd. Resultaat plus tijdstempel worden gecachet. Is de waarde ouder dan 3 uur, dan geldt het handmatig gekozen weer. |

**MET `symbol_code` → `WeatherCondition`** (eerst het achtervoegsel `_day`, `_night` of `_polartwilight` weghalen, dan in deze volgorde toetsen): bevat `thunder` → THUNDERSTORM · bevat `snow` → SNOW · bevat `rain` of `sleet` → RAIN · `fog` → FOG · `partlycloudy` of `cloudy` → CLOUDY · `clearsky` of `fair` → CLEAR · onbekend → handmatig weer.

### 3.2 Datacontract `WallpaperState`

`StateResolver` maakt dit object uit de live bronnen, de instellingen en de preview-overrides. De renderer leest alleen dit object.

```kotlin
enum class Season { SPRING, SUMMER, AUTUMN, WINTER }
enum class TimeMode { DAY, DUSK, NIGHT }
enum class Biome { JUNGLE, DECIDUOUS_FOREST, PINE_FOREST, LOW_VEGETATION, MICRO_BIOLOGY }
enum class WeatherCondition { CLEAR, CLOUDY, RAIN, SNOW, THUNDERSTORM, FOG }
enum class HudPosition { LOW, MIDDLE, HIGH }

data class WallpaperState(
    // Tafereel
    val biome: Biome,
    val season: Season,
    val timeMode: TimeMode,
    val weather: WeatherCondition,
    val growthProgress: Float,   // 0f = 07:00 (kiem), 1f = 22:00 (vol); §6.1
    val dayKey: Int,             // yyyyMMdd van de groeidag (wisselt om 07:00); §6.2
    // HUD
    val timeText: String,        // "HH:mm", 24-uurs
    val dateText: String,        // "17 DEC 2026"; maandafkorting volgens taal (§3.2)
    val batteryPercent: Int,     // 0..100, -1 = onbekend
    val contactText: String?,
    val hudPosition: HudPosition,
    val hudVisible: Boolean,     // tijd/datum/batterij tonen (logo altijd)
    val previewActive: Boolean,  // true als er een handmatige override actief is
    // Beweging
    val horizonX: Float,         // -1..1, uit gyro (0 als gyro uit)
    val horizonY: Float,         // -1..1, uit gyro (0 als gyro uit)
    val homeOffsetX: Float,      // 0..1, launcher-swipe
    val windEnabled: Boolean,
    val particlesEnabled: Boolean,
    // Weergave
    val pixelSize: Int,          // fysieke pixels per art-pixel, 1..4; §4.3
    val nightDim: Float          // 0..0.7
)
```

**Maandafkortingen in de HUD:** bij app-taal Nederlands JAN FEB MRT APR MEI JUN JUL AUG SEP OKT NOV DEC; bij alle andere talen JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC.

**Groeidag:** de groeidag loopt van 07:00 tot 07:00. Om 02:00 op 18 december hoort de vegetatie dus nog bij `dayKey = 20261217`.

### 3.3 Instellingen (`SharedPreferences`: `ketten_wallpaper_prefs`)

| Sleutel | Type | Standaard | Omschrijving |
|---|---|---|---|
| `biome` | enum | `LOW_VEGETATION` | Landschapsstijl |
| `wind_enabled` | bool | `true` | Windbeweging |
| `particles_enabled` | bool | `true` | Seizoensdeeltjes (sporen, vuurvliegjes, bladeren, kristallen) |
| `leds_enabled` | bool | `true` | De twee LED's op de printplaat branden (met gloed) of zijn uit |
| `gyro_enabled` | bool | `false` | Gyro-perspectief. **Waarschuwing bij aanzetten** (zie onder) |
| `weather_mode` | `MANUAL`/`LIVE` | `LIVE` | LIVE werkt pas als er coördinaten zijn (§3.4); tot die tijd geldt `weather_manual` |
| `weather_manual` | enum | `CLEAR` | Weer bij MANUAL, en als terugval bij LIVE |
| `weather_location` | `DEVICE`/`PLACE` | `DEVICE` | Bron van de locatie bij live weer |
| `weather_place` | string | `""` | Plaatsnaam bij `PLACE` (omgezet met `Geocoder`) |
| `weather_lat`, `weather_lon` | float of leeg | leeg | Opgeslagen coördinaten (uit de plaatsnaam of de apparaatlocatie), afgerond op 2 decimalen |
| `hud_position` | enum | `LOW` | Positie van het HUD-blok (§5.3) |
| `hud_on_lockscreen` | bool | `false` | Tijd/datum/batterij ook op het vergrendelscherm |
| `contact_text` | string | `""` | Optionele regel onder de batterij |
| `pixel_size` | `AUTO`/1–4 | `AUTO` | Art-pixelgrootte; AUTO = `clamp(round(density / 1.25), 1, 4)` |
| `max_fps` | 15/20/30 | `20` | Plafond tijdens animatie |
| `night_dim` | float | `0.45` | Nachtdimming |
| `season_mode` | `AUTO`/enum | `AUTO` | AUTO = uit de datum; anders vast seizoen |
| `preview_time` | minuten of leeg | leeg | Leeg = live tijd |
| `preview_date` | dag van het jaar of leeg | leeg | Leeg = live datum |
| `preview_weather` | enum of leeg | leeg | Leeg = volgens `weather_mode` |

**Voorrangsregels**

- Het seizoen volgt uit `season_mode`. Bij `AUTO` volgt het uit de (live of preview-)datum.
- De preview-datum bepaalt de datumtekst, het seizoen (bij AUTO) en `dayKey`.
- Is er één preview-waarde gezet, dan is `previewActive = true`. De HUD toont dan een klein label `PREVIEW`, en het instellingenscherm toont de knop **"Alles terug naar live"**, die alle `preview_*`-sleutels leegmaakt.

**Waarschuwingstekst**

- **Gyro:** "Gyro-perspectief houdt de bewegingssensor actief zolang je startscherm zichtbaar is. Dat kost extra batterij."

Instellingen worden via `OnSharedPreferenceChangeListener` direct in de wallpaper doorgevoerd.

### 3.4 Onboarding en live weer

De eerste keer dat `SettingsActivity` opent (via het app-icoon of via de wallpaperkiezer), toont het een kaart:

> **Het weer van jouw omgeving**
> KETTEN laat het weer van jouw omgeving zien. Daarvoor gebruikt de app je globale locatie (op stadsniveau) en haalt hij één keer per uur een klein weerbericht op.
> [Toestaan] [Liever handmatig]

- **Toestaan:** systeemvraag voor `ACCESS_COARSE_LOCATION` ("alleen tijdens gebruik" is voldoende). Toegestaan: locatie bepalen, coördinaten opslaan, worker inplannen. Geweigerd: `weather_mode = MANUAL`, met de optie om alsnog een plaatsnaam in te vullen.
- **Liever handmatig:** `weather_mode = MANUAL`.
- Wordt de wallpaper ingesteld zonder dat de app ooit geopend is, dan zijn er geen coördinaten en geldt het handmatige weer.
- **Live weer later uitgezet in de app:** de opgeslagen coördinaten wissen en de worker annuleren.
- **Toestemming later ingetrokken** (bij `DEVICE`): bij het eerstvolgende openen van de app of de eerstvolgende worker-run de coördinaten wissen, de worker annuleren en `weather_mode = MANUAL` zetten.
- Onder de weeroptie staat altijd de bronvermelding **"Weerdata: MET Norway (CC BY 4.0)"**, met een link naar api.met.no.


### 3.5 Website en merk

- Constante `WEBSITE_URL = "https://www.ketten.nl/?utm_source=wallpaper&utm_medium=android"`. De UTM-parameters laten de website zien hoeveel bezoek uit de app komt; de app zelf meet niets.
- `SettingsActivity` heeft onderaan een blok **"Over KETTEN"**: logo, één zin over KETTEN, de knop **"Bezoek ketten.nl"** (opent `WEBSITE_URL` in de standaardbrowser via `ACTION_VIEW`), het versienummer en de bronvermeldingen (weer, pixelfont).
- De wallpaper zelf toont geen URL en opent nooit links of de browser; tikken op de wallpaper doet niets (§1.3). De website staat alleen in het instellingenscherm.

---

## 4. Visuele stijl en rendering

### 4.1 Palet (neongroen op AMOLED-zwart, met amber accenten)

Naar het originele KETTEN-ontwerp (`KETTEN_Origineel_Logo_Ontwerp.jpeg`): een groene neonreeks van zes tinten en een amberreeks van drie voor accenten. Deze versie vervangt het zachtere groene palet van v3.19 (keuze van de eigenaar, 17-12-2026).

| Index | Naam | Hex | Toepassing |
|---|---|---|---|
| 0 | AMOLED Zwart | `#000000` | Achtergrond; pixel uit |
| 1 | Diep Bosgroen | `#062B16` | Verre laag, PCB-substraat (dithert tussen 0 en 1), voegen van het mozaïek |
| 2 | Schaduwgroen | `#0D5A2C` | Middenlaag, PCB-sporen, bladvulling |
| 3 | Bladgroen | `#179447` | Voorgrond, datum, subtitel, contactregel |
| 4 | Neongroen | `#2EE06E` | Ranken, bladranden, gloeiende sporen, logo, tijd, batterij |
| 5 | Mintwit | `#B4FFD0` | Kernen van stammen, lichtpunten, brandende LED, rijp, bliksem. Spaarzaam gebruiken. |
| 6 | Donker amber | `#5C3A00` | Rand van amber accenten |
| 7 | Amber | `#D68A00` | Hangende bedeltjes, energie in de wortels |
| 8 | Licht amber | `#FFC94A` | Knoppen, sterretjes, kralen |

**Elke pixel op het scherm is exact één van deze negen kleuren** (REQ-01).

### 4.2 Render-pipeline

1. **Scène-pass** naar een *intensiteit-framebuffer* (FBO op art-resolutie, §4.3). Objecten schrijven geen kleur maar een intensiteit `I ∈ [0,1]`. Volgorde van achter naar voren, ondoorzichtig: PCB → laag 1 → laag 2 → laag 3 → deeltjes → HUD/logo.
2. **Effecten** passen de intensiteit aan: nachtdimming (vermenigvuldigen), mist (optellen, sterker naarmate dieper), bliksem (korte optelpuls), bewolking (vermenigvuldigen).
3. **Palet-pass:** schermvullende quad, opgeschaald met Nearest, en per pixel:

   ```
   index = clamp( floor( I * 5 + bayer(x, y) ), 0, 5 )
   ```

   met `bayer` een 4×4 Bayer-drempel in (0, 1), verankerd aan het art-pixelraster.

   - **Amber:** een texel die als `(I, 0, 0)` is geschreven (groen kanaal duidelijk lager dan rood) krijgt de amberreeks: `a = clamp(floor(I · 3 + bayer), 0, 3)`, met 0 zwart en 1–3 index 6–8. Alles wat grijs schrijft, is groen.
   - **Gloed:** een donkere groene texel (`I < 0.35`) krijgt licht van heldere buren (`I > 0.6`) tot 2 art-pixels ver: `I += 0.3 · Σ gewicht · (I_buur − 0.6)`, met gewicht 1 voor de vier directe buren en 0.5 voor de acht op afstand 2 en de diagonalen, tot hoogstens 0.35. De dither maakt daar een zachte halo van, zoals in het originele ontwerp.

   - `I = 0` geeft altijd index 0 (exact zwart).
   - Een exacte tint `I = k/5` geeft altijd effen index `k`, zonder dither. Gebruik dit voor HUD en logo. Dit klopt ook in een 8-bit FBO (51·k/255).
   - Waarden tussen twee tinten geven automatisch een Bayer-dither tussen die twee.
   - Door de gloed is een effen vlak pas 2 art-pixels van een helderder vlak exact effen.

Zo blijft elk effect binnen het palet. Er worden geen vooraf geditherde PNG's gebruikt.

### 4.3 Resolutie en pixelraster

- Eén art-pixel is `pixelSize × pixelSize` fysieke pixels, en `pixelSize` is altijd een geheel getal (1–4).
- FBO-formaat = `ceil(schermbreedte / pixelSize) × ceil(schermhoogte / pixelSize)`. Opschalen gebeurt exact met dat gehele getal. De wallpaper gebruikt zo de volledige schermresolutie en elke beeldverhouding, zonder uitrekken of zwarte balken.
- Layout in fracties (`w`, `h`), dus geschikt voor 20:9, 16:9, foldables en tablets. Bij een wijziging van het schermformaat: FBO opnieuw aanmaken en geometrie opnieuw genereren.
- **Geen subpixelbeweging.** Laagverschuivingen worden op de CPU afgerond op hele art-pixels; windverplaatsing wordt in de vertex-shader afgerond. Zo flikkert er niets.
- Texturefilters overal `Nearest` (min en mag).

### 4.4 Typografie en logo

- Lettertype *VT323* (OFL; keuze van de eigenaar, 17-12-2026, vervangt Silkscreen), via gdx-freetype met anti-aliasing en Linear-filter, op schermresolutie. Wordt aangemaakt bij `create` en bij wijziging van het formaat. `OFL-VT323.txt` staat in de assets.
- **Geen logo in de HUD (eigenaar, 17-12-2026):** alle HUD-tekst staat in *VT323* (OFL, `fonts/OFL-VT323.txt`), op schermresolutie getekend en geschaald op kapitaalhoogte. `KETTEN` staat in reliëf: een extrusie van 0.4 × de kapitaalhoogte in lagen van 1 px, met direct achter het voorvlak een donkere contour en daarna zijkanten van net onder teksthelderheid naar tint 1, en een lichte bovenrand (tint 5). De achterkant van het reliëf beweegt mee met de parallax (gyro en swipe), het voorvlak blijft staan (REQ-11). `logo_ketten_mark*.png` blijven als bestand bestaan voor het merk, maar de wallpaper gebruikt ze niet meer.

---

## 5. Schermindeling, diepte, HUD en vrije zones

### 5.1 Hoofdindeling

- **Horizon / neutraal verdwijnpunt:** `VP0 = (0.5w, 0.20h)`.
- **Printplaat:** een vlak in perspectief van de onderrand van het scherm (dichtbij) naar het verdwijnpunt; de verre rand ligt rond 0.18h. Het dock en de navigatiebalk van de launcher liggen hier deels overheen. Dat is acceptabel: de printplaat is de grond, niet de hoofdzaak.
- **Groeiruimte:** van de printplaat tot de bovenmarge (de onderkant van de cutout-zone, §5.3).

### 5.2 Dieptemodel (printplaat en lagen bewegen samen)

Alles wat beweegt, gebruikt **één projectie**. Elk element heeft een dieptefactor `s ∈ (0, 1]`: `s = 1` ligt in het vlak van het scherm (dichtbij), en een kleine `s` ligt bij de horizon.

```
Δ   = afgerond_op_artpixels( horizonX·0.06w + (homeOffsetX − 0.5)·0.04w ,  horizonY·0.03h )
VP  = VP0 + Δ
scherm(p0, s) = VP + (p0 − VP) · s        // p0 = positie in het voorvlak
⇒ verplaatsing(s) = (1 − s) · Δ
```

| Element | `s` | Verplaatsing | Wind-amplitude |
|---|---|---|---|
| Achtergrond A (diepst, mag achter de HUD) | 0.11 | 0.89 · Δ | 0.4 × basis |
| Achtergrond B | 0.13 | 0.87 · Δ | 0.5 × basis |
| Laag 1 (ver) | 0.15 | 0.85 · Δ | 0.6 × basis |
| Laag 2 (midden) | 0.65 | 0.35 · Δ | 1.1 × basis |
| Laag 3 (voorgrond) | 0.95 | 0.05 · Δ | 1.6 × basis |
| HUD en logo | 1.00 | 0 | 0 |
| Printplaat | per vertex, van 1.00 (onderrand) tot 0.10 (verre rand) | (1 − s) · Δ per vertex | 0 |

**Waarom dit klopt:** de printplaat krijgt zo een eigen bewegingsberekening, per vertex in plaats van per laag, maar met dezelfde functie als de lagen. De voet van een plant in laag *i* ligt op de printplaatrij met `s = s_i` en schuift dus exact even ver als de printplaat op die diepte. Planten blijven op de printplaat staan, hoe je de telefoon ook kantelt (REQ-11).

Is de gyro uit, dan is `horizonX = horizonY = 0` en komt alleen de launcher-swipe in Δ terecht.

**Printplaat (procedureel):** sporen, pads en vias worden gedefinieerd in voorvlakcoördinaten (`x0`, diepte `s`) en geprojecteerd. Lengtesporen lopen naar het verdwijnpunt; dwarssporen liggen op rijen die naar de horizon dichter op elkaar komen. Plantvoeten ontspringen op pads. Optioneel trekt er langzaam een "gloed" (intensiteit 4/5) langs de sporen naar de planten.

**Uitvoering (fase 3):** de generator werkt in bordcoördinaten `x` (voorvlak, art-pixels) en `d = VP0.y · z` (afstand, art-pixels, `s = VP0.y / d`). Een vierkant op de printplaat ziet er onderaan het scherm vierkant uit en wordt naar de horizon platter. Elke vertex is een anker in het printplaatvlak plus een offset in art-pixels op het scherm, zodat sporen en pads in de verte minstens één art-pixel breed blijven.

Inhoud, getekend van achter naar voren:
- **Substraat:** een lichte gradient van intensiteit 0.12 aan de onderrand naar 0 aan de verre rand. Die dithert tussen zwart en tint 1 en blijft onder tint 1, zodat de sporen erop zichtbaar blijven.
- **Koper:** sporen van 1.8 eenheden breed, octilineair gerouteerd (rechte stukken en 45°-bochten, minstens drie stappen tussen twee bochten), met een clearance-raster zodat sporen elkaar niet kruisen. Er zijn bussen van 3–6 parallelle sporen met gezamenlijke 45°-knikken (miter-offset), en verbindingen tussen pinnen. Een verbinding die meer dan twee keer zo lang wordt als de rechte afstand, valt weg.
- **Silkscreen:** contouren van de componenten, met een pin-1-markering.
- **Footprints:** 0805, SOT-23, SOIC-8/14/16, QFP, pinheaders (pin 1 vierkant) en elco's. Ze staan alleen dichtbij (`z ≤ 2.4`), want verder weg worden ze ruis.
- **Vias en through-hole pads:** een annular ring met een zwart boorgat. Wordt een ring op het scherm te klein, dan wordt het een koperen stip.
- **Componenten met relief:** behuizingen als blokken en cilinders met hoogte. Een punt op hoogte `h` projecteert op `y = VP0.y + (h − VP0.y)·s`; het anker `(x, h)` beweegt dus met het dieptemodel mee. IC's (SOIC, QFP, SOT-23) zijn donker epoxy met een lichtere rand, een zwart voorvlak en pootjes in tint 3. Weerstanden en condensatoren 0805 hebben eindkappen in tint 3. Elco's zijn blikjes (SMD op een voetje, radiaal staand) met een min-markering. Pinheaders hebben een zwarte drager met pinnen in tint 4: het hoogste reliëf. Ze worden getekend van ver naar dichtbij, gemeten vanaf het oog op `(VP0.x, hoogte VP0.y, d = 0)`.
- **Verdeling in een V:** drie rijen blikvangers, altijd bestukt. Vooraan (`z` 1.12–1.45) over de volle breedte, daarachter (`z` 1.55–1.9) smaller, en achteraan (`z` 1.95–2.3) een paar kleine bij het midden. Van de overige footprints wordt binnen een V die smaller wordt met de afstand een afnemend deel bestukt. Voorbij `z = 2.5`, of als een component op het scherm smaller is dan 4 art-pixels, blijft de footprint leeg.
- **Twee LED's:** 3 mm through-hole, links en rechts vooraan (`z` 1.2–1.3, ongeveer 0.7 van de halve schermbreedte vanaf het midden), met een ronde anode-pad, een vierkante kathode-pad en een silk-cirkel met de platte kant aan de kathodezijde. Brandend is de hele lens wit (tint 5) en vangt de flens het licht (tint 4). Het licht bestaat dan uit twee delen, die allebei opgeteld worden bij wat eronder ligt (`GL_ONE, GL_ONE`):
  - een gloed op de printplaat: intensiteit 0.5 in het midden, lineair naar 0 op 34 eenheden, zodat sporen en pads in de buurt oplichten;
  - een lichtkrans in de lucht rond de lens: een staande schijf, 0.45 in het midden, straal 14 eenheden.

  Uit: lens in tint 2, koepel in tint 3, zonder licht. Beide toestanden zitten in de mesh; de renderer kiest met `leds_enabled`. Ze zijn statisch en kosten dus geen extra frames. `PcbGeometry.ledPositions` geeft per LED `x`, `d` en de hoogte van het lichtpunt (10 eenheden), voor het licht op de planten (§6).
- **Volgorde met de planten:** behuizingen vóór de plantrij van laag 2 staan in een apart deel van de mesh (`frontIndexStart`). Fase 4 tekent dat deel na laag 2, zodat planten van laag 2 er niet overheen vallen.

In deze tekst is 1 eenheid gelijk aan `artW / 540`, dus 1 art-pixel op een 1080 brede telefoon bij `pixelSize` 2. `shaders/pcb.vert` rekent `floor((1 − s)·Δ + 0.5)`, precies zoals `DepthModel.displacement`. Per laag legt de generator een rij pads op `s_i`; hun posities (`layerPads`) zijn de plantvoeten van fase 4. Sporen en silkscreen: tint 2 dichtbij, tint 1 in de verte. Pads en vias: een tint hoger. Boorgaten: 0. De printplaat-seed is vast; per bioom volgt in fase 7.

### 5.3 HUD-blok en vrije zones

Logo, subtitel en HUD vormen samen **één blok** van 0.26h hoog en 0.70w breed, horizontaal gecentreerd. Links en rechts blijft 0.15w over, zodat planten langs het blok omhoog kunnen groeien. Posities binnen het blok, ten opzichte van het midden van het blok:

| Element | Offset | Tint |
|---|---|---|
| `KETTEN` (pixelfont, in reliëf; geen logo meer) | +0.080h | 4 |
| — ORGANIC // HARDWARE — | +0.037h | 3 |
| Tijd `HH:mm` | −0.005h | 4 |
| Datum | −0.045h | 3 |
| Batterij `BAT 73%` / `BAT --%` | −0.080h | 4 |
| Contactregel (optioneel) | −0.110h | 3 |
| `PREVIEW` (alleen bij overrides) | −0.125h, klein | 3 |

| `hud_position` | Midden van het blok | Bereik |
|---|---|---|
| `LOW` (standaard) | 0.36h | 0.23–0.49h |
| `MIDDLE` | 0.57h | 0.44–0.70h |
| `HIGH` | 0.72h | 0.59–0.85h |

De standaard is `LOW`, omdat launchers het raster van boven naar beneden vullen: de strook net boven het dock blijft het langst vrij. Is het startscherm voller, dan kiest de gebruiker een andere positie.

**Vrije zones (gelden voor alle lagen, alle biomen, elk tijdstip)**

1. **HUD-blok:** planten groeien er doorheen, maar achter elk element (logo en elke niet-lege regel) ligt een schaduw. Dat is een rechthoek met een marge van 6 × 3 art-pixels (× k) en een zachte rand van 10 art-pixels. Daarin houden planten 14 % van hun licht (`veg.frag`), zodat de tekst altijd afsteekt. Neerslag en deeltjes slaan het hele blok over. Besluit van de eigenaar, 17-12-2026; zie `docs/DECISIONS.md`.
2. **Geen bovenmarge meer (eigenaar, 18-12-2026):** het tafereel loopt door tot de bovenrand, achter statusbalk en camera. Bovenaan groeien de planten een maximale verplaatsing voorbij de rand, zodat kantelen nooit een lege strook toont. `cutoutTopPx` blijft in `PlatformBridge` bestaan, maar wordt niet meer als marge gebruikt.
3. **HUD-tekst** blijft buiten de onderste 48 dp (navigatiebalk).

### 5.4 Vergrendelscherm

Android toont op het vergrendelscherm al een eigen klok. Daarom geldt, zolang de keyguard actief is en `hud_on_lockscreen = false`: tijd, datum en batterij worden verborgen, maar het logo, de subtitel en de vrije zone blijven staan (de layout springt niet).

---

## 6. Groei, vegetatie, seizoenen en weer

### 6.1 Dagcyclus

`t` = lokale tijd in minuten sinds middernacht.

```
07:00–22:00:  g = (t − 420) / 900
22:00–07:00:  g = 1 − (minuten sinds 22:00) / 540
```

`g` is continu, met `g(07:00) = 0` en `g(22:00) = 1`. Het is een pure functie van de klok: er wordt geen state opgeslagen, dus klokwijzigingen en tijdzonewissels zijn vanzelf correct.

**Fasering per laag**

```
p_i = clamp((g − start_i) / (eind_i − start_i), 0, 1)
v_i = b_i + (1 − b_i) · smoothstep(p_i)        // smoothstep(p) = p²(3 − 2p)
```

| Laag | start–eind | Permanente basis `b_i` |
|---|---|---|
| Achtergrond A | 0.00–0.40 | 0.30 |
| Achtergrond B | 0.05–0.45 | 0.30 |
| Laag 1 (ver) | 0.10–0.50 | 0.30 |
| Laag 2 (midden) | 0.25–0.70 | 0.15 |
| Laag 3 (voorgrond) | 0.55–1.00 | 0.05 |

**Vijf lagen (v3.23, keuze van de eigenaar):** achter de drie bestaande lagen staan twee extra achtergrondlagen. Samen met laag 1 vormen ze een achtergrond die met de diepte donkerder wordt (intensiteit tot 0.19, 0.32 en 0.44), zodat de lichte voorgrond hard afsteekt, zoals in het originele ontwerp. Alleen achtergrond A blijft onder tint 1 en mag daardoor ook achter de HUD groeien. In de code lopen de lagen van achter naar voren: index 0 = A, 1 = B, 2 = laag 1, 3 = laag 2 (`DepthModel.MIDDLE`), 4 = laag 3 (`DepthModel.NEAR`).

`v_i` is het zichtbare deel van de groei van laag *i* (§6.2). Om 07:00 is er alleen de basis en een kiem op de voorgrond; om 22:00 is alles volgroeid tot de bovenmarge.

### 6.2 Procedurele vegetatie

**Generatie** (per bioom, seizoen, laag en schermformaat):

- Algoritme: *space colonization*. Aantrekpunten worden verdeeld over het groeigebied van de laag, behalve in de vrije zones. Takken groeien vanaf pads op de printplaat naar die punten toe. Daardoor groeien planten vanzelf omhoog en om het HUD-blok heen.
- Elk segment en elk blad krijgt een geboortemoment `t0..t1 ∈ [0,1]` (de groeistap, genormaliseerd).
- **Twee seeds:**
  - Delen met `t1 ≤ b_i` (de permanente basis) gebruiken een **vaste seed** per bioom en laag. De basis is elke dag dezelfde "tuin".
  - De rest groeit verder vanaf de toppen van de basis met een **dagseed** `hash(dayKey, biome, layer)`. Elke dag groeit er dus iets anders. De wissel valt om 07:00, als alleen de basis zichtbaar is, en is dus onzichtbaar.
- Deterministisch: dezelfde invoer geeft hetzelfde beeld (REQ-07).

**Mesh en shader (geen CPU-werk per frame):**

- Segmenten worden quads met de attributen `a_start`, `a_end`, `a_side`, `a_t0`, `a_t1`, `a_width`, `a_intensity`, `a_windWeight`. Bladeren worden quads op een knooppunt met `a_t0` en een vorm-index.
- De vertex-shader berekent `f = clamp((v_i − t0)/(t1 − t0), 0, 1)`. Het segment loopt van `a_start` tot `mix(a_start, a_end, f)`; bij `f = 0` is het ontaard en dus onzichtbaar. Bladeren schalen met `smoothstep(f)`.
- Uniforms per laag: `v_i`, de verplaatsing `(1 − s_i)·Δ`, de windtijd en het seizoen.
- Intensiteit per laag: laag 1 0.20–0.40, laag 2 0.35–0.60, laag 3 0.50–0.85 (bladvulling 0.50 geeft het stippelraster van het originele ontwerp), highlights tot 0.90. Hoger dan 0.90 alleen voor sneeuw, rijp en bliksem.
- **LED-licht op de planten** (alleen met `leds_enabled`, fase 4): de vegetatie-shader telt bij de intensiteit `0.35 · gain_i · respons · max(0, 1 − afstand / R)` op. De LED's staan tussen laag 2 en laag 3 (`z` 1.2–1.3). Laag 2 staat erachter en krijgt licht van voren (`gain` 1, respons 1). Laag 3 staat ervoor en krijgt tegenlicht (`gain` 1): de respons is per onderdeel 1 voor bladranden en gras, 0.7 voor dunne stengels, 0.5 voor nerven, 0.35 voor stammen en 0.15 voor bladvulling (licht schijnt een beetje door). Laag 1 ligt te ver weg (`gain` 0). Laag 3 houdt een vrij venster rond elke LED (lens plus lichtkrans, verbreed met de onderlinge verplaatsing en de wind), zodat de LED zichtbaar blijft. De afstand wordt in art-pixels op het scherm gemeten vanaf het lichtpunt van elke LED: `ledPositions`, geprojecteerd met het dieptemodel en Δ, zodat het licht meeschuift. `R = 0.14 · artW`. Een verlichte plant komt nooit boven 0.85: tint 5 blijft voor de LED zelf, en het licht mag de planten niet wegbranden. Planten vóór een LED bedekken die gewoon, en worden dan als silhouet tegen het licht verlicht. Render-test: een frame met en zonder LED's; het verschil in de vegetatie ligt binnen `R` van de LED's.

**Uitvoering (fase 4, `LOW_VEGETATION`)**, naar het originele KETTEN-ontwerp (ranken die het scherm omlijsten, gestippelde bladeren met nerven, varens, gloeiende knopen):

- **Coördinaten:** art-pixels op het scherm bij neutrale Δ. Laag *i* staat op de printplaatrij `y = VP0.y·(1 − s_i)`; plantvoeten zijn de pads uit `layerPads`, geprojecteerd met `s_i`. De shader telt de verplaatsing `round((1 − s_i)·Δ)` als uniform op. De maateenheid is `k = min(artW, artH/2)/540`, zodat bladeren op brede schermen niet uitvergroten.
- **Ranken:** space colonization per laag, met een dichtheidskaart: hoog langs de zijkanten (`exp(−(rand/0.13)²)`), een boog langs de bovenmarge, en een laag basisniveau (laag 1: 0.07, laag 2: 0.02, laag 3: 0.006), zodat het midden boven het logo open blijft. Stap 3/4/5 eenheden, invloedstraal 70/90/110, doodstraal 2.2 × stap. Stammen stijgen recht op tot een aantrekpunt binnen bereik komt. Een knoop krijgt na de eerste tak alleen met kans 0.10–0.14 een zijtak. De dikte volgt het pijpmodel (`r^2.2` = som van de kinderen); de toppen van de basis tellen als half dikke takken, omdat de groei van de dag erop verder gaat. Daarna twee rondes Laplace-afvlakking per fase. Laag 3 heeft twee hoofdranken bij de zijranden, laag 2 vier, laag 1 negen.
- **Versiering:** bladeren (ovaal met punt, rand in `leafEdge`, gestippelde vulling, middennerf en drie paar zijnerven in `vein`); bovenin hangen bladeren naar beneden. Verder rankkrullen en knoppen op de toppen, hangende scheuten met een knop onder de boog, gloeiende knopen (`highlight`) op dikke stammen, en wortels die vanaf de voeten over de printplaat lopen.
- **Overige planten:** laag 1 heeft lage struiken en gras langs de horizon (basis). Laag 2 heeft twee rododendrons (takken met rozetten van lange bladeren en bloemtrossen), twee varens en gras. Laag 3 heeft twee varengroepen in de hoeken, waarvan de gebogen bladen met gelobde veren naar binnen over de LED's heen buigen, gras aan de zijkanten en een kiemplantje in het midden. Het midden van de voorste lagen blijft laag, zodat de blikvangers op de printplaat zichtbaar blijven.
- **Twee seeds:** eerst de basis met een vaste seed: aantrekpunten in het onderste deel van het groeigebied (laag 1: 42%, laag 2: 22%, laag 3: 8%), afgevlakt en met diktes, en meteen als eerste deel van de mesh weggeschreven (`baseVertices`). Daarna groeit de dag met de dagseed verder vanaf de basis. Geboortetijden: de basis heeft `t = 0` en is dus altijd zichtbaar; dagdelen krijgen `t` uit hun groeironde, geschaald naar `b_i..0.97`, zodat alles om 22:00 volgroeid is. Bladeren openen in 0.03 na hun knoop.
- **Vrije zones:** het HUD-blok wordt per laag verbreed met de grootste verplaatsing van die laag (`(1 − s_i)·(0.08w + 1)` en `(1 − s_i)·(0.03h + 1)`), de wind van fase 5 (`2 · factor_i`) en de 2 art-pixels marge. Knopen houden afstand met hun dikte erbij; een blad, varenveer of krul die de zone zou raken, wordt weggelaten. Geen bovenmarge (zie §5.3, zone 2).
- **Diktegroei:** een stam verdikt naarmate de rank erboven langer wordt. Per vertex staan een verdikkingsfactor (de dikte volgens het pijpmodel over de volgroeide rank, gedeeld door de begindikte, tot 2 × `maxR`, met een wortelvoet die onderaan tot 1.7× breder uitloopt) en `tEnd`, het geboortemoment van de laatste scheut erboven. De shader schaalt de breedte van 1 naar die factor tussen de geboorte van de stam (of `b_i` voor de basis) en `tEnd`. Nieuwe scheuten beginnen als dunne top. De vorm van de basis bij `g = 0` blijft elke dag gelijk (REQ-07); alleen de verdikking erna volgt de groei van de dag.
- **Mozaïek (originele ontwerp):** planten zijn opgebouwd uit tegels van 2 eenheden met een voeg van 1 (eenheid `max(1, round(min(w, 0.5h)/540))` art-px), zoals een LED-matrix. In de voegen valt de intensiteit terug tot 30 %. Het raster schuift mee met de laag. Dunne ranken worden zo stippellijnen.
- **Amber accenten:** in de mesh een negatieve intensiteit. Hangende bedeltjes onder ranken, een deel van de knoppen en kralen, lichtpunten in de wortels en losse sterretjes (vier armen, groen of amber) bij de randen. LED-licht valt alleen op groen.
- **Uitvoering na de referentie (v3.23):** voorgrond luchtig en contrastrijk: laag 3 stengel 0.92, bladrand 0.96, stamlijf 0.82, stamkern 1.0, bladkans 0.12, twee zware stammen (`maxR` 6.5) op 15 % en 85 % die bijna recht omhoog groeien en op ongeveer 9 % van de zijkant klimmen; laag 2 luchtig (vier voeten, bladkans 0.15, geen struiken); de achtergrond donker en vol (zie §6.1). De LED's staan op ongeveer 30 % en 70 %, zodat de stammen er buiten staan. De gloed van de palet-pass is een ondergrens in plaats van een optelling. Verder: grotere bladeren, meer krullen, lange heldere wortels over de printplaat, en vooraan een open grond: per kant één varen, jonge plantjes in het midden en weinig gras.
- **Mesh:** per vertex anchor, target, offset, `t0`, `t1`, intensiteit, windgewicht, verdikkingsfactor, `tEnd` en tegenlicht-respons (13 floats). Per laag in stukken van hooguit 65 000 vertices (short-indices). Ongeveer 130 000 vertices in totaal, 7 MB.
- **Volgorde:** printplaat en gloed → laag 1 → behuizingen achter laag 2 → laag 2 → behuizingen ervoor, LED's en lichtkrans → laag 3 → HUD.
- **Generatie:** op een werkthread (`VegetationRenderer`) bij een nieuwe dag, een andere HUD-positie of een ander formaat; 30–80 ms op de desktop. De oude vegetatie blijft staan tot de nieuwe klaar is. Bij een fout: loggen, en alleen printplaat en HUD tonen.

**Biomen (parametersets van dezelfde generator)**

| Bioom | Karakter |
|---|---|
| `JUNGLE` | Lianen en ranken, grote bladeren, zeer dicht, veel kruisende takken |
| `DECIDUOUS_FOREST` | Stammen met brede kronen; bladdichtheid sterk afhankelijk van het seizoen (winter kaal) |
| `PINE_FOREST` | Rechte stammen, conische naaldkronen; ook in de winter groen |
| `LOW_VEGETATION` | Varens (fractaal blad), rododendronstruiken, hoge varenwedels en ranken die het scherm alsnog vullen |
| `MICRO_BIOLOGY` | Myceliumnetwerk, paddenstoelen, sporendoosjes; opstijgende sporen als vast deeltje |

**Uitvoering (fase 7):** elk bioom is een `Profile` van `VegetationGenerator`: een vorm (`FERNS`, `CROWNS`, `CONIFERS`, `LIANAS`, `MYCELIUM`) plus factoren voor de aantrekpunten, het omhoog groeien, de bladgrootte, blad langs de stengels, de kans op varenveren, en of het groen blijft of 's winters kaal staat. Licht, gloed, wind, groei en de printplaat zijn voor alle biomen gelijk.
- **Loofbos:** een stevige stam tot ongeveer de helft van de hoogte die zich in twee tot vier takken splitst. Die waaieren naar het midden uit, zodat de kronen van de voorste bomen over het scherm buigen. Aantrekpunten liggen vooral in de bovenste helft. Blad hangt ook langs de takken. In de winter staat het bos kaal met rijp, in de herfst is het half kaal en voor 45 % amber.
- **Dennenbos:** rechte stammen tot bijna de bovenrand, met etages hangende takken die naar boven korter worden (een kegel). Elke tak heeft twee of drie naaldbosjes en, op de voorste lagen, naaldstreepjes. De onderste etages horen bij de basis; de kroon boven 60 % groeit overdag. Op de bosgrond staan jonge dennen, aan de toppen naaldwaaiers. Het bos blijft altijd groen; in de winter ligt er sneeuw op de takken.
- **Jungle:** 1,6 × zoveel aantrekpunten, ook in het midden, en bladeren van 1,55 × de normale grootte, ook langs de stengels. Er staan meer varens. Lianen hangen tussen de stammen; ranken met grote bladeren hangen van de bovenrand naar beneden en eindigen in een krul. Groenblijvend.
- **Microbiologie:** geen stammen, maar een myceliumnet. Dat bestaat uit dunne, zelf gloeiende draden die bij de grond het dichtst zijn, met knopen waar draden samenkomen, en sporendoosjes of kleine paddenstoelen aan de toppen. Vooraan staan twee grote paddenstoelen naast de LED's. Hun hoed wordt kleiner tot hij vrij van de LED's past, en zonder hoed komt er geen steel. In de middellaag staan groepjes, op de bosgrond kleine paddenstoelen. Sporen stijgen het hele jaar op.

### 6.3 Wind

```
Δx = afgerond( sin(t·ω_i + φ + x·k) · A_i · windWeight² )
```

- `windWeight` = 0 aan de voet, 1 aan de top. De voet en de printplaat bewegen nooit (REQ-13).
- Basisamplitude 2 art-pixels, factoren per laag volgens §5.2.
- Wind uit: geen verplaatsing, en de render-tier wordt statisch (§7).

### 6.4 Seizoenen

AUTO (uit de datum, meteorologisch): mrt–mei Lente, jun–aug Zomer, sep–nov Herfst, dec–feb Winter. 29 februari is winter.

| Seizoen | Vegetatie | Deeltjes (als `particles_enabled`) |
|---|---|---|
| Lente | Veel jonge bladeren en knoppen, iets lichtere intensiteit | Opstijgende sporen |
| Zomer | Maximale bladdichtheid | Vuurvliegjes ('s avonds en 's nachts) |
| Herfst | Minder blad, lagere intensiteit | Vallende bladeren |
| Winter | Loofbos kaal; rijp-highlights (tint 5) op bovenranden | Vorstkristallen |

### 6.5 Weer

| Weer | Effect |
|---|---|
| CLEAR | Highlights op bladeren, gloed op de PCB-sporen |
| CLOUDY | Intensiteit × 0.85, geen highlights |
| RAIN | Regenstrepen (schuin met de wind), af en toe een spatpixel op de printplaat |
| SNOW | Dwarrelende sneeuw (tint 5); sneeuwkapjes op naar boven gerichte randen |
| THUNDERSTORM | Zware regen plus bliksem: optelpuls van ≤150 ms, eventueel een bliksemlijn in tint 5. **Hooguit één flits per 8 s, nooit meer dan 3 flitsen per seconde** (fotosensitiviteit) |
| FOG | Opgetelde, langzaam drijvende ruisnevel, sterker op laag 1 dan op laag 3 |

Neerslag is ook animatie (§7). Het aantal deeltjes is vast begrensd en gealloceerd bij het opstarten.

### 6.6 Dag, schemer en nacht

| Modus | Uren | Intensiteitsfactor |
|---|---|---|
| DAY | 09:00–18:59 | 1.00 |
| DUSK | 06:00–08:59 en 19:00–21:59 | 0.78 |
| NIGHT | 22:00–05:59 | 1 − `night_dim` (standaard 0.55) |

---

## 7. Performance en batterij

**Uitgangspunt:** het verbruik hangt af van de keuzes van de gebruiker (wind, deeltjes, gyro, live weer, fps). De app houdt elke keuze zo zuinig mogelijk. Er is geen vast batterijdoel; wel vaste gedragsregels die testbaar zijn.

**Render-tiers** (`RenderScheduler`, rendering op aanvraag):

| Situatie | Rendering |
|---|---|
| Onzichtbaar (scherm uit, andere app) | 0 fps, gyro afgemeld, deeltjes bevroren |
| Zichtbaar, niets geanimeerd (wind uit, geen deeltjes, geen neerslag, gyro uit) | Alleen bij een wijziging: minuut-tick, batterij, swipe-offset, instelling |
| Zichtbaar, geanimeerd | `max_fps` (standaard 20, maximaal 30) |
| Swipe tussen startschermen | Renderen per offset-gebeurtenis; daarna terug naar de tier |

**Regels**

- `delta` wordt afgekapt op 0.1 s (geen sprongen na slaapstand).
- Geen WakeLocks. Geen achtergrondthreads behalve de eenmalige generatiethread (§2) en, bij live weer, de WorkManager-taak.
- Geen allocaties, `decodeResource` of string-bouw in `render()`. HUD-teksten worden alleen opnieuw opgebouwd als hun waarde verandert.
- Alle resources worden geladen in `create()` en `resume()` en opgeruimd in `dispose()`. Na verlies van de GL-context: FBO en meshes opnieuw opbouwen.
- Grafisch geheugen ruim onder 32 MB. De FBO is klein door art-resolutie; meshes per laag worden begrensd.

---

## 8. Assets en projectopbouw

**Runtime-assets (`assets/` in de projectroot, gedeeld door Android en desktop)**

- `logo_ketten_mark.png`: kopieer uit `docs/brand/` (gemaakt met `tools/make_icon.py`; niet zelf hertekenen).
- `fonts/VT323-Regular.ttf` + `fonts/OFL-VT323.txt` (keuze van de eigenaar, 17-12-2026; vervangt Silkscreen).
- Shaders: `shaders/vegetation.vert/.frag`, `shaders/pcb.vert/.frag`, `shaders/palette.frag`.

**Referentiemateriaal (Google Drive, alleen als stijlvoorbeeld, niet in de app):**
`ketten_origineel_logo_ontwerp.jpg`, `ketten_groei_01_vroeg.jpg`, `ketten_groei_02_vol.jpg`, `ketten_seizoen_01_lente.jpg` t/m `ketten_seizoen_04_winter.jpg`.

**Android-manifest**

- Service met `android:permission="android.permission.BIND_WALLPAPER"`, intent-filter `android.service.wallpaper.WallpaperService`, en meta-data `android.service.wallpaper` → `@xml/ketten_wallpaper` (met `settingsActivity`, `thumbnail`, `description`).
- `<uses-feature android:name="android.software.live_wallpaper" android:required="true"/>`
- `INTERNET`, `ACCESS_NETWORK_STATE` en `ACCESS_COARSE_LOCATION`. De locatietoestemming wordt alleen gevraagd via de onboarding-kaart of de weeroptie (§3.4), nooit zonder uitleg vooraf. Geen andere permissies.
- `SettingsActivity` met `MAIN`/`LAUNCHER`-intent-filter. De knop "Instellen als achtergrond" start `WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER` met `EXTRA_LIVE_WALLPAPER_COMPONENT` naar `KettenLiveWallpaperService`.

**SDK:** `minSdk 26`. `compileSdk` en `targetSdk`: de nieuwste stabiele API-versie die Android Studio aanbiedt, en minimaal wat Google Play op het moment van release eist.

### 8.1 Google Play-release

- **Formaat:** Android App Bundle via `./gradlew :android:bundleRelease`. De signing-config leest `keystore.properties` (§0); ontbreekt dat bestand, dan bouwt de release unsigned zonder te falen.
- **Versies:** `versionCode` loopt bij elke upload op (geheel getal) en begint bij **10** (de vorige app staat op `versionCode 9`, `versionName 1.7.0`; Play weigert een lagere of gelijke waarde). Wijkt `docs/DECISIONS.md` af, dan geldt die waarde. `versionName` begint bij `2.0.0` en volgt `MAJOR.MINOR.PATCH`.
- **Bestaande bestanden in de repository:** `keystore.properties.example` (alias `ketten-upload`) en `scripts/build-play-release.ps1` blijven; pas het script in fase 11 aan op `:android:bundleRelease` en het nieuwe uitvoerpad. `docs/PRIVACY_POLICY.md` en `docs/play-store/` worden door de eigenaar beheerd: niet wijzigen, wel melden in `docs/DECISIONS.md` als de app iets doet wat daar niet klopt.
- **R8:** `isMinifyEnabled = true` en `isShrinkResources = true` voor release. Gebruik de ProGuard-regels van de gdx-liftoff-template (LibGDX gebruikt reflectie en JNI). De release-build moet zich exact gedragen als de debug-build (REQ-27).
- **16 KB-pagina's:** de native libraries (LibGDX, FreeType) moeten 16 KB-pagina-uitlijning ondersteunen. Gebruik een LibGDX-versie waarvan de natives dat doen en controleer het met de APK Analyzer of de lint-check in Android Studio (REQ-26).
- **Edge-to-edge:** `SettingsActivity` tekent edge-to-edge en verwerkt de systeem-insets (verplicht bij recente `targetSdk`).
- **Talen:** Engels in `res/values/` (standaard en terugval voor alle andere talen) en Nederlands in `res/values-nl/`. Geen hardcoded UI-teksten. Voeg `android:localeConfig` toe (`res/xml/locales_config.xml`), zodat gebruikers vanaf Android 13 per app een taal kunnen kiezen.
- **Iconen:** staan al in het skelet (fase 0), gemaakt met `tools/make_icon.py`; niet zelf hertekenen. Android: `android/res/mipmap-<dichtheid>/` (foreground en monochrome) plus `mipmap-anydpi-v26/ic_launcher.xml` en `ic_launcher_round.xml` (aapt eist `-v26` voor adaptieve iconen, ook bij minSdk 26), achtergrond `@color/ic_launcher_background` = `#000000`; de manifest verwijst naar `@mipmap/ic_launcher` en `@mipmap/ic_launcher_round`. Desktop: `lwjgl3/src/main/resources/ketten<grootte>.png`. Bronbestanden staan in `docs/brand/`. De wallpaper-thumbnail voor de wallpaperkiezer is een render-export van de app zelf (bioom `LOW_VEGETATION`, g = 0.8, avond).
- **Privacy:** de enige gegevens die de app verstuurt, zijn coördinaten (2 decimalen) naar MET Norway en, bij een ingevulde plaatsnaam, die plaatsnaam naar de geocoder van het toestel. Dat gebeurt alleen bij live weer met toestemming. Er wordt niets anders verzameld of gedeeld. Houd dit in lijn met de privacyverklaring en het Data safety-formulier; meld in `docs/DECISIONS.md` als er iets aan verandert.

---

## 9. Foutafhandeling en randgevallen

| Situatie | Gedrag |
|---|---|
| Batterij onbekend (−1) | Toon `BAT --%` |
| Logo of font ontbreekt of is corrupt | Loggen; terugval op tekstlogo of LibGDX-standaardfont. Nooit crashen. |
| Exceptie in de vegetatiegeneratie | Loggen; alleen printplaat en HUD tonen |
| Klok teruggezet of tijdzone gewijzigd | State direct opnieuw berekenen; `g` volgt uit de klok en blijft binnen 0..1 |
| Schermformaat of beeldverhouding wijzigt (foldable, tablet, rotatie) | FBO opnieuw aanmaken, geometrie opnieuw genereren voor het nieuwe formaat |
| Geen geschikte gyrosensor | Optie uitgeschakeld met de tekst "Niet beschikbaar op dit toestel" |
| Live weer: geen netwerk of API-fout | Laatste waarde gebruiken als die jonger is dan 3 uur, anders het handmatige weer. Hertries via de backoff van WorkManager. |
| Locatietoestemming geweigerd of ingetrokken | Zie §3.4: handmatig weer, plaatsnaam blijft mogelijk |
| Live weer met `PLACE` maar zonder plaatsnaam | Om een plaatsnaam vragen; tot die tijd geldt het handmatige weer |
| GL-context verloren | Resources opnieuw opbouwen in `resume()` |
| Preview-engine en actieve engine tegelijk | Instellingen in de preview zijn direct zichtbaar; na sluiten van de preview loopt de actieve wallpaper correct door |
| Preview-overrides vergeten | `PREVIEW`-label in de HUD; "Alles terug naar live" in de instellingen |

---

## 10. Eisen en tests

**Testsoorten**

- **U** = unit test (JVM, `core/`).
- **R** = render-test: de desktop exporteert frames volgens een testmatrix, en een controlescript checkt de pixels.
- **D** = test op het toestel (handmatig met checklist, of via `adb`).
- **I** = inspectie of code review.

**Render-testmatrix** (Gradle-taak `./gradlew lwjgl3:renderTests`, rapport in `build/render-tests/report.txt`; de taak faalt als een beeld faalt). Stand na fase 4 (196 beelden): 4 formaten × `pixelSize` 1–4 × 3 HUD-posities en het testbeeld (64); per formaat een neutraal frame, swipe 0/1, horizon ±1 in X en Y, LED's uit, een herhaling van het neutrale frame (REQ-07) en `g` 0, 0.5 en 1 zonder HUD (REQ-02 en -05); per formaat en HUD-positie de vrije zone bij `g = 1` zonder HUD op `pixelSize` 1, 2 en 4 en in de vier hoeken van kantelen en swipen (REQ-06). Breid de matrix per fase uit tot: 5 biomen × 4 seizoenen × 6 weertypes × `g ∈ {0, 0.5, 1}` × 3 HUD-posities, op de formaten 1080×2400, 1080×1920, 1812×2176 en 1600×2560. Daarvan een representatieve deelverzameling per commit, de volledige matrix per fase.

| ID | Eis | Test |
|---|---|---|
| REQ-01 | Elke pixel is één van de zes paletkleuren | R: alle unieke kleuren ⊆ palet |
| REQ-02 | Pixels zonder object zijn exact `#000000` (uitgezonderd mist, neerslag en bliksem) | R: CLEAR-frames, gebied boven de vegetatie bij g = 0 volledig zwart |
| REQ-03 | Art-pixels zijn exact `pixelSize × pixelSize` | R: elk blok van N×N is uniform, voor N = 1..4 |
| REQ-04 | `g(t)` volgens §6.1 | U: 07:00→0, 14:30→0.5, 22:00→1, 02:30→0.5; continu rond 07:00, 22:00 en middernacht |
| REQ-05 | Fasering per laag volgens §6.1 | U: `v_i` op grenswaarden; R: zichtbare dekking per laag neemt toe van achter naar voren |
| REQ-06 | Geen vegetatie in de bovenmarge; achter de HUD-tekst blijven planten donker (§5.3), in elke combinatie | U: geen vertex in de bovenmarge. R: bij g = 1 met HUD uit haalt geen pixel in de HUD-schaduw de helderheid van tekst (groen > 0x80) |
| REQ-07 | Determinisme: dezelfde invoer geeft hetzelfde beeld; een nieuwe dag geeft andere groei met dezelfde basis | R: twee exports identiek; U: basisgeometrie gelijk voor verschillende `dayKey` |
| REQ-08 | Seizoen uit de datum, inclusief de grenzen | U: 28-02/01-03, 31-05/01-06, 31-08/01-09, 30-11/01-12, 29-02 |
| REQ-09 | Tijdmodus volgens §6.6 | U: alle grensminuten |
| REQ-10 | HUD-formaten: `HH:mm` (24-uurs), `17 MRT 2026` bij Nederlands en `17 MAR 2026` bij andere talen, `BAT 73%` / `BAT --%` | U |
| REQ-11 | Plantvoet en printplaat verplaatsen gelijk op dezelfde diepte | U: `verplaatsing(s_i)` van voet en PCB-rij gelijk; HUD-verplaatsing = 0 (R: in het HUD-blok veranderen alleen pixels van kleur 0 en 1, de bewegende achtergrond A) |
| REQ-12 | Kantelen en swipen verschuift lagen en printplaat consistent | R: exports met horizon ±1 en swipe 0/1; D: visueel op toestel |
| REQ-13 | Printplaat en plantvoeten staan stil bij wind | R: twee frames met verschillende windtijd zijn identiek in het PCB-gebied |
| REQ-14 | Gyro is opt-in; waarschuwing bij aanzetten; sensor alleen actief als de optie aan staat én zichtbaar | D: `adb shell dumpsys sensorservice` met gyro uit, met scherm uit, en met gyro aan |
| REQ-15 | Onboarding volgens §3.4: weigeren of "Liever handmatig" geeft MANUAL; zonder coördinaten geen ingeplande taak; intrekken van toestemming wist coördinaten | D: `adb shell dumpsys jobscheduler` bij MANUAL en na intrekken; U: logica van `StateResolver` |
| REQ-16 | Onzichtbaar = 0 fps | D: frameteller in de log bij scherm uit en bij een andere app |
| REQ-17 | Statische tier rendert alleen bij wijzigingen | D: frames per minuut in de log ≤ 5 zonder interactie |
| REQ-18 | Geanimeerd ≤ `max_fps` | D: frameteller in de log |
| REQ-19 | Geen WakeLocks | D: `adb shell dumpsys power` tijdens 10 minuten gebruik |
| REQ-20 | Geen allocaties in `render()` | I + allocatietracking in de Android Studio-profiler |
| REQ-21 | Randgevallen uit §9 crashen niet en gedragen zich zoals beschreven | U (logica) + D (checklist) |
| REQ-22 | Bliksem: ≤ 1 flits per 8 s, nooit > 3 per seconde | U: flitsplanner over 1 uur gesimuleerd |
| REQ-23 | `PREVIEW`-label bij overrides; "Alles terug naar live" wist alle overrides | D |
| REQ-24 | HUD op het vergrendelscherm volgens de instelling; layout springt niet | D |
| REQ-25 | REQ-01, -02, -03 en -06 gelden op alle formaten uit de matrix | R |
| REQ-26 | Native libraries ondersteunen 16 KB-pagina's | I: APK Analyzer of lint op de release-bundle |
| REQ-27 | De R8-release-build werkt gelijk aan de debug-build | D: release-build op toestel door fase-1- en fase-5-checklist |
| REQ-28 | Geen achtergrondlocatie; locatie alleen met `SettingsActivity` op de voorgrond | I: manifest bevat geen `ACCESS_BACKGROUND_LOCATION`; code review van `WeatherWorker` |
| REQ-29 | "Instellen als achtergrond" opent de wallpaperkiezer met KETTEN geselecteerd | D |
| REQ-30 | De app verstuurt niets over het netwerk als live weer uit staat of er geen coördinaten zijn | D: netwerkinspector in Android Studio bij MANUAL en bij LIVE zonder coördinaten |
| REQ-31 | Alle UI-teksten bestaan in het Engels en het Nederlands; taal per app kiesbaar | I: lint zonder `MissingTranslation`; D: taal wisselen in de systeeminstellingen |
| REQ-32 | Bronvermelding MET Norway zichtbaar bij de weeroptie; verzoeken bevatten de `User-Agent` en respecteren `Expires` | D + I |
| REQ-33 | De knop in "Over KETTEN" opent de browser met `WEBSITE_URL`; de wallpaper toont geen URL | D |

**Batterij:** er is geen pass/fail-grens, omdat het verbruik van de gekozen opties afhangt. Per fase 10 wordt het verbruik per configuratie (minimaal, standaard, alles aan) gemeten met de Power Profiler in Android Studio en vastgelegd in `docs/MEASUREMENTS.md`, als referentie en om regressies te zien.

---

## 11. Desktop-preview (`lwjgl3`)

**Toetsen**

| Toets | Functie |
|---|---|
| `G` / `Shift+G` | Groei `g` ± 0.05 (overschrijft de tijd) |
| `T` / `Shift+T` | Tijd ± 15 min |
| `D` / `Shift+D` | Datum ± 1 dag |
| `S` | Seizoen: AUTO → Lente → Zomer → Herfst → Winter |
| `B` | Bioom doorlopen |
| `W` | Weer doorlopen |
| `I` | Wind aan/uit |
| `Pijltjes` | Gyro-horizon simuleren (−1..1) |
| `[` / `]` | Swipe-offset |
| `H` | HUD-positie |
| `L` | Vergrendelscherm simuleren |
| `P` | `pixelSize` 1–4 |
| `1`–`4` | Vensterformaat: 20:9, 16:9, foldable, tablet |
| `F` | Screenshot naar PNG (in `build/screenshots/`) |
| `R` | Testbeeld aan/uit: effen vlakken k/5 en een verloop 0..1 (fase 2) |
| `E` | LED's aan/uit (`leds_enabled`) |

**Commandline:** `--screenshot <bestand.png>` (bestaat al) rendert één beeld en sluit af. `--export spec.json --out <map>` rendert de frames uit de spec (tijd, datum, bioom, seizoen, weer, HUD-positie, formaat, horizon) naar PNG's en sluit af. Dit voedt de render-tests (§10) en laat de agent zelf beoordelen wat hij gebouwd heeft.

---

## 12. Bouwfasering (Android Studio met agent, wireless debugging)

Werk per fase. Lever aan het einde van elke fase: geslaagde tests, render-exports (of toestel-screenshots), en bijgewerkte `docs/DECISIONS.md`.

| Fase | Inhoud | Klaar als |
|---|---|---|
| 1. Skelet en toestel | bestaand skelet uitbouwen (§2); wallpaper-service draait op het toestel; zwart scherm met HUD-tekst en live batterij; desktop-preview start; rendering op aanvraag werkt | REQ-10, REQ-16 |
| 2. Pipeline | Intensiteit-FBO, palet-pass, `pixelSize`, frame-export en controlescript | REQ-01, -02, -03, -25 (met testfiguren) |
| 3. Printplaat en diepte | Procedurele PCB, `DepthModel`, launcher-swipe | REQ-11, -12 (swipe) |
| 4. Vegetatie, één bioom | `LOW_VEGETATION`: generator, twee seeds, mesh-shader, vrije zones, HUD-blok met posities, LED-licht op de planten (§6) | REQ-04 t/m -07 |
| 5. Tijd en seizoen | Dagcyclus en dimming, seizoenen, wind, deeltjes | REQ-08, -09, -13 |
| 6. Instellingen en preview | `SettingsActivity`, voorrangsregels, `PREVIEW`-label, vergrendelscherm, "Over KETTEN" | REQ-23, -24, -33 |
| 7. Overige biomen | Jungle, Loofbos, Dennenbos, Microbiologie | REQ-01, -06, -25 over de volledige matrix |
| 8. Gyro | `GyroController`, waarschuwing, neutrale stand | REQ-12 (gyro), REQ-14 |
| 9. Weer | Eerst alle effecten met handmatig weer, daarna onboarding en live weer | REQ-15, -22, -28, -30, -32 |
| 10. Optimalisatie en meting | Render-tiers verifiëren, allocaties, WakeLocks, verbruiksmeting | REQ-17 t/m -21 |
| 11. Play-release | App Bundle, R8, 16 KB-check, iconen, vertalingen, launcher-knop, privacycheck | REQ-26 t/m -32 |

