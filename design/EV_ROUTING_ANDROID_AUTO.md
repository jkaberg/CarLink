# EV routing for Android Auto: the car's battery in Google Maps (issue #115)

> **Status: current.** Plan for issue #115, written 2026-11-30 and revised after an independent
> review the same day (section "Review"). The wire facts come from open-source projects (list at
> the end).

## Goal

When the driver turns on **Share battery with the phone** on a BYD, Android Auto tells the phone
the car is an electric vehicle and streams a vehicle energy model. Google Maps then shows the
battery % on arrival, suggests charging stops with charge time, and updates the plan while driving,
as on Ford's Mach-E and F-150 Lightning. The same switch gives CarPlay the battery (DiPlay's
existing `battery_to_iphone`, which CarLink never exposed, so neither engine got it before). On
CarPlay that is less: iAP2 vehicle status (charge, range, range warning). The only result recorded
on a BYD (DiPlay `docs/BYD_NAVIGATION.md`) is Apple Maps offering a charger at a low charge; no
battery % on the iPhone or arrival prediction has been seen.
Off by default. Non-BYD screens and cars without a usable battery see no change.

## Wire protocol

Sources: aa-proxy-rs `src/mitm.rs` / `src/ev.rs`, Open-HMG `docs/ENERGY-MODEL.md` (decompile of
Maps 26.43, tested on an Ioniq 5 and EV6), openautolink's service-discovery handling,
open-android-auto's enums, and Google's VEM v1.2 schema (field names only).

1. **Service discovery**, sensor service:
   - sensors **23** (`VEHICLE_ENERGY_MODEL`) and **6** (FUEL),
   - field 3 `supported_fuel_types = [10]` (ELECTRIC),
   - field 4 `supported_ev_connector_types` in Android Auto wire numbers: J1772 1, Type 2 2,
     CHAdeMO 3, CCS1 4, CCS2 5, GB/T 9. These differ from AOSP VHAL's numbers. Values above 9
     (GB/T DC 10, NACS 14) are newer, and some receivers reject them.
   - Repeated `int32` is written unpacked, as aa-proxy-rs and openautolink write it. Phones accept
     both packed and unpacked.
2. The phone sends `SensorRequest{23}` and `{6}`. DiAuto answers success, as it does for every type.
   CarLink then sends the first value **on the same transport**, the way DiAuto primes LOCATION.
   `CommManager` would drop it before `TransportStarted`, which is openautolink's lost-first-model bug.
3. `SensorBatch` field 23 carries the model as an embedded message (`ba 01 <len> …`, as in Ford's
   capture). Field 6 carries `FuelData{level %, range in metres, low}`.
4. Send again on every reading and at least every 30 s. A send counts only when the transport
   accepted it. Each send replaces the previous one. Maps re-plans only when road load or aux drain
   move a lot, so those stay fixed during a session. Only energy (and later temperature) change.
5. Fuel type and plugs alone do not turn EV routing on (aa-proxy issue #19): the model has to
   arrive, with energy > 0.
6. Every type CarLink announces must parse as a `SensorRequest` (a required proto2 enum). An
   unknown number throws, and that ends the session. A unit test covers this.
7. Later, not in this change: sensor 26 (SoC curve, arrival targets), preconditioning (field 10),
   and the VehicleEnergyForecast return path (0x8008).
   What is known (2026-12-18): phones send the forecast from protocol version 5.1 on (openautolink,
   aa-proxy-rs), and DiAuto announces 1.2, so none is expected until that is raised, which changes the whole
   session and needs its own test. CarLink logs the message if it comes (`vehicle energy forecast`). Its
   fields are in BYD's own DiCarServer (`energy_forecast.proto`, wheregoes/byd-dolphin-hacking): next-stop
   arrival Wh, distance, time, and the charging stop's departure Wh, power and minutes. Sensor 26 is only
   known as an opaque bytes field; no source documents its content, so there is nothing to send yet.

## The energy model

Maps reads only current energy (1.3.1) and capacity (1.4.1) on the phone. **Maps' battery % is
1.3 ÷ 1.4**, not the car's %. Google's servers make the prediction from the rest. A model with only
1.3 and 1.4 is unproven for arrival %, so CarLink sends the full shape of the working models.
That shape is Open-HMG's generator (AGPL-3.0, CarLink's licence too), re-implemented in Kotlin with
the formulas, not copied tables:

