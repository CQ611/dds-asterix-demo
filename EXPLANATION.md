# EXPLANATION — How and why this project works

This document teaches the *ideas* behind the code. It assumes you can read Java and have
a basic understanding of "ASTERIX", "DDS", and "microservice". This explanation goes through
every concept while pointing out relevant code sections for each.

Read it top to bottom once; then keep it open beside the source.

## Table of contents

1. [The 60-second overview](#1-the-60-second-overview)
2. [The problem domain: air-traffic surveillance & ASTERIX](#2-the-problem-domain-air-traffic-surveillance--asterix)
3. [Decoding ASTERIX bytes (the `asterix` package)](#3-decoding-asterix-bytes-the-asterix-package)
4. [DDS: what it is and why it isn't a message broker](#4-dds-what-it-is-and-why-it-isnt-a-message-broker)
5. [The DDS concepts, each mapped to code](#5-the-dds-concepts-each-mapped-to-code)
6. [Microservices & the ports-and-adapters architecture](#6-microservices--the-ports-and-adapters-architecture)
7. [The end-to-end data flow](#7-the-end-to-end-data-flow)
8. [The two showcase behaviours in depth](#8-the-two-showcase-behaviours-in-depth)
9. [Why the tests look the way they do](#9-why-the-tests-look-the-way-they-do)
10. [Running it: in-process, then distributed](#10-running-it-in-process-then-distributed)
11. [Observing the traffic (and why it is fiddly)](#11-observing-the-traffic-and-why-it-is-fiddly)
12. [Glossary](#12-glossary)

---

## 1. The 60-second overview

A radar sees an aircraft and emits a **surveillance message** in a standard binary format
called **ASTERIX**. In a real Air Traffic Management (ATM) system, many such messages flow
continuously from many sensors to many consumers (controller displays, recorders, safety
nets, flow management…). The middleware that moves that data around — reliably, with
sub-second latency, with no single point of failure — is very often **DDS**.

This project is a small, honest model of exactly that:

```
 ASTERIX bytes ──decode──▶ Track objects ──publish──▶ [ DDS ] ──▶ subscribers do work
```

It is split into independent **microservices** (a replay/publisher, a processor, a recorder)
that talk *only* through DDS, plus a pure-Java core that is unit-tested without any
middleware at all. The rest of this document explains each of those words.

---

## 2. The problem domain: air-traffic surveillance & ASTERIX

### 2.1 The surveillance chain

Picture the chain that puts an aircraft blip on a controller's screen:

```
 aircraft ─▶ radar/sensor ─▶ (ASTERIX CAT048) ─▶ SDPS ─▶ (ASTERIX CAT062) ─▶ displays, recorders, tools
                              "here's a raw plot"        "here's a fused system track"
```

- A **radar** (or other sensor) produces **plots / target reports**: "at this instant, at
  this range and bearing from me, there is a return at this altitude." That is **ASTERIX
  Category 048 (CAT048)**.
- An **SDPS** (Surveillance Data Processing System) takes plots from *many* radars, correlates
  them, smooths them, and produces one clean **system track** per aircraft with a stable
  track number and a geographic position. That is **ASTERIX Category 062 (CAT062)**.

Understanding this split is the key to the whole project, because the two categories carry
*different information in different coordinate systems*, and our two decoders reflect that:

| | CAT048 (radar plot) | CAT062 (system track) |
|---|---|---|
| Produced by | one radar | the SDPS (fused) |
| Position | **polar** (range ρ, azimuth θ) *relative to the sensor* | **geodetic** lat/lon (WGS-84) |
| Velocity | polar (ground speed + heading) | Cartesian (Vx east, Vy north) |
| Callsign | usually **absent** | usually **present** |
| Trust | lower | higher |

That last row — trust — is why later we give CAT062 and a "primary" radar a higher
**ownership strength** than a backup radar. Hold that thought.

### 2.2 What "ASTERIX" actually is

ASTERIX = *All Purpose STructured Eurocontrol suRveillance Information eXchange*. It is a
**binary wire format** defined by Eurocontrol. It is deliberately compact (radars emit a lot
of messages) and self-describing at the field level. The structure has three layers:

```
 Data block:   [ CAT (1 byte) ][ LEN (2 bytes) ][ record ][ record ]...
 Record:       [ FSPEC ][ item ][ item ][ item ]...        (items appear in a fixed order)
 FSPEC:        a bitmask saying WHICH items are present in this record
```

- **CAT** is the category number (48, 62, …).
- **LEN** is the total block length in bytes (so a reader knows where the block ends).
- **FSPEC** (Field Specification) is the clever part. Rather than tag every field, ASTERIX
  fixes a canonical *order* of possible fields — the **UAP** (User Application Profile) — and
  each field has a **FRN** (Field Reference Number: 1, 2, 3…). The FSPEC is a run of bytes
  where each bit says "FRN present / absent". The lowest bit of each FSPEC byte (the **FX**
  bit) means "another FSPEC byte follows." So the FSPEC is a compact presence bitmap, and the
  items that follow appear **in FRN order, only the present ones**.

A decoder therefore has to: read the FSPEC, then walk the items *in order*, consuming exactly
the right number of bytes for each present item and skipping the absent ones. Get one item's
length wrong and everything after it is garbage — which is why the decoders are careful and
throw loudly rather than guess.

### 2.3 Scaling: integers on the wire, physical units in code

ASTERIX never sends floating-point. Every physical quantity is an integer times a fixed
**LSB** (least-significant-bit value). Examples you will meet in the code:

| Field | Raw | LSB | Meaning |
|-------|-----|-----|---------|
| Time of Day | 24-bit | 1/128 s | seconds since midnight |
| CAT048 range ρ | 16-bit | 1/256 NM | distance from radar |
| CAT048 azimuth θ | 16-bit | 360/2¹⁶ ° | bearing from north |
| CAT048 ground speed | 16-bit | 2⁻¹⁴ NM/s | speed |
| CAT062 lat/lon | 32-bit signed | 180/2²⁵ ° | WGS-84 position |
| CAT062 velocity | 16-bit signed | 0.25 m/s | Vx / Vy |

"Decoding" is largely: read the integer, multiply by the LSB, convert units. You will see
these exact constants named at the top of each decoder.

---

## 3. Decoding ASTERIX bytes (the `asterix` package)

All of this lives in
`track-domain/src/main/java/de/lynxdigital/tracks/asterix/`. It has **no dependencies** —
it's plain Java turning bytes into meaning, which is why it's the most heavily tested part.

### 3.1 Reading bytes safely — `ByteCursor.java`

ASTERIX is big-endian and unsigned; Java's `byte` is signed. `ByteCursor` is a tiny
forward-only cursor that hides that: `u8()`, `u16()`, `u24()`, `u32()` (unsigned reads),
`s16()`/`s32()` (signed), and `skipFxExtended()` for variable FX-terminated items. Crucially,
every read checks bounds and throws `AsterixDecodeException` on a short buffer — so a
truncated message fails cleanly instead of returning nonsense.

> 📄 `asterix/ByteCursor.java` — note `require(n)` throwing "unexpected end of record".

### 3.2 Parsing the presence bitmap — `Fspec.java`

`Fspec.readFrom(cursor)` implements exactly the FSPEC rule from §2.2: for each byte, the seven
high bits map to the next seven FRNs, and the low **FX** bit says whether to keep going. It
returns something you can ask `fspec.has(frn)`.

> 📄 `asterix/Fspec.java` — the loop `(octet & (0x80 >> bit))` walks the seven data bits;
> `(octet & 0x01)` is the FX continuation bit.

### 3.3 Turning items into a `Track` — `Cat048Decoder.java` / `Cat062Decoder.java`

Both implement the `AsterixDecoder` interface (`Track decode(AsterixRecord)`). The shape of
`Cat048Decoder.decode()` is the ASTERIX decoding pattern in miniature:

```java
Fspec fspec = Fspec.readFrom(c);
...
if (fspec.has(FRN_TIME_OF_DAY))    timeOfDay = c.u24() * TOD_LSB_SEC;   // 1/128 s
if (fspec.has(FRN_MEAS_POS_POLAR)) { rhoNm = c.u16()*RHO_LSB_NM; thetaDeg = c.u16()*THETA_LSB_DEG; }
if (fspec.has(FRN_FLIGHT_LEVEL))   flightLevel = decodeFlightLevel(c.u16());
...
```

Every `if` is checked **in FRN order**, and each consumes exactly its bytes. Two details worth
studying because they're where "domain knowledge" actually lives:

- **Polar → geodetic projection** (`projectToWgs84`). CAT048 gives you range/bearing *from
  the radar*. To place the aircraft on a map you need the radar's own location (that's what
  `RadarSite` carries) plus trigonometry: north/east offsets in nautical miles converted to
  degrees of latitude/longitude. It's an equirectangular approximation — fine over radar
  range, not a geodesic — and the code says so honestly.
- **6-bit callsign packing** (`decodeAircraftId`). Aircraft identification is eight characters
  packed six bits each into six bytes, using a reduced IA-5 alphabet. `decodeAircraftId`
  unpacks the 48 bits and maps each 6-bit code back to a character.

`Cat062Decoder` is simpler because a system track already carries WGS-84 lat/lon
(LSB 180/2²⁵ °) and a Cartesian velocity that we convert to ground-speed/heading with
`atan2`. It also *rejects* any item it doesn't support rather than mis-parsing
(`rejectUnsupported`) — an honest decoder that fails safe.

> 📄 `asterix/Cat048Decoder.java`, `asterix/Cat062Decoder.java`, `asterix/RadarSite.java`

### 3.4 Framing and the encoder — `AsterixSampleReader.java`, `AsterixEncoder.java`

- `AsterixSampleReader.parseBlocks()` walks a byte stream splitting it into records using the
  `CAT/LEN` framing; `readHex()` reads the human-friendly hex sample files under
  `deploy/samples/`.
- `AsterixEncoder` does the reverse (`Track`-ish fields → ASTERIX bytes). Why ship an encoder?
  Two reasons: it *generates* the sample files (`SampleFileWriter`), and it lets tests do an
  **encode → decode round-trip** to prove the two are consistent. (The decoder tests *also*
  check a hand-computed byte vector, so a shared bug in encoder+decoder can't hide — see §9.)

> 📄 `asterix/AsterixSampleReader.java`, `asterix/AsterixEncoder.java`,
> `asterix/DecoderRegistry.java` (routes a record to the decoder for its category).

---

## 4. DDS: what it is and why it isn't a message broker

### 4.1 The one-sentence definition

**DDS (Data Distribution Service)** is an OMG standard for a **brokerless, strongly-typed,
QoS-controlled publish/subscribe "global data space."** Let's unpack that by contrast, because
if you know Kafka/RabbitMQ/MQTT, DDS is *not* that.

### 4.2 Broker vs brokerless

```
   MESSAGE BROKER (Kafka/Rabbit/MQTT)          DDS (brokerless)
   publisher ─▶ [ BROKER ] ─▶ subscriber       publisher ─────────▶ subscriber
                    ▲                            (peers find each other and talk directly)
              single service everything
              flows through
```

- A broker is a **central server**. Every message hops through it. It's a single point of
  failure, an extra network hop of latency, and a thing you must deploy, scale and secure.
- DDS has **no broker**. Participants discover each other automatically over the network
  (using a wire protocol called **RTPS**, usually via UDP multicast) and then send data
  **peer-to-peer**. There is no server to run. This matters enormously in safety-critical /
  real-time systems (air traffic, defence, robotics, energy): no central bottleneck, lower
  latency, and the system degrades gracefully when a node dies.

You can *see* the brokerless nature in this project: nowhere do we configure "connect to
server X." Services only ever name a **domain** and a **topic** and trust discovery to wire
them up. In `deploy/docker/docker-compose.yml` there is no broker service — just peers.

### 4.3 The "global data space" mental model

Instead of thinking "I send a message to a queue," think: **there is a shared, typed table in
the sky called a Topic. Writers keep updating rows in it; readers keep seeing the latest
rows.** DDS is data-centric, not message-centric — it cares about the *current value of each
keyed thing*, not just an opaque stream of bytes. That's why "the latest position of track
3001" is a first-class idea (an *instance*), and why a late-joining reader can be handed the
last known value automatically. More on that next.

---

## 5. The DDS concepts, each mapped to code

This is the heart of the learning. Each concept below is defined, motivated, and pinned to the
file that shows it.

### 5.1 Domain — an isolated data space

A **domain** is a numbered universe (here, domain 42). Participants only talk to others on the
*same* domain id. It's how you keep, say, a test system and a live system from hearing each
other on one network.

> 📄 `config/AppConfig.java` (`domainId`), passed into `RtiTrackBus(int domainId)` and used in
> `create_participant_with_profile(domainId, …)`.

### 5.2 Topic + Type — a named, typed channel

A **Topic** is a named channel (`"RawTracks"`, `"SystemTracks"`) carrying exactly one **Type**.
Writers and readers rendezvous when their *topic name AND type AND QoS* are compatible. No
broker, no config file listing endpoints — just matching names and types.

- Topic names: `Topics.java` (`RAW_TRACKS`, `SYSTEM_TRACKS`).
- The type is defined **twice, deliberately**:
  - the domain version, `model/Track.java` (a plain immutable Java record), and
  - the DDS wire version, `dds-adapter-rti/idl/Track.idl` (`struct TrackSample`).

Why two? Because the domain must not depend on DDS (see §6). `TrackMapper` converts between
them. The IDL is compiled by **rtiddsgen** into Java "type support" classes that know how to
serialise `TrackSample` efficiently on the wire.

> 📄 `Topics.java`, `model/Track.java`, `dds-adapter-rti/idl/Track.idl`,
> `adapter/rti/TrackMapper.java`.

### 5.3 DataWriter / DataReader — the endpoints

You publish through a **DataWriter&lt;T&gt;** and receive through a **DataReader&lt;T&gt;**. In
this project those are hidden behind two tiny interfaces so the rest of the code never sees
DDS:

```java
interface TrackWriter { void write(Track t); void dispose(TrackId id); }
interface TrackReader { Subscription subscribe(TrackListener l); }
```

> 📄 `port/TrackWriter.java`, `port/TrackReader.java`, `port/TrackListener.java`.
> Real implementations: `adapter/rti/RtiTrackWriter.java` (wraps a `TrackSampleDataWriter`,
> calls `writer.write(...)`) and `adapter/rti/RtiTrackReader.java` (an
> `on_data_available` listener that `take()`s samples and calls your `TrackListener`).

### 5.4 Keys & Instances — the "rows in the table"

This is the concept that separates DDS from a dumb pub/sub. A field of the type can be marked
as the **key** (`@key`). DDS then tracks one **instance** — one lifecycle — per distinct key
value. All updates for track 3001 are the *same instance* being revised; DDS knows when an
instance is **new**, **alive**, or **disposed**.

```idl
struct TrackSample {
    @key long trackNumber;   // ← the instance key
    ...
};
```

In the domain this key is `TrackId.trackNumber` (`model/TrackId.java`). Practical consequences
you rely on later:
- QoS like "keep the last 20 samples" and "must update every second" apply **per instance**
  (per aircraft), not globally.
- `dispose()` means "this aircraft is gone" — `TrackWriter.dispose` → `RtiTrackWriter.dispose`
  → the instance goes to `NOT_ALIVE_DISPOSED`, and readers get an `onDisposed` callback.
  Note both take only a **`TrackId`**: DDS delivers a dispose with `valid_data == false`,
  where only the key is meaningful, so `RtiTrackReader` recovers it via `get_key_value()`
  rather than reading fields off a sample that was never populated.

> 📄 `idl/Track.idl` (`@key`), `model/TrackId.java`, `port/TrackListener.onDisposed`.

### 5.5 QoS — the dials that make DDS fit real systems

**Quality of Service** is a set of ~20 policies you configure per writer/reader. DDS matches a
writer to a reader only if their QoS is compatible (a "request/offered" contract). We set ours
**declaratively** in an XML file, not in code — that's idiomatic Connext and means an operator
can retune without recompiling.

> 📄 `deploy/qos/USER_QOS_PROFILES.xml` — read this alongside the list below.

The policies this project uses and *why*:

| QoS policy | Setting | Why it matters here |
|-----------|---------|---------------------|
| **RELIABILITY** | `RELIABLE` | don't silently drop track updates between peers |
| **DURABILITY** | `TRANSIENT_LOCAL` | a display that starts late still gets the last known position of every track (the "table in the sky" is pre-filled) |
| **HISTORY** | `KEEP_LAST 20` | bounded memory: keep the last 20 samples *per instance* |
| **DEADLINE** | 1 s | contract: "every track instance will refresh at least this often." A missed deadline is an *event* you can act on |
| **LIVELINESS** | 1.5 s lease | how DDS decides a writer has gone silent / died |
| **OWNERSHIP** | `EXCLUSIVE` | with several writers on one instance, deliver only the strongest one |
| **OWNERSHIP_STRENGTH** | per writer | which writer is "strongest" (set from `RADAR_STRENGTH`) |

The last three together *are* the radar-failover feature — see §8.1.

### 5.6 Discovery — how peers find each other with no broker

When a participant starts, it announces itself and its writers/readers via RTPS. Others hear
it and, where topic+type+QoS match, form connections — automatically. Normally this uses UDP
**multicast**. Two real-world wrinkles you already hit in this repo:

- Docker's default bridge network doesn't pass multicast reliably, so
  `docker-compose.yml` sets `NDDS_DISCOVERY_PEERS` to the list of service names — telling DDS
  to discover via **unicast** to those hosts instead. (Documented right next to the setting.)
- Put the participants on one shared L2 segment instead — bare processes on a host, or
  containers/VMs bridged onto the same network — and multicast discovery works with no peers
  list at all. That is why `scripts/run-native.sh` needs no discovery configuration while the
  containerised stack does.

---

## 6. Microservices & the ports-and-adapters architecture

### 6.1 What "microservice" buys us here

A **microservice** architecture splits a system into small, independently deployable processes
that each do one job and communicate over the network. The three services here are:

| Service | Role in DDS terms | Module |
|---------|-------------------|--------|
| `asterix-replay` | **publisher** — decodes ASTERIX, writes `RawTracks` | `service-asterix-replay/` |
| `track-processor` | **subscriber + publisher** — reads `RawTracks`, writes `SystemTracks` | `service-track-processor/` |
| `track-recorder` | **subscriber** — reads `SystemTracks`, writes CSV | `service-track-recorder/` |

Why split them at all? Because it mirrors reality (radars, processors and recorders are
separate boxes), and because DDS makes the seams *free*: a new consumer just joins the domain
and subscribes — you don't touch the publishers. Add a live-map service tomorrow and nothing
upstream changes. That decoupling is the microservice payoff, and DDS is what delivers it.

Each service is deliberately a **thin `main`**: build config, pick a bus, wire a domain object
to it, block. All the real logic lives in the shared core.

> 📄 `service-asterix-replay/src/main/java/.../replay/ReplayMain.java`,
> `service-track-processor/.../processor/ProcessorMain.java`,
> `service-track-recorder/.../recorder/RecorderMain.java`.

### 6.2 Ports & adapters (a.k.a. hexagonal architecture)

Here is the single most important design decision in the project, and the one most worth
learning:

> **The core logic depends on interfaces (ports), never on DDS. DDS is one interchangeable
> implementation (an adapter) plugged in at the edge.**

```
        ┌───────────────────── track-domain — pure Java, no DDS ─────────────────────┐
        │                                                                            │
        │   ASTERIX decoders     Track model     ReplayService / TrackCorrelator     │
        │                                        RecorderService                     │
        │                              │ depend only on                              │
        │                              ▼                                             │
        │     PORTS:  TrackWriter · TrackReader · TrackBus                           │
        └────────────────────┬───────────────────────┬───────────────────────────────┘
                             │ implements            │ implements
                ┌────────────┴─────────────┐   ┌─────┴────────────────────────┐
                │  InMemoryTrackBus        │   │  RtiTrackBus (Connext)       │
                │  tests + local demo      │   │  adapter/rti, -Prti only     │
                └──────────────────────────┘   └──────────────────────────────┘
```

The ports are the four interfaces in `port/`. The core services (`service/` package) are
written against those interfaces and have *no idea* whether the bytes go over DDS, over an
in-memory queue, or into a mock.

Why go to this trouble? Three concrete payoffs:

1. **Testability.** You can hand a service a *mocked* `TrackWriter` and assert on it with
   Mockito — no broker, no network, no flakiness. That's how 33 tests run in ~0.5 s (§9).
2. **A runnable demo with zero setup.** `InMemoryTrackBus` is a real port implementation that
   just calls listeners directly, so the whole pipeline runs in one JVM (`LocalDemo`) before
   you ever touch RTI.
3. **Swappable middleware.** The RTI adapter is isolated in its own module behind a Maven
   profile. The domain doesn't even *compile-time depend* on RTI. `BusFactory` loads the RTI
   bus **reflectively** at runtime, so the service jars build fine with no RTI installed:

   ```java
   // config/BusFactory.java
   if ("rti".equalsIgnoreCase(config.busKind()))
       return newRtiBus(...);      // Class.forName("…RtiTrackBus") — only needed if bus=rti
   return new InMemoryTrackBus();  // default
   ```

> 📄 `port/*.java`, `adapter/inmemory/InMemoryTrackBus.java`,
> `adapter/rti/RtiTrackBus.java`, `config/BusFactory.java`, `config/AppConfig.java`.

### 6.3 The `TrackBus` — a Topic factory

`TrackBus` is the small abstraction tying it together: `writerFor(topic)` and
`readerFor(topic)`. `InMemoryTrackBus` implements it with a map of listeners (synchronous
dispatch — deterministic for tests). `RtiTrackBus` implements it with a real DDS
`DomainParticipant`, `Publisher`, `Subscriber`, and per-topic `Topic` objects, wiring QoS from
the XML profiles by name.

> 📄 `port/TrackBus.java`, `adapter/inmemory/InMemoryTrackBus.java`, `adapter/rti/RtiTrackBus.java`.

---

## 7. The end-to-end data flow

Follow one aircraft update through the whole system.

```
 1. deploy/samples/radar-primary.ast.hex          (bytes on disk)
      │  AsterixSampleReader.readHexFile()
 2. AsterixRecord (CAT048, raw bytes)
      │  DecoderRegistry → Cat048Decoder.decode()
 3. Track { id=3001, callsign="", pos=…, source=RADAR_CAT048, strength=30 }
      │  ReplayService.replay() → TrackWriter.write()        [service: asterix-replay]
 4. published on Topic "RawTracks"  ───────────────── DDS ─────────────────▶
      │  RtiTrackReader → TrackListener.onTrack()            [service: track-processor]
 5. TrackCorrelator.onTrack():  ownership check + callsign fusion
      │  TrackWriter.write()
 6. published on Topic "SystemTracks" ───────────── DDS ─────────────────▶
      │  RtiTrackReader → RecorderService.onTrack()          [service: track-recorder]
 7. TrackArchive.store()  →  recordings/system-tracks.csv
```

Steps 3–5 and 5–7 cross a **process/network boundary via DDS**. Everything *inside* a box is
plain Java. The `ReplayPacer` in step 3 reproduces the original inter-sample timing (real time,
or instant in tests) so the replay behaves like a live feed.

> 📄 `service/ReplayService.java`, `service/ReplayPacer.java`, `service/TrackCorrelator.java`,
> `service/RecorderService.java`, `adapter/archive/CsvTrackArchive.java`.

The single-JVM version of this exact flow is `demo/LocalDemo.java` — same services, same
ports, but wired over `InMemoryTrackBus` so you can run it with no DDS. Reading `LocalDemo`
is the fastest way to see the whole assembly in ~30 lines.

---

## 8. The two showcase behaviours in depth

These are the "wow" features and the best interview talking points, because each shows a
*non-obvious* strength of DDS and of clean design.

### 8.1 Redundant-radar ownership failover

**The real-world problem:** ATM systems have overlapping radar coverage for redundancy. Two
radars see the same aircraft. You want downstream consumers to follow the *better* radar, and
if it fails, to switch to the backup **automatically and instantly** — without every consumer
implementing failover logic.

**How DDS solves it:** `OWNERSHIP = EXCLUSIVE` + `OWNERSHIP_STRENGTH`. Several writers publish
the *same instance* (same key, track 3001). DDS delivers to readers only the sample from the
**highest-strength** writer. If that writer stops meeting its `DEADLINE`/`LIVELINESS`, DDS
declares it not-alive and **transfers ownership** to the next-strongest writer — with zero
code in the consumers.

You verified this live: with `replay-primary` (strength 30) and `replay-sdps` (30) publishing,
the recorder logged `strength 30`. Stop them, and within the liveliness lease the recorder's
CSV switched to `RADAR_CAT048 strength 20` — the backup radar took over. That was **DDS QoS
doing failover**, configured entirely in `USER_QOS_PROFILES.xml` (the `TrackWriter`/`TrackReader`
profiles) with strengths set per container via `RADAR_STRENGTH` in `docker-compose.yml`.

**How the in-memory path models the same thing** (so it's testable without DDS): the
`TrackCorrelator` reproduces exclusive ownership in application code. Per key it remembers
*which sensor* owns the instance, its strength, and when it was last heard:

```java
// service/TrackCorrelator.java (accept logic)
boolean win =
        current == null                                          // nobody owns it yet
        || current.sourceId().equals(incoming.sourceId())        // the owner refreshing
        || incoming.sourceStrength() > current.strength()        // strictly stronger preempts
        || (now - current.lastSeenNanos()) > ownerDeadlineNanos; // owner went silent → failover
```

Two details here are what make it match Connext rather than merely resemble it:

- **`>` not `>=`.** Ownership is *sticky*: a rival of **equal** strength never displaces the
  incumbent. With `>=` the SDPS and the primary radar (both strength 30) would trade the
  instance back and forth on every sample — a bug the demo output made obvious once two
  sensors legitimately tied. Real DDS only transfers on a strictly stronger writer, or when
  the owner's deadline/liveliness lapses.
- **Ownership is per *sensor*, not per strength.** The owner is identified by `SourceId` —
  the ASTERIX SAC/SIC — which stands in for the DataWriter handle Connext tracks internally.

**Time is injected** (`LongSupplier` of nanos), not taken from the samples. Time-of-day is
unusable as a clock: it restarts every time a replay loops and wraps at midnight, so elapsed
times would go negative and silently disable failover. Production passes `System::nanoTime`;
tests pass a fake clock and stay deterministic without sleeping;
`LocalDemo`/`PipelineIntegrationTest` pass a *simulated* clock advanced to each sample's
time-of-day, because they replay a 10-second scenario instantaneously.
`TrackCorrelatorTest` pins all of it down — including
`equalStrengthRivalDoesNotStealOwnership` and `failoverUsesWallClockNotTimeOfDay`.

> 📄 `service/TrackCorrelator.java`, `model/TrackSource.java` (default strengths),
> `deploy/qos/USER_QOS_PROFILES.xml` (`EXCLUSIVE_OWNERSHIP_QOS`, `ownership_strength`,
> `deadline`, `liveliness`).

The teaching point: **the same behaviour is enforced two ways** — by DDS QoS in production, and
by a few lines of testable Java in-process. That parallel is the whole architecture in a
nutshell.

### 8.2 Callsign fusion

**The problem:** radar plots (CAT048) usually have *no callsign*; the SDPS system track
(CAT062) does. A raw radar blip is less useful to a controller if it's unlabelled.

**The solution:** the processor caches the last known callsign per track and stamps it onto
later samples that lack one — a tiny taste of **data fusion** (combining sources into a better
single picture).

```java
// service/TrackCorrelator.fuse()
if (incoming.callsign() present)  cache it; return incoming;
else                              return incoming.withCallsign(cachedCallsign);
```

Because `Track` is an **immutable record**, "adding" a callsign returns a *new* `Track`
(`withCallsign`) rather than mutating shared state — safer and trivially testable. You saw the
effect in the CSV: backup-radar rows (which had blank callsigns on the wire) came out labelled
`DLH123`. `TrackCorrelatorTest#fusesCallsignFromEarlierSample` proves it.

> 📄 `service/TrackCorrelator.java` (`fuse`), `model/Track.java` (`withCallsign`, immutability).

---

## 9. Why the tests look the way they do

Testing is a first-class feature of this project, not an afterthought — the architecture
exists partly *to make testing easy*. There are 40 tests under
`track-domain/src/test/java/`, and they fall into three deliberate styles.

**1. Table-driven decoder tests — is the byte-level logic correct?**
`Cat048DecoderTest` and `Cat062DecoderTest` do two independent things:
- an **encode→decode round-trip** (encode known values, decode, assert you get them back), and
- a **hand-computed byte vector**: a literal hex record with field values worked out by hand
  in the comments, decoded, and checked. This second one is important — a round-trip alone
  could hide a bug shared by encoder and decoder, but a hand-computed vector cannot.
They also assert the *error paths*: wrong category, unsupported item, truncated buffer.

> 📄 `asterix/Cat048DecoderTest.java` (see `decodesKnownRecord`), `asterix/Cat062DecoderTest.java`,
> `asterix/AsterixFramingTest.java`.

**2. Mockito service tests — is the logic correct, independent of middleware?**
This is where ports pay off. Each service is handed a **mock** `TrackWriter`/`TrackArchive`
and driven directly:

```java
// ReplayServiceTest
verify(writer, times(3)).write(trackCaptor.capture());     // it published exactly 3
assertThat(trackCaptor.getAllValues())...containsExactly(0.0, 1.0, 2.0);   // in order
```

`TrackCorrelatorTest` uses the same technique to prove ownership, failover, fusion and dispose
each behave — with `ArgumentCaptor` to inspect *what* was republished, and `InOrder` for
sequencing. No DDS, no network, milliseconds to run.

> 📄 `service/ReplayServiceTest.java`, `service/TrackCorrelatorTest.java`,
> `service/RecorderServiceTest.java`, `adapter/inmemory/InMemoryTrackBusTest.java`.

**3. One integration test — do the pieces compose?**
`PipelineIntegrationTest` wires the real services over `InMemoryTrackBus` with real
ASTERIX-decoded data and asserts the *emergent* behaviours (failover happened, callsigns
fused, one keyed instance). It's the in-JVM twin of the Docker run you did by hand.

> 📄 `demo/PipelineIntegrationTest.java`.

Nothing here needs RTI, which is the point: correctness is proven offline; the RTI adapter is
validated separately by *compiling against* Connext (`mvn -Prti`) and the live Docker run.

---

## 10. Running it: in-process, then distributed

Three levels of fidelity, cheapest first. Full commands live in `README.md`; the concepts:

1. **In-process demo (no DDS).** `scripts/demo.sh` runs `LocalDemo`: all three services in one
   JVM over `InMemoryTrackBus`. Proves the logic; instant; zero setup. Start here.
2. **The test suite (no DDS).** `scripts/test.sh` → the 40 tests above.
3. **Distributed over real DDS.** `scripts/up.sh` builds the image and brings up five
   containers (two radars, an SDPS, processor, recorder) as brokerless DDS peers, using your
   RTI Connext install. Stop `replay-primary`/`replay-sdps` to watch failover in
   `recordings/system-tracks.csv`. `scripts/run-native.sh` runs the same five services as host
   processes instead — which is what host-side tooling (Admin Console) can actually see (§11).

The journey from level 1 to level 3 is exactly the architecture story: the *same* domain code
runs in all three; only the adapter behind the ports changes.

---

## 11. Observing the traffic (and why it is fiddly)

DDS has no broker, which means there is no central place to "look at the queue". Instead you
observe it by **joining the data space yourself** with a tool that is just another
participant. RTI ships two: `rtiddsspy` (CLI) and Admin Console (GUI). Getting them to see
your data teaches you two real DDS lessons the hard way.

### 11.1 Lesson one: a spy is a participant, not a packet sniffer

`rtiddsspy` doesn't sniff the wire — it joins the domain and creates a `DataReader` like any
other application. So it needs the same two things your services need: the right **domain**,
and a network path to the other participants (§11.2). Give it those and it needs no QoS
configuration at all:

```bash
rtiddsspy -domainId 42 -printSample        # -printSample dumps the field values
```

It matches our writers even though they are `EXCLUSIVE` ownership: a monitoring tool is built
to observe whatever it finds, and both a default spy and one explicitly configured with
`SHARED` ownership receive our samples. Worth stating plainly, because the *general* rule for
your own readers is different and much stricter — see below.

**The trap this does illustrate, for your own code.** QoS is a request/offered contract
(§5.5). If a reader's QoS is incompatible with a writer's, DDS does not throw, warn, or retry —
the two simply never match, and your reader sits there silently forever while discovery looks
perfectly healthy. **Discovery succeeding while data never flows is the classic DDS
symptom of a QoS mismatch, not a network fault.** That silence is exactly why
`RtiTrackReader`/`RtiTrackWriter` install `on_requested_incompatible_qos` /
`on_offered_incompatible_qos` listeners (§8) — so the failure announces itself instead of
looking like "nothing is publishing".

Two tools for that: `-showEntityQos` prints the QoS of each entity as it is discovered, and
the incompatible-QoS listeners print the offending policy id. Reach for both when a reader
stays quiet.

### 11.2 Lesson two: discovery is network-scoped

A participant only discovers peers it can actually exchange RTPS packets with. Our
containerised stack discovers by **unicast** (`NDDS_DISCOVERY_PEERS` = compose service names)
because Docker's bridge doesn't reliably carry the multicast RTPS normally uses.

A spy on your **host** is therefore outside that world, and empirically sees *nothing* — not
even with explicit `-peer` pointing at each container IP, because the container→host return
path is blocked too (firewalld on the bridge). So there are two honest options:

| You want… | Do this | Why |
|---|---|---|
| CLI spy on the containerised stack | `scripts/spy.sh` → runs `rtiddsspy` **inside** a container via `docker compose exec` | it lands on the compose network and inherits `NDDS_DISCOVERY_PEERS` + the license |
| **GUI** (RTI Launcher / Admin Console) | `scripts/run-native.sh` → run the 5 services as **host processes**, then launch the GUI | host tools and host participants share a network namespace; discovery is trivial |

`scripts/run-native.sh` is worth reading: it's the same jars, same QoS file, same domain — it
just starts each service as a JVM on the host with `-Dbus=rti` instead of in a container.
That it works *unchanged* is the ports-and-adapters payoff one more time: the process boundary
is a deployment detail, not an application concern.

> A third gotcha both scripts encode: Connext auto-loads `USER_QOS_PROFILES.xml` from the
> **working directory**, so if you *also* pass `-qosFile`/`NDDS_QOS_PROFILES` for the same
> file it loads twice and dies with `::TrackLibrary::Base already exists`. Both scripts run
> from a directory without that file and point at it explicitly — exactly one load.

### 11.3 Reading the output — keyed instances made visible

```
New data          from 172.19.0.2 : topic="RawTracks"     ← first sample for a key
Modified instance from 172.19.0.5 : topic="SystemTracks"  ← later updates to that SAME key
```

That distinction is §5.4 on screen. DDS isn't reporting "a message arrived"; it's reporting
"instance 3001 came alive" and then "instance 3001 changed". You are watching the *state of a
keyed row* evolve, which is the data-centric model that separates DDS from message queues.

Watch the strength column while you kill the primary publishers and you can literally see
ownership transfer — the same event the CSV recorded in §8.1.

---

## 12. Glossary

| Term | Meaning |
|------|---------|
| **ASTERIX** | Eurocontrol binary format for surveillance data |
| **CAT048 / CAT062** | radar target reports / SDPS system tracks |
| **SDPS** | Surveillance Data Processing System (fuses radars into tracks) |
| **UAP / FRN / FSPEC / FX** | field order / field number / presence bitmap / "more bytes follow" bit |
| **LSB** | the physical value of one integer count of a field |
| **DDS** | Data Distribution Service — OMG brokerless pub/sub standard |
| **RTPS** | Real-Time Publish-Subscribe — DDS's wire/discovery protocol |
| **Domain** | numbered isolated data space |
| **Topic / Type** | named channel / the data structure it carries |
| **DataWriter / DataReader** | publish / subscribe endpoints |
| **Instance / @key** | one lifecycle per key value (one row per aircraft) |
| **QoS** | per-endpoint policies (reliability, durability, ownership, deadline, …) |
| **Ownership (EXCLUSIVE) / strength** | deliver only the strongest writer of an instance; enables failover |
| **Durability (TRANSIENT_LOCAL)** | late joiners receive the last value per instance |
| **rtiddsgen** | RTI's IDL → code generator |
| **Ports & adapters / hexagonal** | core depends on interfaces; implementations plug in at the edge |

---

*Where to read next, in order:* `model/Track.java` → `asterix/Cat048Decoder.java` →
`port/TrackWriter.java` → `service/TrackCorrelator.java` → `demo/LocalDemo.java` →
`deploy/qos/USER_QOS_PROFILES.xml` → `adapter/rti/RtiTrackBus.java`.
