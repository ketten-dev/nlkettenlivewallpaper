# Beslissingen

Beslissingen in dit bestand gaan voor `docs/KETTEN_SDD.md`.

## Eigenaar (17-12-2026)

- **applicationId:** `nl.ketten.livewallpaper`. De app bestaat al in de Play Console; deze versie is daar een update van.
- **Versie:** `versionCode` begint bij 10 en `versionName` bij 2.0.0 (vorige versie: 9 / 1.7.0).
- **Signing:** de upload-sleutel van de vorige versie (alias `ketten-upload`), via `keystore.properties` (niet in git).
- **Distributie:** Google Play, persoonlijk ontwikkelaarsaccount.
- **Talen:** Engels (standaard) en Nederlands.
- **Weer:** MET Norway, standaard live na toestemming (SDD §3.4); weigeren geeft handmatig weer.
- **Website:** alleen in het blok "Over KETTEN" van het instellingenscherm (SDD §3.5), niet in de wallpaper.
- **Git:** de agent werkt op `rewrite-libgdx`. De vorige versie staat op tag `v1.7.0` (en op `main` tot de merge).
- **Store-teksten en privacyverklaring:** `docs/play-store/STORE_LISTING.md` en `docs/PRIVACY_POLICY.md`, beheerd door de eigenaar.

## Agent

(afwijkingen van het SDD en eigen keuzes, met reden)