| Field | Content | CarLink value |
|---|---|---|
| 1.2.1 | mass, kg | car model |
| 1.3.1 | current energy, Wh | **% × 1.4**, so Maps' % equals the dash; at least 1 Wh |
| 1.4.1 | capacity, Wh | car model's usable pack, else the measured one (see Capacity) |
| 1.6 / 1.7 | air density / outside °C | 1.225 / the car's outside °C with each reading (instrument, else the A/C sensor on DiLink 5), 15 when it reports none |
| 1.10 | max charging rate, W | car model's DC peak |
| 2.1-2.3 | road load A, B, C (N, N/(m/s), N/(m/s)²) | A = mass·g·0.009, B = 1.5, C = ½·ρ·Cd·frontal area |
| 3.7 | drivetrain loss by speed × wheel power | 300 W + 40 W per m/s + 6 % (no regen rows, as Ford) |
| 4.1 | charge power by energy | the DC curve on the pack's axis, as Ford and Open-HMG send |
| 5.4 | battery loss by power | I²R, 2 kW at 100 kW |
| 7 | aux drain by outside temperature | ~400 W mild, heater below 10 °C, A/C above 24 °C |
| 8.1 | time to full per charger power | integrated from the DC curve and on-board charger, rows descending |

**Car models** (setting, BYD only): 27 battery-electric export variants (Atto 1 / Dolphin Surf,
Dolphin, Atto 2, Atto 3 and Atto 3 Evo, Seal, Seal U, Sealion 7, eMAX 7 / M6, Han EV, Tang EV 86.4 and
108.8 kWh) and **Automatic**. Each entry has its usable pack, EU mass, drag area (Cd·A), DC peak and
on-board charger, from byd-trip-stats' `CarConfig.kt` (facts, BSL-licensed code not copied),
EV-database.org and BYD's spec sheets; the lower DC peak where they disagree. PHEVs and China-only
trims are out. Automatic picks a size class from the measured pack.

## Capacity, and which cars qualify

- A **chosen model** gives the capacity. This works on CAN cars too, which report % only.
  The car's state of health (`STATISTIC_BATTERY_HEALTHY_INDEX`, 1014 / 1145045032 on CAN-FD, 1145047080 on
  CAN; whole %, 50..100 accepted) wears it: 90 % SOH on a 60.48 kWh pack announces 54.4 kWh. It
  is read once per reader start and saved, because the capacity is decided before the first reading.
  A learned capacity is not worn again (remaining ÷ % is already the worn pack).
- `getBatteryCapacity` (1001 / 1146093584) is read and logged only. It is Ah on newer cars, but Ah
  does not identify the pack (135 Ah is 60.48 or 38.88 kWh; Tang 86.4's Ah is unknown; the Han's is
  disputed), so it picks nothing until real values from cars are collected.
- **Automatic** learns the capacity from CANFD readings (remaining ÷ %) at 50 % or above, smoothed,
  and stores it in CarLink's prefs. Low-% readings are never trusted (the review found DiPlay's
  "from 20 %" rule is not enforced on this path).
- EV is announced at service discovery when: the switch is on, the profile is BYD, and a capacity is
  known (chosen or learned). It does **not** wait for a live reading. The model goes out as soon
  as the first reading reaches `:aa`, so a slow ADB read no longer decides the session.
- The first session on an Automatic car only learns, and its log says why EV was not announced.

## Learned consumption (2026-12-19)

Maps cannot know what this car really uses: the model's road load comes from published figures. CarLink
measures it and sends a corrected one. No setting, no screen; "Reset learned" clears it, and the log and
the Diagnostics export say what was learned.

**Research**
- Maps' prediction runs on Google's servers from the energy model; the phone reads only the current energy
  and capacity. A new model makes it plan again when road load A moves by 50 N, B by 5 or C by 0.05
  (Open-HMG, `docs/ENERGY-MODEL.md`).
