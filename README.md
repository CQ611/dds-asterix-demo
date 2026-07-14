# Built as a learning project

I used an AI assistant to scaffold this example DDS project. I made guiding decisions about incorporating microservice architecture, testability, the DDS/ASTERIX test data, using RTI Connext, and modeling ownership failover both in QoS and in testable app code to help me gain a deeper understanding of how to work with these concepts.

# ASTERIX Track Distribution over DDS

[![CI](https://github.com/CQ611/dds-asterix-demo/actions/workflows/ci.yml/badge.svg)](https://github.com/CQ611/dds-asterix-demo/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

A compact but realistic **air-traffic-surveillance data pipeline**: recorded **ASTERIX**
radar/system-track messages are decoded and distributed as typed samples over **OMG DDS**
(RTI Connext) across independent **microservices**, with a **fully unit-tested** (JUnit 5 +
Mockito) middleware-agnostic core.

It mirrors how real Air Traffic Management systems move surveillance data, and it is built so
the interesting logic runs — and is tested — **without any DDS broker, network or native
library** on the classpath.

## Contents

- **[Installation & getting started](#installation--getting-started)**
- [Why this project is worth a look](#why-this-project-is-worth-a-look)
- [Architecture (ports & adapters)](#architecture-ports--adapters)
- [How DDS concepts map to this code](#how-dds-concepts-map-to-this-code)
- [The two showcase behaviours](#the-two-showcase-behaviours) — with a [live failover screenshot](#ownership-failover-live-over-dds)
- [Observing the traffic](#observing-the-traffic)
- [Testing strategy](#testing-strategy-what-the-junit-suite-demonstrates)
- [Module layout](#module-layout)
- [Scope & honest limitations](#scope--honest-limitations)
- [Continuous integration & static analysis](#continuous-integration--static-analysis)
- [License](#license)

Deeper dive: **[EXPLANATION.md](EXPLANATION.md)** — how and why it all works, from first principles.

---

## Why this project is worth a look

- **Real domain, real standards.** ASTERIX (Eurocontrol CAT048 monoradar plots + CAT062
  SDPS system tracks) decoded with correct field scaling, distributed over OMG DDS — the two
  technologies that genuinely underpin ATM/defence surveillance.
- **DDS done properly.** Not just pub/sub: keyed instances, QoS, and **EXCLUSIVE ownership
  with automatic radar failover** — the feature that actually sells DDS for safety-critical
  redundancy.
- **Testability as an architecture decision.** Ports & adapters put DDS behind an interface,
  so the domain is covered by fast, deterministic JUnit/Mockito tests and the same services
  run in-memory or over Connext unchanged.

---

## Architecture (ports & adapters)

```
  ASTERIX .hex samples
         │  decode (CAT048 / CAT062)
         ▼
 ┌──────────────────┐  RawTracks   ┌──────────────────┐  SystemTracks  ┌──────────────────┐
 │  asterix-replay  │ ──────────▶ │ track-processor  │ ────────────▶ │  track-recorder  │
 │   (publisher)    │  DDS topic   │ ownership+fusion │   DDS topic    │  (CSV archive)   │
 └──────────────────┘              └──────────────────┘                └──────────────────┘
         ▲                                                     brokerless RTPS/UDP
         │  primary radar (strength 30) + backup radar (strength 20) + SDPS
         └──────────────────────────────────────────────────────────────────

  Everything above the transport is pure Java. DDS lives behind TrackWriter/TrackReader
  ports; the RTI Connext implementation is one swappable adapter, the in-memory bus another.
```

| Layer | Package | Depends on DDS? | Tested by |
|-------|---------|-----------------|-----------|
| Domain model | `…tracks.model` | no | `TrackModelTest` |
| ASTERIX decoders/encoder | `…tracks.asterix` | no | `Cat048/Cat062/AsterixFramingTest` |
| Ports | `…tracks.port` | no (interfaces) | — |
| Services (replay/correlate/record) | `…tracks.service` | no | `ReplayService/TrackCorrelator/RecorderServiceTest` |
| In-memory adapter | `…tracks.adapter.inmemory` | no | `InMemoryTrackBusTest`, `PipelineIntegrationTest` |
| **RTI Connext adapter** | `…tracks.adapter.rti` | **yes** | (integration, requires RTI) |

## How DDS concepts map to this code

| DDS concept | Where it appears |
|-------------|------------------|
| Topic / typed channel | `Topics.RAW_TRACKS`, `Topics.SYSTEM_TRACKS`; IDL `TrackSample` |
| Instance **@key** | `TrackId.trackNumber` → `@key long trackNumber` in `idl/Track.idl` |
| DataWriter / DataReader | `TrackWriter` / `TrackReader` ports; `RtiTrackWriter/Reader` |
| Reliability / Durability / History | `deploy/qos/USER_QOS_PROFILES.xml` (RELIABLE + TRANSIENT_LOCAL + KEEP_LAST) |
| **Ownership EXCLUSIVE + strength** | `TrackSource` strengths, `TrackCorrelator` (app-level), QoS profile (DDS-level) |
| Deadline / Liveliness → **failover** | QoS profile; emulated in `TrackCorrelator` deadline logic |
| Dispose / instance lifecycle | `TrackWriter.dispose` → `RtiTrackWriter.dispose` → `NOT_ALIVE_DISPOSED` |

## The two showcase behaviours

Both emerge from the composed pipeline and are asserted by `PipelineIntegrationTest`:

1. **Ownership failover.** Three publishers report the same track: an SDPS system track
   (CAT062, ownership strength 40), a primary radar (CAT048, 30) and a backup radar (20).
   Only the strongest **live** one is delivered downstream; as each falls silent past its
   deadline, ownership hands over to the next. In production DDS enforces this via QoS;
   in-process the correlator reproduces the same rules deterministically.
2. **Callsign fusion.** Radar plots (CAT048) carry no callsign; the SDPS system track
   (CAT062) does. The processor caches it and fuses it onto later radar samples.

Run the demo to watch both happen (see below).

### Ownership failover, live over DDS

![RTI DDS Spy showing ownership of one track handing over from the SDPS system track (CAT062, strength 40) to the primary radar (CAT048, strength 30) and then to the backup radar (strength 20), as each publisher is killed in turn](docs/images/ownership-failover-rtiddsspy.webp)

`rtiddsspy` watching the topic while publishers are killed one at a time. **Nothing is
reconfigured between the handovers** — no subscriber is told anything, no code runs to
"switch source". Connext transfers EXCLUSIVE ownership on its own the moment a writer misses
its `DEADLINE`, and the readers simply start seeing the next-strongest sensor. That is the
feature that makes DDS worth its weight in a redundant, safety-critical system.

Reproduce it:

```bash
scripts/run-native.sh                                          # five services as host processes
"$RTI_CONNEXT_HOME/bin/rtiddsspy" -domainId 42 -printSample    # in another terminal

kill $(cat logs/replay-sdps.pid)       # SDPS feed stops  → primary radar takes over
kill $(cat logs/replay-primary.pid)    # primary stops    → backup takes over
scripts/run-native.sh stop
```

---

## Installation & getting started

The project works in three tiers. **Tier 0 needs nothing but a JDK** — start there; the
interesting logic and every test run with no DDS installed at all.

| Tier | What you get | Additional requirements |
|---|---|---|
| **0 — domain + tests** | 41 unit tests, plus the whole pipeline end-to-end in one JVM | JDK 21, Maven 3.9+ |
| **1 — real DDS, one host** | 5 services as host processes over RTI Connext; GUI tooling can see them | + RTI Connext 7.x (Java bundle) + a licence |
| **2 — containers** | The microservice deployment: 5 brokerless DDS peers | + Docker |

### Platform note

Developed and tested on **Linux**. `mvn verify` is platform-independent, but the `.sh` scripts
assume a POSIX shell (they use `pgrep`/`pkill` and pid files), so on **Windows run them under
WSL2** — Docker Desktop's WSL2 backend covers tier 2. The RTI native-library architecture
defaults to `x64Linux4gcc8.5.0`; override it with `RTI_ARCH` on other platforms.

### Tier 0 — no DDS required

```bash
git clone https://github.com/CQ611/dds-asterix-demo.git
cd dds-asterix-demo

mvn verify          # 41 JUnit/Mockito tests + SpotBugs static analysis
scripts/demo.sh     # full pipeline in one JVM; prints the ownership handovers
```

That is the entire setup. For principles and learning, read
[EXPLANATION.md](EXPLANATION.md).

### Tier 1 — real RTI Connext on one host

1. **Install RTI Connext DDS 7.x** — the **Java host bundle** (it contains
   `lib/java/nddsjava.jar` and `bin/rtiddsgen`). The pip `rti.connext` package is the
   *Python* API and will **not** work.
   ```bash
   export NDDSHOME=/path/to/rti_connext_dds-7.7.0
   ```
2. **Place your licence** at `rti-license/rti_license.dat` (gitignored — it stays on your machine).
3. **Generate the DDS type support** from the IDL:
   ```bash
   (cd dds-adapter-rti && "$NDDSHOME/bin/rtiddsgen" -language Java -d src/main/gen idl/Track.idl)
   ```
4. **Build the adapter.** `NDDSHOME` must be exported — the POM resolves `nddsjava.jar` from it:
   ```bash
   mvn -Prti -pl dds-adapter-rti -am package
   ```
5. **Run it:**
   ```bash
   scripts/run-native.sh          # start the 5 services
   scripts/run-native.sh status
   scripts/run-native.sh stop
   ```

### Tier 2 — the containerised deployment

1. Install Docker, and complete **tier 1 steps 1–4** first. The containers mount your RTI
   install and the adapter jar: RTI is commercial, so it cannot be baked into an image.
2. Point Compose at your install. It reads this file automatically, so nothing needs exporting:
   ```bash
   cp deploy/docker/.env.example deploy/docker/.env
   # then edit: RTI_CONNEXT_HOME=/path/to/rti_connext_dds-7.7.0
   ```
3. ```bash
   scripts/up.sh       # build the image + start the 5 peers
   scripts/spy.sh      # watch the traffic
   docker compose -f deploy/docker/docker-compose.yml down
   ```

### If something doesn't work

| Symptom | Cause |
|---|---|
| `dependency.systemPath must specify an absolute path` | `NDDSHOME` isn't exported (only affects the `-Prti` build) |
| `bus=rti was requested but the RTI adapter is not available` | tier 1 steps 3–4 not done, or the adapter jar isn't on the runtime classpath |
| `required variable RTI_CONNEXT_HOME is missing` | no `deploy/docker/.env` — tier 2 step 2 |
| Spy shows participants but no data | add `-printSample`; it prints event lines only by default |
| A host-side spy or Admin Console sees nothing | it cannot reach the *containers*; use `scripts/run-native.sh` (tier 1) for GUI tooling |

### The in-process demo

`de.lynxdigital.tracks.demo.LocalDemo` wires replay → processor → recorder over the
in-memory bus and prints the recorded system tracks:

```
   t(s)  track   source        strength  callsign  position
    0.0  3001    SDPS_CAT062         40  DLH123    50.0500, 8.9000   ← SDPS owns the instance
    1.0  3001    SDPS_CAT062         40  DLH123    50.0500, 8.9010
    3.0  3001    RADAR_CAT048        30  DLH123    50.0379, 9.6080   ← SDPS quiet → primary radar
    4.0  3001    RADAR_CAT048        30  DLH123    50.0379, 9.6105
    5.0  3001    RADAR_CAT048        30  DLH123    50.0379, 9.6131
    7.0  3001    RADAR_CAT048        20  DLH123    50.0379, 9.6183   ← primary dead → backup
    8.0  3001    RADAR_CAT048        20  DLH123    50.0379, 9.6209
    9.0  3001    RADAR_CAT048        20  DLH123    50.0379, 9.6235
   10.0  3001    RADAR_CAT048        20  DLH123    50.0379, 9.6261
```

Exactly one sensor owns the track at any instant — no duplicate timestamps — and ownership
hands over twice as each owner falls silent past its deadline. The callsign, which only the
CAT062 system track carries, is fused onto the radar plots that lack it.

---

---

## Observing the traffic

Watching the samples on the wire is the quickest way to see the middleware actually working.
There are two paths, because DDS discovery is **network-scoped** — the tool has to sit where
the participants are.

### Containerised stack → spy from inside it

```bash
scripts/up.sh                             # terminal 1: bring up the 5 services
scripts/spy.sh                            # terminal 2: watch everything
scripts/spy.sh -topicRegex SystemTracks   # just the processor's output
scripts/spy.sh -showEntityQos             # debug why something isn't matching
```

```
rtiddsspy is listening for data, press CTRL+C to stop it.
New participant  from 172.19.0.5 : name="asterix-track-participant"
New writer       from 172.19.0.2 : topic="RawTracks"    type="...TrackSample"
New writer       from 172.19.0.5 : topic="SystemTracks" type="...TrackSample"
New data         from 172.19.0.2 : topic="RawTracks"      ← first sample of an instance
Modified instance from 172.19.0.5: topic="SystemTracks"   ← updates to the same keyed track
```

`spy.sh` handles the thing that otherwise produces a silent, confusing result: it runs
**inside** the compose network, because a host-side spy discovers nothing (the containers
discover each other by unicast and the return path to the host is blocked). It needs no QoS
configuration — `rtiddsspy` matches whatever it finds. `-printSample` is what dumps the field
values. See [EXPLANATION.md](EXPLANATION.md#11-observing-the-traffic-and-why-it-is-fiddly).

### GUI tools (RTI Launcher / Admin Console) → run natively

Admin Console runs on your host, **outside** the compose network, and cannot reach the
containerised participants. For GUI work, run the same pipeline as plain host processes:

```bash
scripts/run-native.sh                                   # start all 5 on the host
"$RTI_CONNEXT_HOME/bin/rtilauncher"                     # Admin Console now sees them
scripts/run-native.sh status
scripts/run-native.sh stop
```

A host `rtiddsspy` works the same way once the pipeline is native:

```bash
"$RTI_CONNEXT_HOME/bin/rtiddsspy" -domainId 42 -printSample
```

The native run records to `recordings/system-tracks-native.csv`, and the failover demo is
just as easy — kill the strength-30 publishers and watch ownership move to the backup:

```bash
kill $(cat logs/replay-primary.pid) $(cat logs/replay-sdps.pid)
```

> **Which to use:** `scripts/up.sh` demonstrates the *containerised microservice deployment*;
> `scripts/run-native.sh` is for *looking at the traffic* with host tooling. Same services,
> same DDS, same QoS — only the process boundary differs.

---

## Testing strategy (what the JUnit suite demonstrates)

- **Decoders** — table-driven tests including an *independently hand-computed* CAT048 byte
  vector (not just encode↔decode round-trips), so the field scaling is verified against the
  spec, plus malformed/truncated/unsupported-item error paths.
- **Services with Mockito** — `ReplayService`, `TrackCorrelator`, `RecorderService` are
  tested against **mocked ports** (`verify`, `times`, `ArgumentCaptor`, `InOrder`), so logic
  is validated with no middleware. Ownership, failover-after-deadline, fusion and dispose are
  each pinned by a focused test.
- **Integration** — `PipelineIntegrationTest` runs the whole flow over the in-memory bus on
  real decoded ASTERIX bytes and asserts the end-to-end behaviours.

```
Tests run: 40, Failures: 0, Errors: 0, Skipped: 0
```

## Module layout

```
dds-asterix-tracks/
├── track-domain/            core: model, asterix, ports, services, in-memory bus, demo  (tested)
├── service-asterix-replay/  publisher microservice   (fat-jar)
├── service-track-processor/ correlator microservice  (fat-jar)
├── service-track-recorder/  archive microservice     (fat-jar)
├── dds-adapter-rti/         RTI Connext adapter + Track.idl   (profile: -Prti)
├── deploy/
│   ├── qos/USER_QOS_PROFILES.xml   declarative DDS QoS
│   ├── samples/*.ast.hex           generated ASTERIX feeds
│   └── docker/                     Dockerfile + compose topology (+ .env.example)
├── docs/images/             screenshots used by this README
├── scripts/                 test.sh, demo.sh, up.sh, spy.sh, run-native.sh, gen-samples.sh
├── rti-license/             your rti_license.dat goes here (gitignored)
├── .github/workflows/ci.yml build + test on every push (needs no RTI — see below)
├── spotbugs-exclude.xml     static-analysis exclusions, each with a justification
├── EXPLANATION.md           how and why it all works, from first principles
├── LICENSE                  MIT
└── README.md
```

## Scope & honest limitations

- The ASTERIX decoders implement a **fixed-item subset** of CAT048/CAT062 (the items a plot
  or system track normally carries) — enough to be realistic and correct, not a full UAP.
  Unsupported items raise a clear error rather than mis-parsing.
- Polar→geodetic projection for CAT048 is an equirectangular approximation around the sensor
  (fine for radar-coverage ranges, not a geodesic).
- The RTI adapter compiles against rtiddsgen-generated types and a licensed Connext; it is
  not exercised by the offline test suite.

## Continuous integration & static analysis

`.github/workflows/ci.yml` builds, tests, analyses and packages on every push — with **no
secrets and no DDS install**. That is a direct consequence of the architecture rather than a
lucky break: the domain and services depend only on the `TrackWriter`/`TrackReader` ports, and
the RTI Connext adapter is isolated in the opt-in `rti` Maven profile, so a stock runner can
run the whole suite. The `dds-adapter-rti` module is verified locally instead
(`mvn -Prti -pl dds-adapter-rti -am package`), since it needs a licensed Connext install.

**SpotBugs** runs as part of `mvn verify` (effort `Max`, threshold `Medium`) and **fails the
build on any finding** — so CI enforces it too, with no extra step. SpotBugs rather than
Checkstyle because it finds real defects (null dereferences, resource leaks, ignored returns)
instead of formatting opinions. The few exclusions live in
[`spotbugs-exclude.xml`](spotbugs-exclude.xml) and each states *why*; notably
`EI_EXPOSE_REP2` is switched off **only** for the service package, where it is a false positive
for constructor injection — it stays on everywhere else, and it is exactly why
`AsterixRecord` defensively copies its `byte[]`.

```bash
mvn verify                    # tests + SpotBugs
mvn spotbugs:gui -pl track-domain   # browse findings interactively
```

## Possible next steps

Content-filtered topics (e.g. by FL band), a DDS-based live map subscriber, CAT021 (ADS-B)
decoding, and wiring `rtiddsspy`/Admin Console screenshots into this README.

## License

[MIT](LICENSE) © 2026 Lynx Digital.

This license covers the source in **this repository** only. Note that:

- **RTI Connext DDS is commercial software** under RTI's own terms — it is not included or
  redistributed here. You need your own install and license to build the `rti` profile or run
  the distributed setup.
- **`rtiddsgen`-generated type support is not distributed** (`dds-adapter-rti/src/main/gen/`
  is gitignored). It derives from RTI's code-generator templates and must be generated against
  your own install from [`dds-adapter-rti/idl/Track.idl`](dds-adapter-rti/idl/Track.idl).
- The ASTERIX decoders are an independent implementation of the public Eurocontrol
  specifications, and all bundled sample data is **synthetic** — generated by `AsterixEncoder`
  in this repository, not captured from any live surveillance feed.
