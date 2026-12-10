# Offline two-phone networking notes

Why Street Football shows about 130 ms on the LINK readout, what the options are for removing it, and how to
choose a transport for the rest of the Touchline games. Written December 2026. Every claim is marked as
**verified** (read in the docs or source linked below), **inferred** (reasoned from what was verified) or
**untested** (needs two phones).

## What LINK actually measures

`MatchController` sends a `Ping` every 1.75 s and times the `Pong`. LINK is therefore an application
**round trip**, smoothed (2/3 old, 1/3 new). One-way delay is about half of it. Both directions pass through
Google Play services, so the figure includes two IPC hops, two main-thread hops and any send queueing, on top of
the radio.

## What the code already does well (no change needed)

- Guest-side prediction and reconciliation, so the guest's own player never waits for the network.
- Latest-wins snapshots: one transfer in flight plus one replaceable pending frame, so a slow link never builds a
  backlog.
- Monotonic send deadlines (36 ms host snapshots, 32 ms guest input) with an urgent path for kicks.
- Compact Protobuf payloads. Frames are small, so size is not the bottleneck.

## Findings

1. **Nearby's sender callback does not wait for the peer.** In `google/nearby`
   (`connections/implementation/outgoing_payload_manager.cc`) a bytes payload reports `SUCCESS` as soon as its last
   chunk is written to the connection, not when the peer acknowledges it. The one-in-flight gate in `NearbyLink`
   is therefore not tied to the round trip. *Verified for the open-source core; the Play services build is
   closed, so treat as likely, not certain.*
2. **All bytes payloads share one sequential queue.** The same file states that payloads of the same type are
   sent sequentially on one executor. Pings, kicks and snapshots queue behind each other. *Verified.*
3. **The default connection type may keep you on a slow medium.** `ConnectionType.BALANCED` (the default)
   changes Wi-Fi or Bluetooth state "only if necessary". `DISRUPTIVE` changes it "to enhance throughput" and
   "may cause the device to lose its internet connection". `NearbyLink` now uses `DISRUPTIVE` when advertising
   and requesting a connection. *Option semantics verified. Whether it lowers latency on your phones is untested.*
4. **Nearby only reports bandwidth quality, not the medium.** `BandwidthInfo.Quality` is `LOW` (about 5 KB/s),
   `MEDIUM` (60 to 200 KB/s) or `HIGH` (6 to 60 MB/s). `LOW` is Bluetooth-class and `HIGH` is Wi-Fi-class. The
   LINK readout now shows it. A match stuck on `LOW` is the strongest sign that Bluetooth is the cause. *Verified
   definitions. The mapping to a specific medium is inferred.*
5. **Nearby gives you no unreliable channel.** Payloads are ordered and reliable (inferred, since they ride on
   stream connections). A lost radio packet stalls everything behind it, which shows up as latency spikes rather
   than dropped frames. A UDP socket does not have this problem.
6. **I found no published latency numbers** for Nearby, Wi-Fi Direct or Wi-Fi Aware. Do not plan around figures
   from memory; measure with `tools/latency_benchmark.py`.

## Options when Nearby is not fast enough

| Option | Gives you | Cost and caveats |
| --- | --- | --- |
| Nearby, `DISRUPTIVE` (current) | Keeps pairing, discovery and fallback working everywhere | Still reliable and ordered only; Play services in the path |
| Nearby for pairing only, then own UDP socket | Unreliable latest-wins channel, no Play services hop | Needs a reachable IP path (same Wi-Fi network without client isolation). **Untested** |
| Wi-Fi Direct (`WifiP2pManager`) plus UDP | Broad device support; the docs list multiplayer games as a use case | Group-owner negotiation, location or nearby-devices permission, a short setup delay |
| Wi-Fi Aware (`WifiAwareManager`) plus UDP | Direct data path, no access point. Android 12 simplified setup; Android 13 adds instant communication mode where supported | Only on devices with the hardware feature; can be unavailable while Wi-Fi Direct, SoftAP or tethering is active |
| Local-only hotspot plus `WifiNetworkSpecifier` | Predictable subnet | The joining phone must approve a system dialog, which suits setup but not casual play |