- Open-HMG's Hyundai/Kia mod learns one factor on the road load from 10 km motorway stretches; on an EV6
  it took the error from +10 % to -1 % by the second day. One factor, because motorway data cannot tell
  rolling from air resistance. Vahidi, Stefanopoulou and Peng (Vehicle System Dynamics, 2005) found the
  same limit for mass and grade: the estimate is only good when the driving excites each parameter.
- A physical model with a car-specific online correction is also what the recent studies use (Chalmers:
  6.3 % error before adaptation, 5.0 % after; Guo, Energy 290, 2024: least squares with forgetting).
- ABRP works the same way: one reference consumption, learned from live data.

**What the checks found in our own model**
- Tang: 14 % under EV-database's mild motorway figure (270 Wh/km at 110 km/h); the Atto 3, Seal U 87 and
  Sealion 7 were within 4 %. Its Cd·A was 0.827; Cd 0.335 × 2.83 m² is 0.948. It is still about 5 % under.
- Cold: 12 to 16 % under at -10 °C on those three. Only the heater was modelled. `EnergyModel.roadLoad` now
  adds stiffer tyres (1.5 % per °C under 15) and denser air. The tyre share is fitted to those figures.

- Winter: ISO 28580 corrects car tyres by about 0.8 % per °C; a coast-down study found 0.5 % for the whole car above
  6 °C. Our 1.5 % stands for the cold drivetrain and battery too. Open-HMG's Ioniq owner used 435 Wh/mi at -7 °C and 625
  at -24, far more than the heater explains. Not modelled: a warm-up on short trips, and slower charging of a cold pack
  (EV-database: no preconditioning on the Tang, Atto 3 and Seal U). No measured charging curve in the cold was found,
  so Maps' winter charging stops may be too short. The battery's temperature is logged to learn more.

**How it works** (`ConsumptionLearner`, `RoadFactor`, `DriveFactor`, `EvBatteryFeed`)
1. A stretch is 5 km or more at 60 km/h or more on average, with at least 10 steps of the battery reading
   used (0.1 kWh, or 1 % on cars that report only that: about 33 km on an Atto 3).
2. ratio = (energy used - drivetrain spin - climate table - climb - speed gained) ÷ the model's road load
   at the speeds driven and the outside temperature.
3. The long memory fades with distance (half after 300 km), one for mild weather and one under 5 °C. The model
   counts as 60 km of it, 20 km on Automatic. Saved per car model.
4. The drive has its own factor, where the long memory counts as 20 km (40 km when today is thriftier). So a long
   trip after weeks in town is corrected during the trip. It is kept for 6 hours, over stops and reconnects.
5. Three stretches and 24 km in a row more than 15 % above mean the car changed (a trailer): only they count then.
   The same below ends that. Limits 0.75 to 1.5.
6. Maps gets it at each start, at once when it moves past Maps' own limits for a new plan, and smaller changes
   (3 %) when they have settled.

**Objections, and what was done** (an independent review on 2026-12-19 found the first four)
- *A tailwind looks like a thriftier car,* and the way home is against it: lower figures are taken over slowly.
- *A gentle descent has no regeneration:* it only lowers the wheel power, so the climb counts with one share both
  ways. Stretches steeper than 20 m per km, or mostly braking, are dropped.
- *The battery reading is up to 10 s old,* 300 m on a motorway: the stretch is cut where the car was then.
- *The pack estimate moves with each reading,* which looks like energy used: it is held for the session.
- *Hills:* 100 m over 10 km is 0.7 kWh in a Tang, over a quarter of the stretch. GPS height takes it out; without
  a height a stretch counts 0.3 and never as a change.
- *The speed reads high:* GPS speed corrects the distance.
- *Cold learned twice:* the factor is measured against the model at that temperature.
- *Planning again for every degree:* the road load's temperature moves in 5 °C steps.
- *Town driving teaches nothing,* on purpose: braking and the heater hide the road load there.
- *Not used:* the car's slope sensor, its power reading and lifetime counters (BYDMate, Overdrive). Their addresses
  are not confirmed on a DiLink 3 CAN car, and the battery reading is fine enough. The speed, gear, battery %, range,
  charging, health and outside temperature addresses match Overdrive's and BYDMate's where they list them.
- *Automatic cannot recognise a Tang:* the head unit only says "BYD AUTO", and 80 to 87 kWh packs are in several
  models. Its smaller prior lets it learn faster instead.