**Fase 1 (17-12-2026)**
- **Assets in `assets/` in de projectroot**, niet in `android/assets/`: zo staat het in het gdx-liftoff-skelet, en Android en desktop delen die map (`android/build.gradle` → `assets.setSrcDirs(['../assets'])`).
- **Zichtbaarheid via de engines:** LibGDX roept `ApplicationListener.pause()` niet aan als een wallpaper onzichtbaar wordt. Daarom meldt elke engine (`KettenLiveWallpaperService.KettenEngine`) zijn eigen zichtbaarheid, en `AndroidPlatformBridge` meldt de receivers voor batterij en tijd af zodra geen enkele engine meer zichtbaar is.
- **Datum zonder voorloopnul:** `1 MEI 2026`, niet `01 MEI 2026`. Het SDD geeft alleen een tweecijferig voorbeeld.
- **Logregels (tag `KETTEN`) voor REQ-16:** bij zichtbaar worden staat in de log hoeveel frames er gerenderd zijn terwijl de wallpaper onzichtbaar was (moet 0 zijn), en bij elke minuut-tick hoeveel frames er sinds de vorige tick waren.
- **Desktop `--screenshot <bestand.png>`:** rendert één beeld en sluit af. Voorloper van `--export` (§11).
- **Android-build gecontroleerd (17-12-2026):** `android:assembleDebug` en `android:lintDebug` slagen zonder fouten of waarschuwingen. De samengevoegde manifest bevat ook `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (een interne signature-permissie), `androidx.startup.InitializationProvider` en `ProfileInstallReceiver`. Die komen van AndroidX-bibliotheken die LibGDX meeneemt. Het zijn geen permissies die de gebruiker ziet of die in de Data safety thuishoren.
- **D8-waarschuwing** "Unexpected error during rewriting of Kotlin metadata" bij `kotlin-stdlib` 2.5.0: alleen een waarschuwing, de build slaagt. Hij komt doordat Kotlin nieuwer is dan de D8 in AGP. Controleer in fase 11 of de R8-release er last van heeft (REQ-27).

**Fase 2 (17-12-2026)**
- **Bayer en texel uit `gl_FragCoord`:** de palet-shader leidt de art-pixel af van `gl_FragCoord / pixelSize` en leest het texelmidden van de FBO. Hij gebruikt dus niet de geïnterpoleerde texture-coördinaat. Zo leest elk p×p-blok exact hetzelfde texel en dezelfde drempel, ook met `mediump` (REQ-03).
- **Palet als 6×1-texture:** GLSL ES 2.0 garandeert geen dynamische index in uniform-arrays in de fragment-shader.
- **Logo past zich aan het raster aan:** bij een grof raster (`pixelSize` 3–4) paste het logo van 39 art-pixels niet in het HUD-blok. De render-tests vonden dat (REQ-02). Er is nu een kleine variant (`logo_ketten_mark_small.png`, 26×18), net als de grote op het raster getekend door `tools/make_icon.py`, en een maximale hoogte van `0.054h` (SDD §4.4).
- **Render-tests:** `./gradlew lwjgl3:renderTests` rendert 64 beelden (4 formaten × `pixelSize` 1–4 × HUD-posities, plus het testbeeld) en controleert REQ-01, -02, -03 en -25, plus effen tinten k/5 in het testbeeld. Stand 17-12-2026: 64/64.
- **Testbeeld (`R` in de desktop-preview):** effen vlakken k/5 en een verloop. Alleen voor ontwikkeling; het alloceert per frame een paar `Pair`-objecten en staat nooit aan op Android.
- **Desktoptoetsen in fase 2:** `P`, `H`, `R`, `1`–`4` en `F`. De overige toetsen uit §11 komen in de fasen die ze nodig hebben.

**Fase 3 (17-12-2026)**
- **Printplaat als één mesh:** `PcbGenerator` (pure Kotlin, deterministisch, eigen SplitMix64, geen `MathUtils.random`) maakt polygonen met per vertex: anker, diepte `s`, offset in art-pixels en intensiteit. Ze worden per laag verzameld (substraat, koper, silkscreen, pads) en zo samengevoegd dat de tekenvolgorde klopt zonder depth-test. `PcbRenderer` bouwt de mesh alleen opnieuw bij een ander art-formaat; per frame zijn er dus nul allocaties. Het aantal vertices is ongeveer 9000 bij art 540 breed en 11000 bij 1080 breed, ruim onder de grens van 65535 voor short-indices (getest op 7 formaten).
- **Minimale breedte in de verte:** de breedte van sporen en pads schaalt met `s`, maar wordt nooit smaller dan 1 art-pixel. Daarom is de breedte een offset op het scherm en geen maat in het voorvlak.
- **Realistische printplaat (op verzoek van de eigenaar):** footprints, vias met annular ring en boorgat, octilineaire sporen en bussen, en een substraat met een lichte gradient (SDD §5.2). Rustig houden: componenten alleen dichtbij, bussen eindigen voor de horizon op vias, omwegen vallen weg, en sporen springen zelden zomaar opzij (2% per stap). Componenten zijn vast, net als de rest van de printplaat: ze groeien niet mee in de tijd (besluit van de eigenaar, 17-12-2026).
- **Componenten met relief (op verzoek van de eigenaar):** behuizingen als 3D-blokken en -cilinders in een V: vooraan opvallende onderdelen (SMD-elco, SOIC, QFP, radiale elco, pinheader), naar achteren steeds minder en kleiner, en voorbij `z = 2.5` niets meer. Pinheaders worden niet gedraaid, omdat de pinnen anders achter elkaar één staaf vormen. Behuizingen vóór plantenlaag 2 worden apart getekend (`PcbRenderer.drawFront`), zodat fase 4 ze na die laag kan tekenen. LED's: zie het volgende punt. Bijgevangen: sporen konden een fractie vóór de onderrand komen (diepte 1.05); het clearance-raster weigert nu alles vóór de onderrand.
- **Δ in de preview:** in de wallpaperkiezer (`isPreview`) telt de swipe niet mee. Daar is geen swipe, en sommige launchers sturen dan toch een offset.
- **Swipe zonder offsets:** sommige launchers sturen `NaN` of nooit een offset. Dan blijft `homeOffsetX` 0.5 en staat Δ op 0.
- **Render-tests:** per formaat een neutraal frame plus swipe 0/1 en horizon ±1 in X en Y. Elk wordt vergeleken met het neutrale frame: het HUD-blok moet pixel-identiek zijn (REQ-11: HUD-verplaatsing 0) en de printplaat moet bewogen zijn (REQ-12). REQ-02 controleert nu alleen boven de printplaat (vanaf 0.24h). Stand: 92/92. De unit tests van `DepthModel` controleren voor elke laagdiepte en elke Δ van −60 tot 60 dat de plantvoet en de printplaatrij even ver schuiven. Ook de afronding is gelijk aan die van de shader.
- **Twee LED's (op verzoek van de eigenaar, 17-12-2026):** links en rechts vooraan op de printplaat, aan of uit met de nieuwe instelling `leds_enabled` (standaard aan; de schakelaar komt in fase 6 in `SettingsActivity`). Brandend: koepel in tint 5 en een gloed die additief (`GL_ONE, GL_ONE`) bij de intensiteit van de printplaat wordt opgeteld. De gloed is de enige plek naast het substraat zonder exacte tint, en tint 5 komt alleen voor in de brandende LED's; beide worden getest. Ze zijn bewust statisch: knipperen of pulseren zou continu renderen vragen en kost batterij. Render-tests: per formaat een frame met de LED's uit, dat vergeleken wordt met het neutrale frame (HUD gelijk, printplaat veranderd). Stand: 96/96.
- **LED's feller, licht op de planten (op verzoek van de eigenaar):** de hele lens brandt nu wit (tint 5), met een lichtkrans in de lucht rond de LED en een grotere gloed op de printplaat (0.5, straal 34). Witter dan tint 5 kan niet binnen het palet; feller oogt het door de krans. In fase 4 schijnen de LED's ook op de planten in de buurt. Dat is begrensd tot 0.85, zodat tint 5 alleen voor de LED zelf blijft (SDD §6). De posities staan in `PcbGeometry.ledPositions`.

## Fase 4: vegetatie (LOW_VEGETATION)

- **Stijl naar het originele ontwerp (owner, 17-12-2026):** de eigenaar leverde de render van het originele KETTEN-logo-ontwerp als referentie. De vegetatie volgt die: ranken die langs de zijkanten omhoog groeien en bovenin een boog maken, een leeg midden voor het logo, gestippelde bladeren met rand en nerven, varens met gelobde veren, gras, wortels over de printplaat en gloeiende knopen. Amber accenten uit het origineel vallen weg: het palet is groen-monochroom (§4.1).
- **Bladvulling 0.50 in laag 3:** dat valt onder de 0.55 die eerder in §6.2 stond. Het geeft precies het stippelraster (tint 2/3) van het origineel; de rand en de nerven liggen in 0.60 en 0.80. §6.2 is aangepast naar 0.50–0.85.
- **Space colonization met grote invloedstraal:** met een kleine straal (34–56 eenheden) liepen de ranken vast zodra het volgende aantrekpunt buiten bereik lag. Met 70/90/110 en een stopregel van 40 rondes zonder groei bereiken ze de bovenmarge. De tijdlijn eindigt bij de laatste ronde met groei.
- **Basis is dik:** de diktes van de basis worden berekend zonder de groei van de dag (REQ-07: de basis is elke dag gelijk). Daarom tellen basistoppen als half dikke takken; anders bleven de hoofdstammen dun.
- **Marges per laag in plaats van 2 px:** REQ-06 geldt "in elke combinatie". Daarom wordt de zone per laag verbreed met de grootste verplaatsing en de wind. Laag 1 houdt zo een brede rand rond het blok (circa 45 art-pixels opzij); dat valt in de verte niet op. Render-tests controleren de vier hoeken van kantelen en swipen.
- **Bovenmarge 0.055h:** 48 dp op gangbare telefoons, zonder `density` uit het platform, zodat exports deterministisch blijven. De cutout volgt in fase 6 via `PlatformBridge`.
- **Generatie op een werkthread** (`ketten-vegetation`, lage prioriteit), upload op de GL-thread bij het volgende frame. Exports en render-tests wachten erop (`awaitVegetation`).
- **Groei en dag in de app:** `growth` en `dayKey` worden bijgewerkt met de teksten (minuut-tick, resume, instellingen), niet per frame (REQ-20). Desktop: `G`/`Shift+G` zet `g` vast, `T` en `D` verzetten tijd en datum.
- **Nog niet op een toestel getest:** de groei en de generatietijd op een telefoon (verwacht onder een seconde, op de achtergrond).
- **LED's vrij en tegenlicht vooraan (owner, 17-12-2026):** de LED's vielen achter de voorste planten, en hun licht viel op de voorkant van planten die ervóór staan. Nu houdt laag 3 een vrij venster rond elke LED, en is het licht per laag gericht. Laag 2 (erachter) krijgt licht van voren, laag 3 (ervoor) tegenlicht: randen, gras en dunne stengels gloeien op, bladvulling laat weinig door. Laag 1 krijgt niets. De varens van laag 3 staan in de hoeken en buigen over de LED's heen.
- **Stammen verdikken met de rank (owner, 17-12-2026):** secundaire groei in de vertex-shader met een factor en `tEnd` per vertex, zie SDD §6.2. De basis krijgt minder startdikte dan eerst (0.35 in plaats van 0.55 × `maxR` per top), omdat hij nu over de dag verder verdikt.
- **Kleur en bouw naar het originele ontwerp (owner, 17-12-2026):** de eigenaar wil de vegetatie zo dicht mogelijk bij `KETTEN_Origineel_Logo_Ontwerp.jpeg`, ook als dat van de SDD afwijkt. Nieuw palet van negen kleuren (neongroen 0–5, amber 6–8), gloed in de palet-pass, mozaïektegels in de vegetatie-shader, amber accenten, helderder planten en een opener grond. De balkencontrole van het testpatroon slaat een rand van 2 art-pixels over, omdat de gloed tot daar reikt. SDD v3.21 §4.1, §4.2 en §6.2.
- **Zwaardere stammen, vollere achtergrond (owner, 17-12-2026):** laag 3 dikker (`maxR` 6.5, volgroeid tot 2 × `maxR`, met wortelvoet) en met een donkerder lijf rond de heldere kern; laag 1 en 2 krijgen meer ranken, attractoren en bladeren, en laag 2 weer struiken aan de zijkanten. Het midden blijft vrij voor de HUD.
- **Vijf lagen, contrast en luchtige voorgrond (owner, 17-12-2026):** minder blad vooraan en meer contrast, zodat de stam hard afsteekt; daarachter een achtergrond van drie steeds donkerder lagen die ook opgroeien, waarvan alleen de diepste (onder tint 1) achter de HUD mag. Twee achtergrondlagen toegevoegd (diepte 0.11 en 0.13). LED's naar ongeveer 30 % / 70 % zodat de voorste stammen op 15 % / 85 % kunnen staan (op de oude plek blokkeerde het LED-venster de stam, en bij een lage HUD liep een stam meer naar binnen vast in de vrije zone). REQ-06 en REQ-11 staan kleur 0 en 1 in het HUD-blok toe; de gloed is een ondergrens zodat de halo van de HUD niet meebeweegt met de laag erachter. SDD v3.23.
- **Getekende delen uit een atlas (route 1, owner, 17-12-2026):** stammen, voet, stengels en bladeren van laag 3 en 4 komen uit `assets/veg/atlas.png` (1024×256, mipmaps). Het procedurele skelet bepaalt waar ze komen. Tegels herhalen langs de stam, sprites ontvouwen vanaf hun voet. Texels zijn intensiteit: grijs is groen, (I, 0, 0) is amber. De atlas en `VegAtlas.kt` komen uit `tools/make_veg_atlas.py`; bladeren zijn uitgesneden uit het originele ontwerp, en de stamtegels en de voet tekent `tools/draw_parts.py`. De diepte kreeg hogere achterbomen, struikjes, bodembedekking en ranken die naar voren lopen tot aan de sporen van de printplaat (`traceEnds`). De amber hangertjes zijn weer instelbaar: `amber_hangers` Uit / Weinig / Veel, standaard Weinig.

## Fase 5: tijd, seizoen, licht, wind en deeltjes

- **Lichtmodel (owner, 17-12-2026):** "LED's geven licht; de stammen moeten donker worden als de LED's uit zijn." Elk deel heeft nu een eigen helderheid. Wat zelf gloeit (knopen, knoppen, hangertjes, vonken, koperaders) houdt zijn licht (vlag `emit` per vertex, 23 floats). De rest wordt belicht door twee bronnen. De eerste is het omgevingslicht per laag (1, 1, 1, 0.75, 0.55) × daglicht × seizoen. De tweede zijn de LED's, met een zachte afval 1 / (1 + (d/R)²), R = 1.6 × de lichtstraal van de pipeline, en een sterkte per laag van 0, 0, 0.15, 0.7 en 1.1. De verre lagen leven dus van omgevingslicht, en de voorste stammen worden donker als de LED's uit staan. Het oude tegenlicht (`u_backlit`) en het mozaïek zijn weg.
- **Dagcyclus (REQ-09):** `SceneClock.timeMode`: DAY 09:00–18:59 (1.00), DUSK 06:00–08:59 en 19:00–21:59 (0.78), NIGHT 22:00–05:59 (1 − `night_dim`, standaard 0.45). Het daglicht dimt planten, printplaat en componenten, maar niet de LED's, hun gloed of de HUD. Getest op elke minuut van de dag.
- **Seizoenen (REQ-08):** `SceneClock.season`, meteorologisch, 29-02 is winter. Ze worden ingesteld met `seasonOverride` (`season_mode`, de schakelaar volgt in fase 6). Een nieuw seizoen genereert de vegetatie opnieuw.
  - Lente: kleinere jonge bladeren, meer knoppen, licht × 1.06.
  - Zomer: de meeste bladeren.
  - Herfst: 30 % kale toppen, ruim een derde van de getekende bladeren amber, licht × 0.88.
  - Winter: 60 % kale toppen en rijp op de bovenkant van twijgen, licht × 0.92.

  Een test controleert dat zomer meer blad heeft dan herfst, en herfst meer dan winter.
- **Wind (REQ-13):** in `veg.vert`: `Δx = round(sin(t·ω_i + φ_i + x·0.006) · A_i · w²)` met `A_i` = 2 × `WIND_FACTOR`, een trage vlaag (0.7–1.0) en ω van 1.2 tot 2.0 rad/s per laag. De voet (gewicht 0) en de printplaat bewegen nooit. De render-test vergelijkt per formaat twee frames met windtijd 0 en 1.7: de onderste 18 % moet pixel-identiek zijn en erboven moet iets bewogen hebben. Dat slaagt op alle vier formaten.
- **Deeltjes:** `ParticleSystem` is een vaste pool van 48 die nooit alloceert; de stap is begrensd op 0.1 s en het systeem is deterministisch per dag en seizoen. Getekend door `ParticleRenderer`, additief, na laag 4 en vóór de HUD.
  - Lente: sporen die opstijgen.
  - Zomer: knipperende vuurvliegjes, alleen bij schemer en 's nachts.
  - Herfst: vallende getekende bladeren, deels amber.
  - Winter: glinsterende kristallen.

  Nooit in het HUD-blok (met marge) en nooit in de bovenmarge.
- **Renderen op aanvraag blijft:** zolang de wallpaper zichtbaar is en er wind of deeltjes zijn, vraagt elk frame het volgende aan na 1000/`max_fps` ms (standaard 20). Op Android gaat dat via één herbruikte `Runnable` op de main looper, zonder extra thread; bij onzichtbaar wordt hij geannuleerd. De desktop gebruikt een herbruikte `Timer.Task`. De animatietijd loopt alleen als er frames getekend worden.
- **Render-tests:** de checks uit het oude palet (REQ-01, -02, -03 en de balken van het testpatroon) passen niet meer bij de gloed-pipeline en falen nog. REQ-13 slaagt. Herzien van de checks staat open.

## Fase 6: instellingen en preview

- **`WallpaperSettings` in core:** de instellingen uit §3.3 als één dataklasse, met `sanitized()` voor waarden buiten bereik, `previewActive`, `live()` ("Alles terug naar live" wist alleen de `preview_*`-waarden) en `effectiveNow()`. Daarin zit de voorrangsregel: de preview-datum bepaalt de datumtekst, het seizoen bij AUTO, `dayKey` en de groei; de preview-tijd bepaalt de klok, de groei en het dagdeel. Dag 366 in een kort jaar wordt 31 december. Unit tests: REQ-23 en de `WEBSITE_URL` (REQ-33).
- **Opslag:** `SharedPreferences` heet nu `ketten_wallpaper_prefs`, zoals in het SDD. De amber-keuze uit de testversie (`ketten_settings`) wordt niet overgenomen; die stond alleen in debug-builds. AUTO en "live" zijn een ontbrekende sleutel.
- **Direct doorvoeren:** de `OnSharedPreferenceChangeListener` staat in `AndroidPlatformBridge`, als veld (de listener wordt zwak vastgehouden), en is alleen geregistreerd zolang de wallpaper zichtbaar is. Wijzigingen terwijl hij verborgen is, worden gelezen zodra hij weer zichtbaar wordt. Alleen pixelgrootte, HUD-positie en amber laten de scène opnieuw opbouwen; de rest past alleen teksten en uniforms aan.
- **Instellingenscherm in code:** een lijst rijen in de kleuren van de wallpaper, zonder support-bibliotheken. Een keuze opent een dialoog met één keuze, schakelaars voor aan/uit, een schuif voor nachtdimming (0–70 %) en tijd- en datumkiezers voor de preview. Biome, gyro en weer komen in fase 7–9. Ook de bronvermelding van het weer volgt pas met het weer zelf; nu staat alleen het pixelfont (Silkscreen, OFL 1.1) erin. De zin in "Over KETTEN" is voorlopig: de eigenaar kan hem vervangen.
- **HUD:** de contactregel staat op −0.104h en `PREVIEW` op −0.123h, en niet op −0.110h en −0.125h zoals in §5.3. Op die plek zouden de twee regels elkaar raken, en zou het label buiten het blok (−0.13h) uitsteken. De contactregel komt in hoofdletters, zoals de rest van de HUD, en is maximaal 32 tekens.
- **Vergrendelscherm (REQ-24):** `KeyguardManager.isKeyguardLocked` wordt gelezen bij zichtbaar worden, en `ACTION_USER_PRESENT` meldt het ontgrendelen. Zolang het scherm vergrendeld is en `hud_on_lockscreen` uit staat, zijn tijd, datum, batterij en contactregel leeg. Elke regel houdt zijn plaats, dus de layout springt niet. Render-test per formaat: open en vergrendeld vergeleken op de verlichte vormen. Logo, ondertitel en `PREVIEW` moeten identiek zijn en de klok moet weg zijn; de gloed van de verdwenen klok mag een paar niveaus schelen. Dat slaagt op alle vier formaten.
- **Cutout (vrije zone 2):** `PlatformBridge.cutoutTopPx()` geeft vanaf API 29 de onderrand van de cutout bovenaan (`Display.getCutout`). De bovenmarge van de vegetatie en de deeltjes is de grootste van 0.055h en cutout + 0.01h.
- **Desktop:** `S` doorloopt de seizoenen, `I` zet de wind aan of uit, `L` simuleert het vergrendelscherm (§11). De functie voor de desktop-overrides heet nu `overridesChanged()`, omdat `settingsChanged()` de platformgebeurtenis is.

**Na fase 6 (owner, 17-12-2026)**
- **Bomen door de HUD:** de keep-out-zone rond het HUD-blok sneed de linker boom weg. Nu groeien alle lagen door het blok heen. Achter elk HUD-element ligt een schaduw (`HudRenderer.shadowRects`, maximaal 8 rechthoeken), en daarin houden planten 14 % van hun licht met een zachte rand. Lege regels (vergrendelscherm, geen contactregel) werpen geen schaduw. REQ-06 en REQ-11 zijn mee veranderd: de render-tests vergelijken binnen de schaduw alleen tekst-heldere pixels (groen > 0x80, tussen tint 2 en de tekst in tint 3). REQ-24 vergelijkt de schaduw van wat op het vergrendelscherm blijft staan.
- **KETTEN in 3D:** een extrusie van 3 × de font-eenheid naar rechtsonder, van tint 2 naar donker, en een rand van 1 px in tint 5 boven het woordmerk.
- **Scherpere HUD-tekst:** Silkscreen is een pixelfont op een raster van 8 eenheden per em. Groter tekenen maakt de pixels dus groter, en op schermresolutie tekenen helpt niet. Voor scherpere tijd en datum is een ander lettertype nodig; de keuze ligt bij de eigenaar.
- **Kettinglogo uit de HUD (owner, 17-12-2026):** KETTEN staat nu alleen, groter (24 font-eenheden, zo hoog als de tijd) op +0.080h, met een veel diepere 3D-extrusie: twee font-pixels naar rechtsonder in 1-px-lagen, van tint 3 naar donker, en een bovenrand in tint 5. De eerste versie was op het toestel te subtiel.
- **HUD op schermresolutie:** de HUD tekent in schermpixels in plaats van op het art-raster. Silkscreen houdt zijn hele font-pixels (eenheid = min(w, h/2)/270, 4 px op 1080×2400). Een glad lettertype wordt op zijn kapitaalhoogte geschaald, zodat elke kandidaat de tijd even hoog toont. Ook de HUD-schaduw rekent nu in schermpixels.
- **Lettertype VT323 voor de hele HUD, ook KETTEN (owner, 17-12-2026):** gekozen uit VT323, Share Tech Mono en Orbitron (alle OFL, gedownload van github.com/google/fonts) en Silkscreen. Silkscreen en zijn `OFL.txt` zijn uit de assets gehaald; VT323 staat er met `OFL-VT323.txt`, en de credit in Over KETTEN is aangepast.
- **Het reliëf van KETTEN beweegt mee met de gyro (owner, 17-12-2026):** de achterkant van de extrusie schuift met de parallax van de scène (Δ van het dieptemodel, dus gyro én swipe), het voorvlak blijft staan. REQ-11 controleert daarom in het KETTEN-vak alleen het voorvlak (groen > 0xC0); de zijkanten blijven daaronder.
- **Gyro eerder dan fase 8 (owner, 17-12-2026):** de eigenaar miste de optie. `GyroFilter` (core, getest) zet roll en pitch om naar horizon −1..1: ±25° is ±1, een neutrale stand die in ~3 s meeschuift, en een laagdoorlaatfilter. Onder een stap van 0.002 vraagt hij geen frame. `GyroController` (Android) gebruikt `TYPE_GAME_ROTATION_VECTOR`, met `TYPE_ROTATION_VECTOR` als terugval, op `SENSOR_DELAY_UI`, en is alleen geregistreerd als de optie aan staat én de wallpaper zichtbaar is (REQ-14). Hij stuurt hooguit `max_fps` keer per seconde een nieuwe horizon. Het instellingenscherm toont de waarschuwing uit §3.3 vóór het aanzetten, en "niet beschikbaar op dit toestel" zonder rotatiesensor. De richting van de assen moet nog op een toestel worden gecontroleerd.
- **Render-checks HUD:** een tekstpixel telt als bewogen als één frame daar tekst toont (groen > 0x80) en het andere meer dan 0x20 verschilt. Kleinere verschillen zijn de gloed van takken die erlangs bewegen.

## Fase 7 en de wensen na de gyro (owner, 18-12-2026)

- **Tafereel tot de bovenrand:** de bovenmarge (48 dp, of de camera-uitsparing) is vervallen; de eigenaar had die gevraagd vanwege de camera, maar wil nu het hele scherm benutten. `TOP_MARGIN` is 0 en de planten groeien een maximale verplaatsing voorbij de bovenrand. Omdat de basis nu langere stammen heeft, is `MAX_NODES` verhoogd van 3500 naar 5000. Zonder die verhoging bereikte de diepste laag het maximum al vóór de daggroei. Een generatie duurt op de desktop 0,1–0,25 s per bioom.
- **Instellingen als paneel boven de live achtergrond:** `SettingsActivity` gebruikt het thema `KettenSettingsTheme` (`windowShowWallpaper`), dus achter het paneel draait de echte wallpaper. `SettingsSheet` heeft drie standen:
  - dicht: alleen de kop met "KETTEN" en een hint;
  - half: instellingen wijzigen en tegelijk het effect zien;
  - vol.
  Slepen aan de kop verplaatst het paneel altijd. In de lijst schuift slepen omhoog het paneel open, en slepen omlaag sluit het zodra de lijst bovenaan staat. Een tik op de kop wisselt tussen dicht en half. Is KETTEN al de achtergrond, dan opent het scherm dicht; anders vol, met de knop "Instellen als achtergrond".
- **Klokpositie in de goede volgorde:** de lijst toont nu Hoog, Midden, Laag, van boven naar beneden zoals op het scherm.
- **Vier biomen (fase 7):** Loofbos, Dennenbos, Jungle en Microbiologie, als profielen van dezelfde generator (SDD §6.2). Een eerste versie om met de eigenaar te bespreken. De keuze staat onder Scène → Landschap, met de desktoptoets `B` en het spec-veld `"biome"`. De printplaat is voor alle biomen gelijk: het is de "grond" van het merk, en de SDD noemde alleen "per bioom volgt".
- **Tests per bioom:** REQ-07 (zelfde invoer, zelfde beeld; elke dag dezelfde basis) en het mesh-contract lopen over alle biomen en seizoenen. De test "groeit overdag" telt nu de geometrie die erbij komt, omdat de basis van de diepste laag al tot de bovenrand reikt. De render-matrix heeft per bioom en formaat een neutraal frame, een gekanteld frame, de groei bij g 0, 0.5 en 1, en het HUD-vak, plus elk seizoen één keer. De groeiframes renderen zonder deeltjes: vuurvliegjes mogen nu tot bovenin zweven, maar REQ-02 meet de groei van de planten. Stand: alle checks slagen, behalve de oude paletregels REQ-01 en -03 (bekend, door de eigenaar losgelaten).

## BioLight-laan (22-12-2026)

- **Live weer geschrapt (eigenaar):** te veel gedoe met permissies. Storetekst, README en privacyverklaring moeten hierop nog worden aangepast.
- **Nieuwe achtergrond (eigenaar: "niet in perspectief, inspiratieloos"):** de verre bomen waren schermhoog en lazen daarom als behang. Ze staan nu in vier rijen (`Avenue`, diepte 0.12 tot 0.38) langs een pad naar één verdwijnpunt, en hoogte, dikte en afstand schalen met de diepte. Het verdwijnpunt ligt op 0.30h, zodat de printplaat meer ruimte krijgt.
- **Groei uit de PCB:** de vaste vorm is nog elke dag gelijk, maar groeit nu overdag uit de print: 's ochtends zaailingen, 's avonds volle bomen. `baseVertices` betekent dus "elke dag dezelfde vorm", niet meer "altijd zichtbaar".
- **BioLights:** elke boom in de laan heeft een lampje aan de voet, gevoed door een spoor uit de hoofdbus. Elke 9 seconden loopt er een energiepuls door de sporen de bomen in (uit als leds of wind uit staan).
- **Licht aan de horizon:** een koepel van ledpunten met nevel (`SkyRenderer`), die precies op 0 eindigt. `glow_final.frag` zet de zwakste gloed uit, zodat die pixels op AMOLED zwart blijven.
- **HUD:** nieuwe instelling `hud_enabled`; standaardpositie is nu `MIDDLE`.
- **Render-tests:** REQ-06 en REQ-11 slagen (de koepel krijgt dezelfde schaduw achter de HUD als de planten). REQ-02 (zwart boven de planten) en REQ-13 (print staat stil) passen niet meer bij de nevel en de energiepuls en moeten worden herzien, net als REQ-01 en -03.

## Rankenstijl naar de referentieafbeelding (22-12-2026)
- **Weergave:** alle planten gaan door `MatrixPass`: eerst klein getekend (2 texels per cel), daarna als tekens op een vast raster. Verre lagen hebben fijnere cellen.
- **Vorm:** de voorste twee lagen van lage vegetatie, jungle en loofbos zijn verweven ranken met wortels over de print, varens, spiralen, knoppen en lichtdraden (`organicLayer`). Dennen en paddenstoelen hebben alleen de nieuwe weergave, niet de nieuwe vorm.
- **Tikken** (vervangt SDD §1.3 "tikken doet niets"): een lichtring vanuit de plek van de tik, via `COMMAND_TAP`; geen permissie nodig.
- **Opladen:** de energiepuls loopt 2,6× sneller zolang de telefoon aan de lader zit.
- **Engine:** blijft LibGDX. De stijl zit in shaders en in de vormen, niet in de engine.
- **Tests:** `seasonsChangeTheLeaves` telt nu alle onderdelen van de voorste lagen over 8 dagen; de oude telling zag alleen bladeren uit de atlas.

## Planten op volle resolutie (22-12-2026)
- Rien vond het raster toch te pixelig. `MatrixPass` is vervallen; de planten worden rechtstreeks op schermresolutie getekend met zachte randen (blending). De vormen blijven gelijk.
- Bladnerven, bast en lichtkernen komen uit `veg.frag` (`kind`: 1 blad, 2 hout, −1 lichtpunt). Vallend herfstblad wordt ook door de shader getekend in plaats van uit de atlas.
- De wind schuift niet meer in hele kunstpixels, dus beweegt vloeiend. De tikring zit nu in `veg.frag`.

## Stijlkeuze, organische laan en nieuwe biomen (22-12-2026)
- **Instelling `plant_style`:** `FLOWING` (standaard) of `PIXEL`. `MatrixPass` is terug, maar alleen voor de pixelstijl; de textuur ontstaat pas als die stijl aanstaat.
- **Laanbomen:** een doorgaande scheut met zijtakken, overal gebogen hout, wortels en bladeren in kluwens.
- **Dennenbos** (`spruceLayer`): sparren met hangende naaldtakken en dennenappels met amberkleurig licht. **Microbiologie** (`fungiLayer`, `mushroom`): lamellen die gloeien; je ziet de onderkant alleen van hoeden boven de horizon.
- **Bladvorm per bioom:** eikenlobben in het loofbos, ingesneden blad en bloemen in de jungle.
- **Wind:** `WIND_BASE` van 2 naar 3,2 kunstpixels.
- De oude plantgenerator (`Vines` en hulpfuncties) is verwijderd; hij staat nog in git (7a153f1).
- **Testversie apart (22-12-2026):** de debugbuild heet `nl.ketten.livewallpaper.test` ("Ketten TEST"), zodat hij naast de Play-versie kan staan. De release is ongewijzigd.

## Lampjes aantikken en aanraking op het startscherm (22-12-2026)
- **Aanraking:** niet elk startscherm stuurt `COMMAND_TAP` door (op de S25 Ultra kwam er niets aan), dus `KettenEngine` leest nu de aanrakingen zelf. Alleen korte tikken tellen. Het commando blijft als terugval.
- **Leds** (`LedLights`): een tik rond een led zet het licht daar aan of uit; het klimt in 1,1 s langs de planten omhoog of zakt weer. De planten zelf reageren niet (keuze eigenaar). Het tikgebied loopt iets boven de led door, omdat het dock er vaak overheen ligt. De stand wordt bewaard (`leds_out`).
- **App-iconen:** de wallpaper krijgt ook tikken op iconen. Verdwijnt hij binnen 1,2 s na een tik, dan gaat het licht terug naar hoe het was. Tikken op het instellingenvel tellen niet (`sheetTop`).
- **Instellingen:** `touch_leds` en `touch_ring`, beide standaard aan. `leds_enabled` is vervallen; wie die uit had, begint met alle lampen uit.
- **Laan:** een tik op de lichtkoepel schakelt laanlampjes, koepel en energiepuls. Aan loopt van dichtbij naar de koepel, uit andersom (1,5 s). Uit blijft een spoor van de koepel zichtbaar, zodat je hem terugvindt.
- **Versie 2.1.0, `versionCode` 11:** de laan, de vijf nieuwe biomen, de stijlkeuze en de aantikbare lampen.