Recommended direction for all 20 games: keep Nearby as the discovery, pairing and fallback layer, and add a UDP
transport behind a small interface (unreliable latest-wins for state, reliable for events), preferring Wi-Fi Aware,
then Wi-Fi Direct, then Nearby. This is a design recommendation. None of it has been built or measured yet.

## Reference material

Documentation read for this note:

- [ConnectionType](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/ConnectionType)
- [ConnectionOptions.Builder](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/ConnectionOptions.Builder)
- [AdvertisingOptions.Builder](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/AdvertisingOptions.Builder)
- [BandwidthInfo.Quality](https://developers.google.com/android/reference/com/google/android/gms/nearby/connection/BandwidthInfo.Quality)
- [Wi-Fi Aware overview](https://developer.android.com/develop/connectivity/wifi/wifi-aware)
- [Wi-Fi Direct overview](https://developer.android.com/develop/connectivity/wifi/wifip2p)
- [Local-only hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot)
- [Wi-Fi Network Request API](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap)

Open-source projects worth reading (listed by relevance; **licences and code quality not audited**, and I did not read
the source of the Wi-Fi Aware repositories because the GitHub API rate-limited me):

- [google/nearby](https://github.com/google/nearby): the Nearby Connections core. Read for how payloads are queued
  and acknowledged.
- [mahdidavoodi7/react-native-wifi-aware](https://github.com/mahdidavoodi7/react-native-wifi-aware) (MIT, active
  2026): Wi-Fi Aware discovery and data paths; the Android half is a usable reference for the data-path setup.
- [getditto/wifi-aware-checker](https://github.com/getditto/wifi-aware-checker): small app that reports whether a
  phone supports Wi-Fi Aware. Useful for building your device matrix. No licence file, so read but do not copy.
- [espressif wifi_aware `udp_server` example](https://components.espressif.com/components/espressif/wifi_aware/examples/udp_server):
  not Android, but shows the UDP-over-Aware-data-path flow an Android client must mirror.
- [linusheck/pentago](https://github.com/linusheck/pentago): libGDX plus KryoNet over local Wi-Fi. Old (2018) and no
  licence; only useful as a picture of the shape.

## Measured on two phones (10 Dec 2026)

Xiaomi 2511FPC34I and realme RMX5032, both Android 16, Bluetooth and Wi-Fi on, mobile data off, debug builds, 19 s
scripted workload, one run per host direction. Raw files: `tools/latency_benchmark.py` output, not committed.

| Build | Application RTT median (ms), four role series | Send-callback timeouts |
| --- | --- | --- |
| Before (`BALANCED`) | 321, 336, 346, 398 | 15 in one run |
| After (`DISRUPTIVE`) | 110, 115, 158, 312 | 1 |

- **The medium was Wi-Fi, not Bluetooth.** Both builds upgraded to `WIFI_LAN` and reported bandwidth class `HIGH`.
  The Bluetooth explanation did not hold for this setup.
- **The Wi-Fi network itself is the floor.** Plain ping between the phones gave a 6 to 7 ms minimum, a 35 to 64 ms
  average and spikes of 94 to 287 ms. The phones were on different subnets (`172.20.55.x` and `172.20.61.x`), so
  traffic crossed the network's routing equipment instead of going straight between them.
- **The improvement is not proven to come from `DISRUPTIVE`.** Each series has only 13 or 14 samples, the old build
  ran first, and the network's own latency swung widely during the session. Repeat several runs, alternating
  builds, before crediting the change.
- **Next experiment:** put both phones on one phone's hotspot (or Wi-Fi Direct) so traffic goes directly between
  them, then repeat the ping and the benchmark. If the ping average falls well below 35 ms, a direct link is the fix
  and the UDP work is worth building. If it does not, the transport is not the bottleneck.

## Smoothing irregular delivery

### What was built (RemoteSmoother, Settings > "Smooth rival motion")

A delayed jitter buffer was **not** used. It would draw the rival 60 to 150 ms in the past while the ball and the local
player stay near real time, so the ball would visibly detach from the rival's foot during a dribble. Instead
`RemoteSmoother` (in `core`) extrapolates the rival along its last velocity for up to 0.15 s, so a stalled link does
not stop it, and folds each late snapshot's correction in over about 0.09 s instead of snapping. It adds no delay. The
guest's ball prediction also keeps advancing for 0.12 s instead of 0.065 s. The Settings switch turns both off.

- **Simulation** (`RemoteSmootherTest`, a rival at 150 units a second, stalls of 80 to 300 ms bunching snapshots):
  visible jumps 60 to 2, largest step 9.0 to 4.5 units, average distance from the host's true position 11.6 to 4.3
  units, frozen frames 314 to 192. A 0.25 s cap cuts freezes to 52 but raises jumps to 9, and the simulation rarely
  changes the rival's direction, so 0.15 s stays the default.
- **Two phones, same snapshots, old and new drawing compared in each run** (calm network, RTT median 31 and 50 ms,
  snapshot gap p95 53 and 79 ms): worst step 14.1 to 7.8 and 4.8 to 3.4 units, p99 8.2 to 5.8 and 3.5 to 2.8. Long
  freezes were about the same. The smoother adds single-frame near-stops (median 8 ms) where the rival turns or stops,
  because the correction pulls it back from an extrapolated position. The gain is modest on a calm link and larger when
  snapshots stall. Whether it *feels* better has not been judged by a player yet.
- **Cost:** during a stall the rival is drawn where it would be if it kept going. If it actually turned or stopped,
  it is wrong by up to about 22 units until the next snapshot.

### Research

The standard technique is **snapshot interpolation with a jitter buffer**: hold remote snapshots for a short, adaptive
delay and draw remote entities slightly in the past, blending between the two snapshots either side of the draw time.
Late or bunched packets then do not change what is drawn. It hides jitter. It does **not** reduce latency, and it adds
a fixed visual delay roughly equal to the jitter you want to hide. It only applies to remote things. Your own player
is covered by prediction, which Street Football already has.

- Gaffer on Games: snapshots arrive bunched or with gaps, so buffer them. Delay enough to survive about two lost
  packets, which at 10 snapshots a second means 100 ms minimum and 150 ms more practical. Loss needs no
  retransmission, a lost snapshot is skipped.
- Valve Source: default interpolation delay of 100 ms, so one lost snapshot still leaves two to blend. When the
  buffer runs dry it extrapolates linearly, capped at 0.25 s.
- Gambetta: prediction and reconciliation smooth only your own entity. Everything else needs entity interpolation.

**What Street Football does today** (`MatchScene.animate`): the rival and ball are moved toward the *latest* snapshot
with an exponential lerp (`delta * 25`). That is a low-pass filter, not a buffer. During a gap it has nothing new to
move toward and the rival stops. When a bunch arrives it jumps. There is no extrapolation.

**Evidence from the 10 Dec runs** (replay of recorded snapshot gaps against a steady 36 ms send grid; approximate, and
only the `after_realme_hosts` run is clean because the grid drifted in the others): lateness p50 54 ms, p95 143 ms,
max 268 ms. A 100 ms buffer would still leave about 15 % of snapshots late, 150 ms about 4 %. That is the cost on a
jittery shared Wi-Fi: hiding it fully needs about 150 ms of extra delay on the rival, which is too much for a football
game. Fix the jitter at the source first (direct link), then use a modest adaptive buffer (about 60 to 100 ms) plus
capped extrapolation for the rest.

**Hard part for this game:** the ball. Kicks and rebounds are discontinuities, so blending across one smears it.
The local kick preview lives on the "now" timeline while a buffered ball lives in the past, and the two must meet at
contact. Impact sounds and vibration must be released at draw time, not arrival time. Treat kick events, ball resets
and phase changes as hard cuts.

Sources: [Snapshot Interpolation](https://gafferongames.com/post/snapshot_interpolation),
[Source Multiplayer Networking](https://developer.valvesoftware.com/wiki/Source_Multiplayer_Networking),
[Interpolation (Valve)](https://developer.valvesoftware.com/wiki/Interpolation),
[Fast-Paced Multiplayer, Part III](https://gabrielgambetta.com/entity-interpolation.html),
[Part II](https://gabrielgambetta.com/client-side-prediction-server-reconciliation.html).

## Playbook for new games (what to reuse)

Written after the football game's Wi-Fi/Bluetooth tests. Numbers are from two phones on one day, so treat them as
orientation, not guarantees.

**Pick the link for a campus, not for a home.** Campus Wi-Fi often isolates clients or needs an enterprise login, so
phones may not reach each other through it at all. Ask Nearby for `P2P_POINT_TO_POINT` and let it choose: it falls back
to a direct Wi-Fi Direct link when there is no usable shared network. In the 10 Dec benchmark the phones had no router
and the app still reported `HIGH` with a median application round trip of about 35-55 ms. Bluetooth (`LOW`, about
5 KB/s) is the last resort; a phone hotspot with the other phone joined to it is the manual fallback when Wi-Fi Direct
misbehaves.

**Accept that the joiner is one round trip behind, and hide it in the game.** The host's own input has no network hop;
the guest's input travels to the host and the result travels back. No radio fixes that, so every game should be:
host-authoritative, guest predicts its own player, rival motion is extrapolated and smoothed (`RemoteSmoother`),
snapshots are small and sent at a fixed rate with `sendRealtime` (it replaces a pending packet instead of queueing).

**Tried and not worth shipping, with the evidence:**

| Idea | Result on two phones |
|---|---|
| `WIFI_MODE_FULL_LOW_LATENCY` lock during a match (kept, harmless) | Median RTT 37-42 ms with the lock vs 38-56 ms without; 200-500 ms spikes appeared in both, so they are not phone radio power-save. Only ~21 samples per run, inconclusive |
| 20 ms send interval on `HIGH` links (reverted) | Median snapshot age 19-23 ms vs 23-24 ms; RTT ranged 34-99 ms between runs, one run failed. Sends only happen once per render frame, so the gain is small; not proven |
| `ConnectionType.DISRUPTIVE` | Earlier benchmark showed no proven gain |

**Measure the right thing.** `application_rtt` is taken on the render thread, so it includes up to one frame of waiting
on each phone. Android's shell cannot ping across a Nearby link (it is bound to the app's own network), so compare
builds with the in-app trace and alternate A/B runs; run-to-run swings of 30-60 ms are normal and bigger than most tweaks.

**Not verified:** published sources contain no measured Wi-Fi Direct versus router latency for Android games, and none
for Wi-Fi Aware versus Wi-Fi Direct. A direct-link versus router comparison on the same phones is still open.

## Rematch negotiation

After full time one player offers a rematch with a chosen length; the other accepts, declines, or changes the length to
counter. Logic lives in `RematchTalk` (pure Kotlin, unit-tested in `RematchTalkTest`), messages are
`RematchOffer/RematchReply/RematchCancel` (protocol version 4). Crossed offers with the same length start at once;
with different lengths the host's offer stands. Verified on two phones: offer then accept, guest offer with host
counter, decline notice, and simultaneous offers.

The earlier "clock is paused on both phones" lock-up came from the guest sending its old kick counter on the first frame
of a new match, which the host's monotonic kick filter then used to reject every later input. The guest now sends a
clean input on that frame.

## How to find out which medium you are on

Play a match and watch the LINK readout. `LOW` means Bluetooth-class and `HIGH` means Wi-Fi-class. Then run the
benchmark in the README with the current build and the previous one, swapping host and guest, before drawing
conclusions about tail latency.