**Not proven yet:** everything here is tested on simulated drives. A real drive has to show that the
stretches' ratios agree with each other, that Maps' arrival % gets closer, and that small corrections reach
Maps at all during a drive. With CarLink in the background, Android 10 may stop GPS; learning then goes on
without the height.

## BYD's own energy data, weighed (2026-12-27)

google-maps-automotive-patches (patched Google Maps Automotive on DiLink 3) feeds Maps from five BYD sources. Weighed
against what this model already does:

- **DiLink 5's battery** (TS car adapter, Sealion 7): adopted. Without it a DiLink 5 car sent no battery at all
  (`byd-sdk` `TsCarAdapter`, the fallback in DiPlay's `BydBattery.read`).
- **BYD's energy tables** (Google VehicleEnergyModel parts inside DiCarServer, `com.byd.car.server`): not adopted.
  BYD's tables still had to be scaled on the car, by 1.12 to 1.17 on a Dolphin's guided routes, which is what the
  learned road factor already does here from the second drive. The tables cover few models, give no DC curve above
  11 kW in the 81_* sets and none on DiLink 5, and reading them means deserializing another app's Java objects (about
  1,600 lines there). Small gain for a large, fragile reader.
- **BYD's trip log** (`/sdcard/energydata/EC_database.db`): not adopted. It would seed the road factor before the first
  drive, but its trips leave out stop-and-go (ratio 1.29 against 1.12 measured on routes), so the patches move their
  centre only half way and only when it lands outside the normal bounds: for a Dolphin, never. It also needs the
  storage permission or ADB. The 60 km prior here reaches the same value within a drive or two.
- **Auxiliary power from the BMS current while standing**, and **DC curves learned from the car's charges**: not now.
  Both are real but small for routing: the A/C's extra draw while driving is folded into the learned factor, and the
  generic LFP curve with each model's DC peak times stops well enough. Worth a look if forecasts on hot days or charging
  stops prove wrong in the car.

## Data flow

```
main process                                          ":aa" process
Settings › Navigation (BYD): Share battery, Car model   AaEngineHooks.install
  → UnifiedSettings.shareBattery / evModel                 HostIntegration.vehicleSensors = AaVehicleSensors
  → DiPlay battery_to_iphone + charging_connectors        ServiceDiscoveryResponse (// CarLink)
    (on change and before each CarPlay start)               discovery(): capability from the start extras
AndroidAutoAdapter.start                                  AapControlSensor (// CarLink)
  EvBatteryFeed.start: BydNavigationOutputs                 onSensorStarted(23|6, transport send)
    .batteryStatus(ctx).snapshot() every 10 s       ──▶   AaCommandReceiver.onReceive: COMMAND_BATTERY
  start command extras: ev capability (capacity,           handled at once (not on the command queue)
    plugs, model params) + the latest reading                → AaVehicleEnergy.onReading → send 23 and 6
AndroidAutoAdapter.stop: feed stops BEFORE COMMAND_STOP   COMMAND_STOP: clear (reconnects inside a session keep it)
```

- One channel for the session: the **start command extras** (every start: USB, wireless, Self
  Mode). No prefs cross processes.
- Readings carry `SystemClock.elapsedRealtime()`, the same clock in both processes.
- The feed stops before `COMMAND_STOP` and on every failure path. A battery broadcast after the
  stop would start `:aa` again with no engine, against the rule that no engine runs unless the host
  started it.
- An engine-internal reconnect (Quick reconnect, wireless recovery) runs a new service discovery
  in the same session. It announces EV again and gets the next reading.

## Engine changes (DiAuto, `// CarLink`, rows in `docs/VENDOR_CHANGES.md`)

1. `proto/sensors.proto`: enum values 22-26, and `SensorBatch.vehicle_energy_model = 23` as
   `repeated bytes`. `Sensors.java` is regenerated with protoc 25.1, the version the checked-in files
   came from (`Control.java` regenerates byte-identical from the old proto).
2. `proto/control.proto`: `SensorSourceService` fields 3 and 4 as `repeated int32`, and
   `Control.java` regenerated.
