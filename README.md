# media-service

[![CI](https://github.com/smart-home-automation-system/media-service/actions/workflows/CI.yml/badge.svg)](https://github.com/smart-home-automation-system/media-service/actions/workflows/CI.yml)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_media-service&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_media-service)
[![Vulnerabilities](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_media-service&metric=vulnerabilities)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_media-service)

![GitHub Release Date - Published_At](https://img.shields.io/github/release-date/smart-home-automation-system/media-service?style=plastic)
![GitHub Release](https://img.shields.io/github/v/release/smart-home-automation-system/media-service?style=plastic)

---

![GitHub top language](https://img.shields.io/github/languages/top/smart-home-automation-system/media-service?style=plastic)
![Java](https://img.shields.io/badge/java-21-yellow?style=plastic)
![SpringBoot](https://img.shields.io/badge/SpringBoot-4.2.0-blue?style=plastic)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_media-service&metric=coverage)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_media-service)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_media-service&metric=ncloc)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_media-service)

![GitHub issues](https://img.shields.io/github/issues/smart-home-automation-system/media-service?style=plastic)
![GitHub contributors](https://img.shields.io/github/contributors/smart-home-automation-system/media-service?style=plastic)
![GitHub pull requests](https://img.shields.io/github/issues-pr-raw/smart-home-automation-system/media-service?style=plastic)

![GitHub last commit](https://img.shields.io/github/last-commit/smart-home-automation-system/media-service?style=plastic)
![GitHub commit activity](https://img.shields.io/github/commit-activity/m/smart-home-automation-system/media-service?style=plastic)

---

# Description

The audio and video equipment of the house, part of the
[smart-home-automation-system](https://github.com/smart-home-automation-system). Its first job (epic HAS-508) is the
unlock of the amplifier: the amplifier hangs after every loss of the grid, and the administrator - or a member of the
household granted `amplifier_unlock` in the dashboard - presses a button on the media page to bring it back. Its second
job (epic HAS-531) is the televisions: the LG of the bedroom at the treadmill and the Samsung of sanctum. Since HAS-533 the
service can read the LG over SSAP (on with its input, off, or failed), since HAS-542 the Samsung over its REST API (on,
off, or failed); since HAS-534 it reads both every 30 seconds and stores their state and sessions; since HAS-537 a member of the
household switches the LG on and off and chooses its input, and since HAS-578 the Samsung on and off; since HAS-540 it reads the Shelly plug of the treadmill every
10 seconds and keeps a diary of the walks - when the belt worked, for how long and how much energy it took; since HAS-538
the LG follows the treadmill - on with its plug, off 5 minutes after the belt stopped (10 before HAS-584), and since
HAS-584 the plug of the treadmill is switched off after its television; since HAS-535 the dashboard reads the state of
each television, its time today, its sessions and its days; since HAS-579 a member of the household switches the Denon
AV receiver on and off, and the dashboard reads whether it is on.

- Its own database `home-automation-media` (since HAS-534), no broker. Calls `database-service` (the household
  profiles) and `amx-service` (the wake of the LG, HAS-537) over k8s DNS, and the Shelly plug of the treadmill on the
  LAN (HAS-540), and the Denon AV receiver over telnet on the LAN (HAS-579).
- Base path `/home/media`, routed by `api-gateway-service` (from HAS-516); the button is on the media page of the
  dashboard (HAS-517).
- Spring Boot 4.2.0, Java 21; `cholewa-commons` 2.0.0 (the error contract), `smart-home-sdk` 1.29.0 (the household
  profiles, the rooms), `shelly-client` 2.7.0 (the plug of the treadmill).

## API

| Method | Path | Answer |
|---|---|---|
| `POST` | `/home/media/amplifier/unlock?source=dashboard&member=<name>` | `202` once the amplifier took the file |
| `GET` | `/home/media/amplifiers` | every amplifier that is switched: its state, `on` or `off` - left out when not known (HAS-579) |
| `POST` | `/home/media/amplifiers/{id}/power?state=on\|off&source=dashboard&member=<name>` | `202` once the amplifier answered the state it was sent (HAS-579) |
| `POST` | `/home/media/televisions/{id}/power?state=on\|off&source=dashboard&member=<name>` | `202` once the television carried the command out, or for `on` of the LG once the Television master took the wake (HAS-537; the Samsung HAS-578) |
| `POST` | `/home/media/televisions/{id}/input?input=<input>&source=dashboard&member=<name>` | `202` once the television switched to the input (HAS-537) |
| `GET` | `/home/media/televisions` | every television: its state, since when, its input and its time today (HAS-535) |
| `GET` | `/home/media/televisions/{id}/sessions?from=<yyyy-MM-dd>&to=<yyyy-MM-dd>` | the sessions of a television with time in the period (HAS-535) |
| `GET` | `/home/media/televisions/{id}/days?from=<yyyy-MM-dd>&to=<yyyy-MM-dd>` | the time of a television on every day of the period (HAS-535) |
| `GET` | `/home/media/treadmill` | the treadmill now: the latest reading of its plug, today's use (HAS-540) and the television rule (HAS-538) |
| `PUT` | `/home/media/treadmill/automation` | the switch of the television rule, `{"enabled": true\|false}` - answers the rule (HAS-538) |
| `GET` | `/home/media/treadmill/sessions?from=<yyyy-MM-dd>&to=<yyyy-MM-dd>` | the sessions that started in the period (HAS-540) |
| `GET` | `/home/media/treadmill/days?from=<yyyy-MM-dd>&to=<yyyy-MM-dd>` | the seconds and the energy of every day of the period (HAS-540) |

The unlock (HAS-515) sends one `POST /goform/formPostHandler` to the web page of the amplifier - a `multipart/form-data`
form with a text file of a few bytes as the part `appFirmware` (`unlock.txt`) and the field `appFirmwareFile=Upload`.
The amplifier takes the file with a `302` to one of two pages and works again: `.../bl_bcd_error.asp` (an invalid BCD
file) or its start page `/1000/` - which of the two is not known in advance, both are the success. The call is
**sent once and never retried**, and only **one at a time**.

**The state of the amplifier cannot be read**: its page redirects to the same `bl_index.asp` hung or healthy, and only
port 80 is open. The answer of the unlock is the only outcome - do not build a status or a detection on the amplifier.

`member` must be a switched-on member of the household registry, found in `GET /home/household/profiles` of
`database-service` - a trace of who pressed. **The service checks no role and no permission** (since 0.3.0, HAS-517): who
is offered the button is decided by the dashboard (the administrator, and a member granted `amplifier_unlock`); nothing
behind the gateway is authenticated. `source` is `dashboard`.

| Status | Code | When |
|---|---|---|
| `400` | `UNKNOWN_MEMBER` | no switched-on member of that name |
| `409` | `UNLOCK_IN_PROGRESS` | another unlock is on its way to the amplifier |
| `502` | `AMPLIFIER_REFUSED` | the amplifier answered anything but one of the two redirects, or closed the connection |
| `503` | `AMPLIFIER_UNAVAILABLE` | no connection to the amplifier - nothing was sent |
| `503` | `REGISTRY_UNAVAILABLE` | the household profiles could not be read |
| `504` | `AMPLIFIER_TIMEOUT` | no answer within `media.amplifier.timeout` - the file may have been taken |

Every refusal above carries its `code` in the error contract of `cholewa-commons`; a malformed request - no `member`,
one longer than 50 characters, or a `source` other than `dashboard` - is a `400` of the validation without a code.
Every unlock is one INFO line with the member, the source and the outcome; a file the amplifier took adds one INFO line
with the page of its redirect.

## The Denon AV receiver

Read and switched over its telnet control protocol on port 23 (HAS-579; probed in HAS-576): lines ending in CR, `PW?`
asks the state (`PWON` / `PWSTANDBY`), `PWON` and `PWSTANDBY` switch it. With Network Control set to "Always On" it
answers in standby too. Every connected client gets every change, so the answer is the first line after the command that
answers it - for a command only the line of the state sent; a receiver already in that state may not echo the command,
so its state is asked a second later. A command is **sent once and never retried**. `GET /home/media/amplifiers` reads
the receiver when asked: `[{"id":1,"vendor":"denon","state":"on"}]` - `state` is left out when the receiver was not
reached or did not answer, never sent as off. The member is checked as for the unlock, no role and no permission.

| Status | Code | When |
|---|---|---|
| `400` | `UNKNOWN_MEMBER` | no switched-on member of that name |
| `404` | `UNKNOWN_AMPLIFIER` | no amplifier of `media.amplifiers[]` has that id |
| `502` | `AMPLIFIER_REFUSED` | the connection closed before the answer |
| `503` | `AMPLIFIER_UNAVAILABLE` | no connection to the receiver - nothing was sent |
| `503` | `REGISTRY_UNAVAILABLE` | the household profiles could not be read |
| `504` | `AMPLIFIER_TIMEOUT` | connected, the state sent not answered in time - the command may have been carried out |

## The LG television

One short SSAP session per reading (HAS-533): `wss://<address>:3001/` over TLS trusting exactly the pinned SHA-256 of
the self-signed certificate of the television (hostname verification is off - the certificate names the television,
not its address), `register` with the stored client key, `ssap://com.webos.service.tvpower/power/getPowerState` and,
while on, `ssap://com.webos.applicationManager/getForegroundAppInfo` (`com.webos.app.hdmi2` is read as `HDMI_2`),
then close. The service never pairs - the key comes from the pairing made once with the probe of deployment-tools.

| Reading | When |
|---|---|
| `ON` with the input | the power state is `Active` or `Screen Off` |
| `OFF` | no connection, no answer within the timeout (the television answers nothing in standby), or another power state |
| `FAILED` (WARN) | a refused registration, an `error` or `returnValue: false`, a socket closed after connecting, an answer that is not the model, a certificate that is not the pinned one |

## The television commands

On, off and the input of a television of `media.televisions[]` by its `id` (HAS-537), pressed by a member of the
household - found as for the unlock, no role and no permission judged; `source` is `dashboard`. The LG takes all three;
the Samsung takes on and off (HAS-578) and answers the input with `409 TELEVISION_COMMAND_NOT_SUPPORTED`. Every
command is **sent once and never retried**, and is one INFO line with the member, the source and the outcome.

- **On** is a wake: the LG answers nothing in standby, and a magic packet from the cluster cannot reach it, so the
  service asks `amx-service` (`POST /home/amx/television/wake`), which hands the line `wol` to the Television master;
  the master broadcasts a burst of 10 magic packets 1 s apart in the subnet of the television. The `202` says the
  master took it - the next readings tell whether the television came up: an INFO line with the seconds it took, or a
  WARN when it is still read off 2 minutes after the wake.
- **Off** is `ssap://system/turnOff` and **the input** `ssap://tv/switchInput` with the `inputId` (`HDMI_2` the
  treadmill; the pattern is two to eight capitals, `_` and a number), each in an SSAP session of its own as for a
  reading. A television in standby cannot take either: `503 TELEVISION_UNAVAILABLE`.
- **The Samsung** is switched over Samsung IP Control (HAS-578): one `POST https://<address>:1516/` of JSON-RPC 2.0
  `powerControl` with the token of its pairing and `powerOn` or `powerOff` (two commands, not a toggle; it answers in
  standby, so no wake), `Accept: application/json` required and the headers `Host` and `Content-Length` sent under
  these exact names (its server answers `host` or `content-length` with 400), TLS pinned by the SHA-256 of its
  self-signed certificate.
  The answer carried out is `{"result":{"power":"<the command>"}}`; the next readings tell the new state. The token is
  never logged (masked in the Logbook bodies).

| Status | Code | When |
|---|---|---|
| `400` | `UNKNOWN_MEMBER` | no switched-on member of that name |
| `404` | `UNKNOWN_TELEVISION` | no television has the id |
| `409` | `TELEVISION_COMMAND_NOT_SUPPORTED` | the television does not take this command (the input of the Samsung) |
| `502` | `TELEVISION_REFUSED` | the television was reached and did not carry out the command (a refused registration, an `error`, `returnValue: false`, a socket closed before the answer, a certificate that is not the pinned one; for the Samsung any answer but the command carried out) |
| `502` | `TELEVISION_PAIRING_LOST` | the Samsung refused the token of its IP Control pairing (`-32700`) - it has to be paired again and the secret replaced |
| `502` | `WAKE_FAILED` | the wake did not go out: `amx-service` not reached, or it did not answer `202` (the wake may have been sent) |
| `503` | `TELEVISION_UNAVAILABLE` | the television could not be reached, or did not accept the registration or the TLS handshake in time - nothing was sent |
| `503` | `REGISTRY_UNAVAILABLE` | the household profiles could not be read |
| `504` | `TELEVISION_TIMEOUT` | the command was sent and got no answer in time - it may have been carried out |

## The Samsung television

One `GET http://<address>:8001/api/v2/` per reading (HAS-542), no pairing - its commands go over IP Control (above).
It answers in standby too, so a television that does not answer at all has no power or is off the network - unknown,
never off.

| Reading | When |
|---|---|
| `ON` | `device.PowerState` is `on` |
| `OFF` | `device.PowerState` is `standby` |
| `FAILED` (INFO) | no connection, or no answer within the timeout |
| `FAILED` (WARN) | a socket closed after connecting, another status, a body that is not JSON, no or another `PowerState` |

## State tracking

Every 30 seconds (HAS-534) each television of `media.televisions[]` is read through the reader of its vendor - all at
once, so one that hangs until its timeout never holds the other. A reading that answered is stored; **a `FAILED` reading
is unknown and changes nothing**.

- **On** starts a session, or moves the last sight of the open one.
- **Off** ends the open session at that reading.
- **A gap of more than 5 minutes** since the last sight (the service was down, or the readings failed) ends the open
  session at its last sight; a television still on starts a new one.

The timeout of each television must be below the 25 s limit of the pass - the service refuses to start otherwise.
Session starts and ends are INFO lines; a reading that could not be stored is a WARN at the first failure and an INFO
when the writes of that television work again.

## The usage of the televisions

`GET /home/media/televisions` answers every television of `media.televisions[]` in its order (HAS-535). A television has no
name of its own - the dashboard titles it by its vendor and its room. What is not known is left out, never sent as off:

| Field | Meaning |
|---|---|
| `id`, `vendor`, `room` | the television of the list - `lg` or `samsung`, a room of the registry (`bedroom`, `sanctum`) |
| `state` | `on` or `off` - left out before the first reading that answered and while the latest one is older than 5 minutes (a Samsung without power reads failed) |
| `since` | with `state`: while on the start of the session in progress, while off the reading that saw the change |
| `checkedAt` | the latest reading that answered (the local time of the house) - left out before the first |
| `input` | with `state` on, the input the latest reading gave (`HDMI_2`, or the id of an application) - the LG gives it, the Samsung never; kept in memory, so not known for up to 30 s after a start |
| `todaySeconds` | the time on today, from midnight |

A session of `/televisions/{id}/sessions` has `id`, `startedAt`, `endedAt` (left out while it lasts) and `seconds` (the
whole session, also the part outside the period); the sessions with time in the period are answered, one that crossed
into it included. A day of `/televisions/{id}/days` has `date`, `sessions` (those with time on that day) and `seconds` -
every day of the period, one without use too. **The time is split at midnight**, so a session across midnight counts on
both days - unlike the treadmill. The time is computed in SQL:

- A session that has not ended counts up to its last sight; one not seen for longer than 5 minutes is not known to go on
  (a Samsung without power) and is answered as ended there, as the tracker ends it at the next reading that answers.
- The times are the local time of the house; a length is counted in its zone, so the hour the clocks skip in spring is
  not counted, and a session whose times read out of order the night they go back counts as nothing.
- One reading of the LG that timed out is off, so a hiccup of its Wi-Fi splits a session in two.

`from` and `to` are both included and cover at most 92 days:

| Status | Code | When |
|---|---|---|
| `404` | `UNKNOWN_TELEVISION` | no television has the id - judged before the period |
| `400` | `INVALID_PERIOD` | `from` after `to`, or more than 92 days |

A missing or malformed date, or an id below 1, is a `400` of the validation without a code.

## The treadmill

The Shelly plug of the treadmill (TREADMILL, a Plug S Gen3) is read every 10 seconds with `Switch.GetStatus` of the
switch 0 (HAS-540). **The belt works** while the relay is on and the draw (`apower`) is at least
`media.treadmill.working-power`, 20 W - the plug draws about 4 W with the belt stopped and at least 34 W at its slowest
speed. A reading without the draw or the energy counter, or no answer, is a failed reading: **it changes nothing**.

- The belt working starts a session, or moves its last sight and adds what the energy counter (`aenergy.total`) counted
  since; a counter that went back (the plug restarted) adds nothing for that step.
- **A pause up to `media.treadmill.pause`, 3 minutes, does not split a session.** The first reading later than that
  after the last sight - after a longer pause, the plug switched off, or a gap in the readings - ends the session at its
  last sight. A session ends at the last reading that saw the belt work.
- **A session belongs to the day it started on.** An open session not seen for longer than the pause is read as ended at
  its last sight.

`GET /home/media/treadmill` answers what is not known by leaving it out, never as off:

| Field | Meaning |
|---|---|
| `powered` | the relay of the plug is on - only while the latest reading answered |
| `working` | the belt works - only while the latest reading answered |
| `power` | the draw of the plug (W) - only while the latest reading answered |
| `readAt` | when that reading came (the local time of the house) |
| `since` | the start of the session in progress - only while one lasts |
| `todaySeconds` | the seconds of the sessions that started today, the one in progress up to its last sight |
| `rule` | the television rule (HAS-538): `automation`, `phase`, `since` while the rule is in progress and `offAt` while a television follows the treadmill |

A session of `/sessions` has `id`, `startedAt`, `endedAt` (left out while it lasts), `seconds` (its pauses included)
and `energyWh` (one decimal); a day of `/days` has `date`, `sessions`, `seconds` and `energyWh` - every day of the
period, one without a session too. `from` and `to` are both included and cover at most 92 days:

| Status | Code | When |
|---|---|---|
| `400` | `INVALID_PERIOD` | `from` after `to`, or more than 92 days |
| `400` | `INVALID_AUTOMATION` | `PUT /treadmill/automation` without `enabled` (HAS-538) |

A missing or malformed date is a `400` of the validation without a code. A failed reading is a WARN once
`media.treadmill.failures-before-warn` readings in a row failed (3 - 30 s without the plug; a single failed reading is
DEBUG) and an INFO when the plug answers again after that WARN (HAS-582). A failed write is a WARN at the first failure
and an INFO when the writes work again; session starts and ends are INFO lines.

## The television rule

The LG of `media.treadmill.television` follows the treadmill (HAS-538) - never the Samsung, refused at the start. A
pass every 15 seconds takes the latest reading of the plug (no read of its own but the one right before the plug is
switched off, below) and sends at most one command:

- **The plug switched on** (its relay off, then on) wakes the television through amx-service; the next passes send
  `media.treadmill.input` (`HDMI_2`) until the television takes it, for at most 2 minutes after the switch-on (then a
  WARN). A first reading after a start of the pod is no switch-on.
- **Off once the belt has not worked for `media.treadmill.off-after`** (5 minutes; 10 before HAS-584) without a break,
  counted from the switch-on too - a treadmill switched on and never started switches the television off as well.
  Switching the plug off is no trigger of its own: without power the belt does not work, so the same 5 minutes apply.
- A television already on when the treadmill starts is switched to the input and off like a woken one; **one switched on
  by hand without the treadmill is never touched**.
- **A failed reading of the plug holds the rule** - it is judged by the time of the readings, never by the clock alone.
- A wake and an off are sent once (the state is stored before them); only the input is sent again. Each command is an
  INFO line, a failed one a WARN.

**The plug after its television** (HAS-584): the pass after an off that was carried out - about 15 seconds later -
switches the relay of the plug of the treadmill off (`Switch.Set`), also when the belt never started. A television that
was off already (switched off with its remote) counts as switched off; **a television that refused the off or did not
answer it in time leaves the plug on**, with a WARN. With the switch of the rule off neither the television nor the plug
is touched, and a plug whose switch-on the rule did not follow is never switched off.

**Power is never taken from a working belt.** The plug is switched off only when all of these hold, and any doubt
leaves it on:

- the latest reading shows the relay on and a draw **below `media.treadmill.standby-power`** (8 W) - "the belt does
  not work" is not enough: a belt that starts or stops draws 12 - 55 W for a few seconds, below the working draw of
  20 W too, while the plug draws about 4 W with the belt standing;
- no reading of the plug - every one of the tracker, not only those a pass of the rule met - saw the belt work within
  `off-after`;
- **one more read of the plug right before the command** (cut after 4 seconds) shows the same. A read that fails or is
  not answered in time sends nothing.

The command is sent once and never repeated - the end of the rule is stored before it; a plug left on stays on until
somebody switches it off, and the next switch-on of the plug starts the rule again - also one that comes right after
the rule switched the plug off: a plug that took the command is stored with its relay off. `standby-power` must be below
`working-power`, and the read with a whole call of the plug must fit the 12 seconds of a pass - both refused at the
start. With its relay off the plug itself stays on the network and goes on answering the readings.

`rule` of `GET /home/media/treadmill`: `automation` (the switch, on by default), `phase` (`idle`, `waking`,
`switching input`, `following`, `input failed`, `switching plug off` - the television is off and the plug is next),
`since` (the switch-on the rule follows) and `offAt` (when the television goes off unless the belt works before - left
out once it is off). `PUT /home/media/treadmill/automation` with `{"enabled": false}` ends a rule in progress and leaves
the television and the plug as they are; switched on, nothing starts before the next switch-on of the plug. The state
and the switch live in the database, so a restart keeps them.

## Database

`home-automation-media`, owned by `doadmin` like every database of the cluster: the user of the services needs
`GRANT USAGE, CREATE ON SCHEMA public` before the first start, or Flyway fails with `permission denied for schema public`.
The pool is **2** connections (`database.pool.max-size`, the share of the service in the managed database); the
Deployment is recreated, never rolled.

- `V1` (HAS-534): `television_state` - one row a television (by its `id` in the list): `powered`, `changed_at` (moved only
  when the state changed) and `last_checked_at` (every reading that answered); `television_session` - `started_at`,
  `last_seen_at` and `ended_at` (`NULL` while it lasts; at most one open session a television). Rehearsed on 2026-12-02 on
  a throwaway PostgreSQL that speaks SSL: applied to an empty schema, the second start found it up to date.
- `V2` (HAS-540): `treadmill_session` - `started_at`, `last_seen_at`, `ended_at` (`NULL` while it lasts; at most one
  open session), `energy_wh` and `last_energy_total` (the counter of the plug at the last sight). Rehearsed on
  2026-12-03 on a throwaway PostgreSQL that speaks SSL: the image 0.7.0 applied V1 to an empty schema, the new build V2.
- `V3` (HAS-538): `treadmill_rule` - one row: `automation` (on), `last_output`, `phase`, `started_at`,
  `last_working_at` (both `NULL` while idle). Rehearsed on 2026-12-03 on a throwaway PostgreSQL that speaks SSL: the
  image 0.8.0 applied V1 and V2 to an empty schema, the new build V3.
- `V4` (HAS-584): the CHECK of `phase` of `treadmill_rule` replaced - `switching_plug_off` is a phase too (the
  television is off, the plug of the treadmill is next). Rehearsed on 2026-12-04 on a throwaway PostgreSQL that speaks
  SSL: the image 0.10.0 applied V1 - V3 to an empty schema, the new build V4 with a rule in progress in the row, kept.
- An open session whose last sight is older than 5 minutes is not known to go on - a Samsung without power reads `FAILED`
  and its session stays open until the television answers again.

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `media.amplifier.address` | none - `amplifier-address`, required | the host of the amplifier on the LAN, from the manifest |
| `media.amplifier.timeout` | `PT5S` | the wait for the connection and for the answer (a bare number is seconds, 1 - 30 s) |
| `media.amplifiers[]` | the Denon | the amplifiers that are switched: `id`, `vendor` (`denon`), `address`, `timeout` |
| `media.amplifiers[0].address` | none - `amplifier-denon-address`, required | the host of the Denon on the LAN (optional port, 23 when none) |
| `media.amplifiers[0].timeout` | `PT5S` | the wait for the connection and, once connected, for the answer (a bare number is seconds, 2 - 30 s) |
| `media.televisions[]` | the LG of the bedroom, the Samsung of sanctum | the televisions: `id`, `vendor` (`lg`, `samsung`), `room`, `address`, `fingerprint`, `client-key` (an LG only), `token` (a Samsung only), `timeout` |
| `media.televisions[0].address` | none - `television-bedroom-address`, required | the host of the LG on the LAN (optional port, 3001 when none) |
| `media.televisions[0].fingerprint` | none - `television-bedroom-fingerprint`, required | the SHA-256 of its certificate (hex, colons allowed) |
| `media.televisions[0].client-key` | none - `television-client-key`, required | the key of its pairing, from the secret `media` - never logged |
| `media.televisions[0].timeout` | `PT5S` | one reading, the connection included (a bare number is seconds, 1 - 30 s) |
| `media.televisions[1].address` | none - `television-sanctum-address`, required | the host of the Samsung on the LAN (optional port, 8001 when none) |
| `media.televisions[1].fingerprint` | none - `television-sanctum-fingerprint`, required | the SHA-256 of its IP Control certificate (hex, colons allowed) |
| `media.televisions[1].token` | none - `television-sanctum-token`, required | the token of its IP Control pairing, from the secret `media` - never logged |
| `media.televisions[1].timeout` | `PT5S` | one reading or command, the connection included |
| `media.treadmill.address` | none - `treadmill-address`, required | the host of the plug of the treadmill on the LAN |
| `media.treadmill.working-power` | `20` | the draw (W) at and above which the belt works (1 - 200) |
| `media.treadmill.pause` | `PT3M` | a pause or a gap in the readings up to this long does not split a session (a bare number is seconds, 30 s - 30 min) |
| `media.treadmill.television` | `1` | the id in `media.televisions[]` of the LG that follows the treadmill |
| `media.treadmill.input` | `HDMI_2` | the input the television is switched to, as the LG names it |
| `media.treadmill.off-after` | `PT5M` | the television goes off once the belt has not worked this long, and the plug after it (a bare number is seconds, 1 - 60 min) |
| `media.treadmill.standby-power` | `8` | the draw (W) below which the belt certainly stands - the plug is switched off only below it (1 - 200, below `working-power`) |
| `media.treadmill.failures-before-warn` | `3` | how many readings of the plug in a row must fail before a WARN (at least 1); fewer are DEBUG |
| `shelly.client.connect-timeout`, `shelly.client.response-timeout` | `2s`, `4s` | a call of the plug; together below the 8 s of a pass of the tracker, and with the 4 s of the read before the switch-off below the 12 s of a pass of the rule |
| `internal.service.database` | `http://database-service:6200` | database-service, for the household profiles |
| `database.host`, `database.port`, `database.name`, `database.username` | `database-host`, `database-port`, `database-name`, `database-user` | the connection to `home-automation-media` |
| `database.password` | none - `database-password`, required | the password of the user of the services |
| `database.pool.max-size` | `2` | the share of the service in the connections of the managed database |
| `spring.flyway.url` | `flyway-url`, or built from `database.*` | the JDBC URL of the migrations |

The addresses, the fingerprint, the client key and the password of the database never appear in this repository; the
service refuses to start without them (`cholewa.required-properties`).

## Run locally

```
mvn verify
```

needs a running Docker - the repository tests run against a PostgreSQL in Testcontainers; the other tests call a
`MockWebServer` or a mock, never the amplifier, a television or the plug. The `local` Spring profile listens on port `6018` (Actuator `8018`)
and reads the profiles from database-service on `6005`; a local run needs `amplifier-address`,
`television-bedroom-address`, `television-bedroom-fingerprint`, `television-client-key`, `television-sanctum-address`,
`television-sanctum-fingerprint`, `television-sanctum-token`, `treadmill-address`, `amplifier-denon-address` and the `database-*` variables. **A local unlock reaches the real amplifier, a local command the real receiver, and a local run writes the database it is
pointed at**:

```
java -jar target/media-service-0.0.1-SNAPSHOT.jar --spring.profiles.active=home,local
```

In the cluster the service listens on `6200`, Actuator on `8200`.

## Actuator

| Endpoint | Purpose |
|---|---|
| `GET /actuator/health/readiness` | readiness probe |
| `GET /actuator/health/liveness` | liveness probe |
| `GET /actuator/prometheus` | metrics, scraped by Prometheus under the label `app` |
| `GET /actuator/info` | exposed, empty (no build info is generated) |

Logs are JSON (Logstash format) in the cluster and plain text under `local` and `test`; every request carries its
`traceId` (Micrometer Tracing with Brave, no exporter - the trace lives in the logs).