3. `HostIntegration.vehicleSensors` (`discovery()`, `onSensorStarted(type, send)`).
4. `ServiceDiscoveryResponse`: when `discovery()` is non-null, add its sensors, fuel types and plugs.
5. `AapControlSensor.sensorStartRequest`: after the response, call `onSensorStarted` with a sender
   on this transport.

## CarLink changes

- `carlink-core/.../ev/`: `ProtoWriter` (minimal proto2 encoder), `EnergyModel`, `EvVehicle`
  (`EvReading`, `EvProfile`, `EvCarModel`, `EvPlugs`), `EvCapacity` (learned pack),
  `EvBatteryFeed` (main), `AaVehicleEnergy` (`:aa`).
- `UnifiedSettings`: `shareBattery` (false), `evModel` (AUTOMATIC), `chargingPlugs` (CCS2_TYPE2),
  plus backup fields.
- `CarPlaySettingsPolicy`: on BYD, write `battery_to_iphone` and `charging_connectors` from these.
  One switch serves both engines. It overwrites an earlier DiPlay-only choice, and that is intended.
- `AdvancedSettings`: the comment "ADB-only vehicle data stays out" now names this deliberate
  exception. It is a first-class CarLink setting, BYD only.
- Settings › Navigation, BYD only:
  - the switch, with privacy text: Google Maps receives the battery level and the car's data;
  - a status line: battery % ready / approve CarLink on the car's screen / turn on ADB over network;
  - a **Check** button that asks for ADB approval (`mayAsk = true`, as `SystemWifi` does);
  - the car-model choice;
  - the charging-plugs choice.
- Logging: one line per session (EV announced or why not, model size). Each send is logged only
  at debug level. Readings stay out of the shared log.
- Debug builds: an exported debug-only receiver (`src/debug` manifest) feeds a fixed reading into
  the main-process feed and skips the BYD check, so the tablet and an Android phone can show whether
  Maps takes the model.

## Tests

- Encoder bytes, model fields (1.3 = % × 1.4, 1.4, mass, road load), monotonic charge rows,
  size < 12 KB, and per-model consumption at 100 km/h within published ranges.
- Capacity learning (ignores < 50 %, smooths, persists), the gate (off, not BYD, no capacity,
  chosen model), the throttle and resend, plug mapping.
- Every announced sensor type parses as a `SensorRequest`. Service discovery with and without the
  hook.
- Device: with the debug reading on the tablet and an Android phone, check whether Maps shows the
  battery and plugs. The arrival % needs a drive in a BYD, so the user does that.

## Review (2026-11-30): what changed

An independent review found one blocker and nine shoulds. Each was taken:
- B1: the gate needed a live reading at service discovery, which is a coin flip on USB and Self Mode.
  Now it is capability-based, and readings skip the command queue.
- S1: send the first value on the transport.
- S2/S3: BYD packs do not tell the body, so there is now a car-model choice. CAN cars are included
  through it.
- S4: % × capacity, and a learned capacity from readings at 50 % or more.
- S5: Self Mode, reconnects, and feed-before-stop.
- S6: 4.1 is added, 1.9 is dropped, matching the working models.
- S7: the deliberate exception is stated, and approval is owned.
- S8: a reachable debug feed.
- S9: the parse test.

NITs: range in metres, low flag from DiPlay's `lowChargePercent`, the monotonic clock, privacy text,
logging and docs.

## Sources

- BYD car models and the car's own readings (ids, units, which car checked what):
  `design/RESEARCH_2026-11_BYD_CAR_DATA.md`
- aa-proxy-rs (GPL-2.0-only; facts only, no code or blob): https://github.com/aa-proxy/aa-proxy-rs
- Open-HMG projection-ev-routing (AGPL-3.0): `docs/ENERGY-MODEL.md`, `docs/AA-INTEGRATION.md`,
  `tools/build_ioniq5_model.py`
- openautolink (GPL-3.0): `docs/ev-energy-model-reverse-engineering.md`
- open-android-auto (GPL-3.0): sensor and enum protos
- Google VEM v1.2 (names only): kangrio/CarService-AOSP `proto/energy_model.proto`
- Ford: https://www.ford.com/support/how-tos/ownership/ford-owner/ev-routing-for-android-auto
