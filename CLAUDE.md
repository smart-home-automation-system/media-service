# media-service

The audio and video equipment of the house (owner, 2026-11-24): the place for what plays sound and picture. Its first
job, epic HAS-508, is the unlock of the Harman Kardon amplifier, which hangs after every loss of the grid - the
administrator or a member with the permission `amplifier_unlock` presses a button on the media page of the dashboard.
Scaffolded in HAS-514 from `water-service` (the `new-service` skill); the unlock is HAS-515, the route of the gateway
HAS-516, the button HAS-517. Its second job, epic HAS-531, is the televisions: the LG of the bedroom at the treadmill
(read, and from later tasks switched with the treadmill) and the Samsung of sanctum (read, and switched on and off from the dashboard). HAS-533 added the client
of the LG over SSAP, HAS-542 the reader of the Samsung over its REST API - one reading each; HAS-534 the database and the
tracker that reads both every 30 s and stores their state and sessions; HAS-537 the commands of the LG (on through the
wake of amx-service, off and the input over SSAP). HAS-540 reads the Shelly plug of the treadmill every 10 s and keeps
its sessions (when the belt worked, how long, the energy); HAS-538 the television rule on top of it (the LG on with the
treadmill, off after the belt stopped - 5 minutes since HAS-584, 10 before); HAS-578 the power of the Samsung over
Samsung IP Control; HAS-535 the usage reads of the televisions
for their cards on the dashboard (HAS-536); HAS-584 the plug of the treadmill switched off after its television - the
first command the service sends to a Shelly; HAS-579 the power of the Denon AV receiver over its telnet control
protocol (read when asked, switched on and off from the dashboard).

Part of the smart-home-automation-system organization — org-wide conventions, the
repository map and working rules come from the workspace-level context
(`organization-repository/claude/organization.md`). The user writes the code in this
repository themselves; Claude's default role here is analysis, code review and security
review - the owner had Claude scaffold the service (HAS-514), implement the unlock (HAS-515), the client of the LG
(HAS-533), the reader of the Samsung (HAS-542), the state tracking (HAS-534), the commands of the LG (HAS-537), the treadmill (HAS-540), its television rule (HAS-538), the usage reads of the televisions (HAS-535), the plug after
its television (HAS-584), the threshold of the failed readings of the plug (HAS-582), the power of the Samsung (HAS-578) and the power of the Denon (HAS-579), and reviews them in IntelliJ.

## Rules of the owner (2026-11-24, moved here from `working-rules.md` with HAS-515)

- **The state of the amplifier cannot be read - never design a status or a detection.** Its page redirects to the same
  `bl_index.asp` hung or healthy, and only port 80 is open.
- **The unlock is a button only - never automatic** after the grid returns.
- A service of its own (not amx-service) - decided, do not re-ask.
- **Power is never taken from a working belt of the treadmill** (owner, 2026-12-04, HAS-584): "even at its slowest
  speed - this must never happen". The plug is switched off only while the belt certainly stands, and every doubt - a
  failed read, a draw above the standby one - leaves it on. Never loosen one of the three checks of `TreadmillRule`
  (below) and never add a retry of the command.
- **The service blocks nothing by a role or a permission** (owner, 2026-11-27, HAS-517 - a rule of the whole project, in
  `working-rules.md`): who is offered the button is the dashboard's - the administrator on the media page, and a resident
  granted `amplifier_unlock` (the owner gives it to one more member). The service only finds the member who pressed.

## Role in the system

- Is called by: through `api-gateway-service` (`/home/media/**`, from HAS-516) - the dashboard (HAS-517).
- Calls: the amplifier on the LAN over HTTP (`media.amplifier.address`, from the manifest of deployment-tools) and
  `database-service` for the household profiles (`GET /home/household/profiles` over k8s DNS, `internal.service.database`);
  the LG television over SSAP (`wss://<address>:3001/`, `media.televisions[]`, from HAS-533) and the Samsung television
  over HTTP (`GET http://<address>:8001/api/v2/`, from HAS-542) and over Samsung IP Control (`POST https://<address>:1516/`,
  `powerControl`, from HAS-578); `amx-service` for the wake of the LG
  (`POST /home/amx/television/wake` over k8s DNS, `internal.service.amx`, from HAS-537 - amx-service >= 2.9.0 and the
  module `Gateway_SpringBoot_REST_nl3_1_0` on the Television master); the Shelly plug of the treadmill (TREADMILL, Plug S
  Gen3) over its RPC (`Switch.GetStatus`, `media.treadmill.address`, from HAS-540; `Switch.Set` off, from HAS-584); the
  Denon AV receiver over telnet (port 23, `media.amplifiers[]`, from HAS-579 - `deployment-tools/scripts/media/denon-amplifier.md`).
- Uses libraries: `cholewa-commons` 2.0.0 (the error contract, `DomainExceptionProcessor`, `DownstreamErrors`, the
  required properties; Logbook in the reactive chain), `smart-home-sdk` 1.29.0 (`HouseholdProfile`, `RoomName`), `shelly-client` 2.7.0 (`ShellyRpcClient` for the plug of the
  treadmill; its `ShellyGen1Client` and `ShellyMqttDecoder` beans come along unused).
- Database: `home-automation-media` (since HAS-534, owned by `doadmin` - the user of the services was granted
  `USAGE, CREATE` on `public`), pool **2** of the 47 connections of the managed database (`database.pool.max-size`,
  pinned by `MediaServiceApplicationTest`), migrations by Flyway (`spring.flyway.url` from the secret `database`, key
  `flyway-url-media`). Broker: none - no RabbitMQ starter, so no `NotificationPublisher` and nothing of the move of the
  RabbitMQ support in Boot 4.2 applies here.
- Integrates with hardware: the amplifier (GoAhead-Webs, HTTP/1.0, port 80), the LG webOS television of the bedroom
  (SSAP over TLS, port 3001) and the Samsung Tizen television of sanctum (REST, port 8001; IP Control over TLS,
  port 1516) - described in deployment-tools (`scripts/media/`), their addresses, the fingerprints, the client key of
  the LG and the token of the Samsung never in this public repository.

## Build & run

- Build + tests: `mvn verify` - **needs a running Docker** since HAS-534: `TelevisionStateRepositoryTest` runs the SQL of
  the state against a PostgreSQL in Testcontainers (PostgreSQL only - `ON CONFLICT`, a partial unique index). The other
  tests call a `MockWebServer`, never the amplifier or a television (the LG is a `MockWebServer` over TLS with an
  `okhttp-tls` certificate, upgraded to a WebSocket; the reading of the Samsung a plain one, its IP Control a
  `MockWebServer` over TLS).
- Local run: `home,local` Spring profiles, port `6018` (Actuator `8018`); in-cluster port `6200`, Actuator `8200`.
  Needs `amplifier-address`, `television-bedroom-address`, `television-bedroom-fingerprint`, `television-client-key`,
  `television-sanctum-address`, `television-sanctum-fingerprint`, `television-sanctum-token`, `treadmill-address`, `amplifier-denon-address` and `database-password` (all mandatory, no default), the other `database-*` variables
  and database-service on 6005 - **a local unlock reaches the real amplifier, and a local run writes the production
  database**: rehearse a migration on a throwaway PostgreSQL that speaks SSL, never by a local run.
- Spring Boot **4.2.0**, logbook 4.2.0; own libraries on the latest releases, as the org rule asks of every service
  task. The plugins the Boot parent manages carry no version of their own; `tidy-maven-plugin` keeps its property.

## Specifics

- **The unlock** (`POST /amplifier/unlock?source=dashboard&member=`, package `amplifier`) - what is easy to break:
  - **One POST of the firmware form**, `/goform/formPostHandler`, `multipart/form-data`: the file part `appFirmware`
    (`unlock.txt`, `text/plain`, 7 bytes) and the field `appFirmwareFile=Upload` (`AmplifierClient`). **The success is a
    302 to one of two pages**, judged by the path of the Location (it comes absolute, `http://<address>/1000/`, or as a
    path): a path ending with `/bl_bcd_error.asp` ("The file is an invalid BCD file" - verified on the device on
    2026-11-24, answered in 1.2 s) or exactly `/1000/`, the start page (the first real unlock after the outage of
    2026-11-30 - answered in 1.16 s, the amplifier worked again, while 0.3.0 still answered 502). Which of the two the
    amplifier answers is not known in advance; the page is logged at INFO. 202. Any other answer, a redirect elsewhere,
    a 302 without a Location, a socket closed after the connection - `502 AMPLIFIER_REFUSED`; no connection -
    `503 AMPLIFIER_UNAVAILABLE` (nothing was sent); no answer within `media.amplifier.timeout` - `504 AMPLIFIER_TIMEOUT`
    (it may have been taken). Sending the file again is harmless, so a refusal may be pressed again.
  - **Redirects are not followed** - the redirect is the answer (`followRedirect(false)` on the client of the amplifier,
    `WebClientConfig`). That client opens a new connection per unlock (`HttpClient.newConnection()`): the amplifier
    speaks HTTP/1.0 and closes after every answer. Its connect timeout and response timeout are both
    `media.amplifier.timeout` (PT5S, 1 - 30 s, a bare number is seconds - `AmplifierPropertiesTest`).
  - **Sent once, never retried; one at a time** (`AmplifierService`): the guard is a resource of `Mono.using`, taken when
    the call is subscribed and given back on completion, error and cancel - a cancel that came between taking it and
    calling the amplifier kept it for good in the first form (found by `AmplifierServiceTest`). A second unlock meanwhile
    is `409 UNLOCK_IN_PROGRESS`.
  - **The member** (`HouseholdMembers`): a switched-on member of the profiles of database-service, the name compared
    ignoring case and answered as the registry spells it - `400 UNKNOWN_MEMBER`, `503 REGISTRY_UNAVAILABLE` (the profiles
    not read). A trace of who pressed, **never a check of the role or a permission** (owner, 2026-11-27, HAS-517 - 0.3.0
    dropped the `403 NOT_PERMITTED` of 0.2.0): the dashboard offers the button to the administrator and to a member
    granted `amplifier_unlock`. Nothing behind the gateway is authenticated.
    `source` is `dashboard` only.
  - **`HouseholdProfilesClient` is the third copy** of the client of the profiles (appliance-service, gate-service,
    media-service) - three copies stay where they are (the rule of `cholewa-commons`).
  - **The codes are an enum** (`AmplifierError`), the names pinned by `AmplifierErrorTest` - the dashboard words each of
    them (HAS-517); a rename is made together with the dashboard. Every unlock is an INFO line with the member, the
    source and the outcome; a file the amplifier took adds an INFO line with the page of its redirect.
- **The power of the Denon** (HAS-579, `AmplifiersController` -> `AmplifierPowerService` -> `DenonClient`, package
  `amplifier`; the protocol probed in HAS-576) - what is easy to break:
  - **`media.amplifiers[]`** - a list of validated records, not the registry, beside `media.amplifier` of the unlock (the
    Harman Kardon gets no power control - owner, 2026-12-05): `id`, `vendor` (`denon` only), `address` (host, optional
    port, 23 when none; `amplifier-denon-address`, required, never in this repository), `timeout` (2 - 30 s, a bare number
    is seconds; the connect timeout and, once connected, the wait for the answer - so a call may take twice it).
  - **Telnet is a stream, not request and answer**: lines end in CR (`DelimiterBasedFrameDecoder`), every connected client
    gets every change (`MV565`, `SITV`, `ZMON`, the changes another client caused), so the answer is the first line that
    answers what was sent - any power line (`PWON` / `PWSTANDBY`) for a reading, **only the line of the state sent** for a
    command. One short session on a new connection per reading or command.
  - **A command is sent once** (`PWON` / `PWSTANDBY`); a receiver already in that state may not echo it, so `PW?` is asked
    after `QUERY_AFTER` (1 s, below the shortest timeout). **The other state is no answer** - a receiver coming out of
    standby may still answer the query with `PWSTANDBY` before its `PWON` (found by `/code-review`). 202 once the state
    sent came; not reached 503 `AMPLIFIER_UNAVAILABLE` (nothing sent); connected and the state not answered in time 504
    `AMPLIFIER_TIMEOUT` (it may have been carried out); the connection closed before it 502 `AMPLIFIER_REFUSED`; an unknown
    id 404 `UNKNOWN_AMPLIFIER` before the member (`HouseholdMembers`, as the unlock). Every failed command is a WARN - with
    Network Control "Always On" the receiver answers in standby. The codes share `AmplifierError` with the unlock - the
    dashboard words them per button.
  - **`GET /amplifiers`** reads every amplifier when asked (no tracker, nothing stored): `id`, `vendor`, `state` `on` /
    `off` - left out when not known, never off. A read the dashboard polls never WARNs (not reached DEBUG, unanswered INFO).
  - **Network Control of the receiver must stay "Always On"** - with "Off in standby" it leaves the network in standby and
    can be neither read nor switched on.
- **The televisions** (`media.televisions[]`, package `television`, epic HAS-531) - a list of validated records, not the
  device registry: `id`, `vendor` (`lg` or `samsung`), `room` (a television is told apart by its vendor and its room and
  has no name of its own - owner, 2026-11-28), `address` (host, optional port), `fingerprint` (the SHA-256 of the
  self-signed certificate - of SSAP for an `lg`, of IP Control for a `samsung`), for an `lg` also `client-key`, for a
  `samsung` also `token` (HAS-578), `timeout` (1 - 30 s, a bare number is seconds). The addresses, the fingerprints, the
  key and the token are required properties, never defaulted (`television-bedroom-address`,
  `television-bedroom-fingerprint`, `television-client-key` from the secret `media`, `television-sanctum-address`,
  `television-sanctum-fingerprint`, `television-sanctum-token` from the secret `media`). `Television.toString()` leaves
  the client key and the token out - it is logged with every WARN.
  - **`TelevisionReader`** - one reading of a television (`ON` with the input, `OFF`, `FAILED`), never an error; the LG
    implements it (`TelevisionClient`) and the Samsung (`SamsungTelevisionReader`), each reading only the televisions of
    its vendor. **`FAILED` is unknown, never off** - the tracker changes nothing on it.
  - **`SamsungTelevisionReader`** (HAS-542): one `GET /api/v2/` per reading through a client of the injected builder (a
    new connection per reading, the connect timeout the timeout of the reading), no pairing and no command. Its
    `device.PowerState` `on` is `ON` (no input - the Samsung is only read), `standby` is `OFF`. **The Samsung answers in
    standby too** (six hours of `standby` every 5 minutes, HAS-532), so no answer is not standby but a television without
    power or off the network: no connection or no answer within the timeout is `FAILED` at INFO - **unlike the LG, where
    it is `OFF`**. A socket closed after connecting, another status, a body that is not JSON, `{}`, no or an unknown
    `PowerState` is `FAILED` with a WARN. `NoConnection` judges "not reached" by the cause for both readers.
  - **`TelevisionClient`** (LG, SSAP over `ReactorNettyWebSocketClient`): one short session per reading on a new
    connection - TLS trusting exactly the pinned SHA-256 (Netty `FingerprintTrustManagerFactory`), hostname verification
    dropped (`setEndpointIdentificationAlgorithm("")`; the certificate names `LG_TV_...`, not the address); `register`
    with the client key, `getPowerState`, while on `getForegroundAppInfo` (`com.webos.app.hdmi2` is `HDMI_2`, the name
    `switchInput` takes; another application is answered by its id), close. **The upgrade goes without an `Origin`
    header** (`WithoutOrigin`, a Netty handler after the HTTP codec): Netty adds `Origin: https://<address>:3001` by
    itself and reactor-netty has no switch for it, and the LG closes the socket on an http(s) Origin before any answer -
    the first real reading (2026-12-02) failed on it; no Origin, `null` and `file://` are answered. `Active` and `Screen Off` are on; any other
    state (`Active Standby` in the seconds after `turnOff`) is off and the application is not asked.
  - **The outcomes of the LG are kept apart**: no connection (DEBUG) or no answer within the timeout (INFO) is `OFF` - in standby
    the television answers nothing (HAS-532); a refused registration (also the pairing prompt answered to a key the
    television does not know - never waited for), an `error`, `returnValue: false`, a socket closed after connecting, an
    answer that is not the model, a certificate that is not the pinned one or a refused upgrade is `FAILED` with a WARN,
    never `OFF`.
  - **`SsapSession`** matches each answer to its request by the id the television echoes, sends one message after the
    other and does not wait for the socket to close after the last answer (a television that never answers the close
    frame does not hold the reading back). It never logs what it sends - the registration carries the client key.
  - **`LgRegistration`** holds the signed manifest of the open-source clients (`com.lge.test`, aiopylgtv /
    LGWebOSRemote) to the letter - the signature covers its `signed` part, its Cyrillic and Korean names included
    (pinned by `TelevisionClientTest`). The service never pairs: a new key comes from `lg-probe.js` of deployment-tools.
- **The commands** (HAS-537, `TelevisionController` / `TelevisionCommandService`, package `television`):
  `POST /televisions/{id}/power?state=on|off&source=dashboard&member=` and `.../input?input=` (the name the LG gives,
  `[A-Z]{2,8}_\d{1,2}`, `HDMI_2` the treadmill) - 202. The television first (404 `UNKNOWN_TELEVISION`; any but an `lg`
  409 `TELEVISION_COMMAND_NOT_SUPPORTED` for a command its vendor does not take - the input of the Samsung), then the member as for
  the unlock (`HouseholdMembers`, no role or permission), then the command - **sent once, never retried**, an INFO line
  with the member, the source and the outcome. The codes are `TelevisionError`, pinned by `TelevisionErrorTest`; the
  dashboard words each of them.
  - **On is a wake** (`TelevisionWake`): the LG answers nothing in standby and a magic packet from the cluster cannot
    reach it (HAS-532), so `POST /home/amx/television/wake` of amx-service (its own `WebClient`, a new connection per
    call, response timeout 10 s); the Television master broadcasts a burst of 10 packets 1 s apart. 202 says the master
    took the line, nothing of the television; any failure is 502 `WAKE_FAILED`, the status of amx-service in the WARN
    only. **The master wakes one television by its MAC** - a second `lg` in the list is refused at the start.
  - **`WakeWatch`** confirms a wake by the readings of the tracker (in memory): the first `ON` is an INFO with the
    seconds it took, an `OFF` past `WAKE_BOUND` (2 min) a WARN, once; a `FAILED` reading leaves the wait as it is.
  - **Off and the input** go over SSAP (`ssap://system/turnOff`, `ssap://tv/switchInput` with `inputId`), a session of
    their own each. No connection, or no answer before the command was written (the registration), is 503
    `TELEVISION_UNAVAILABLE` at DEBUG - nothing was sent, and an LG in standby takes no off; reached and refused
    (registration, `error`, `returnValue: false`, a socket closed before the answer, the certificate) 502
    `TELEVISION_REFUSED` with a WARN; written and unanswered in time 504 `TELEVISION_TIMEOUT` (it may have been carried
    out). Whether the LG answers `turnOff` before it closes the socket is checked on the device (the DoD of HAS-537).
  - **The power of the Samsung** (HAS-578, `SamsungTelevisionCommands`): Samsung IP Control - one `POST
    https://<address>:1516/` of JSON-RPC 2.0 `powerControl` with `params.AccessToken` (the token of its pairing,
    HAS-577) and `power` `powerOn` / `powerOff`, sent once, never retried; two commands, not a toggle, so no reading is
    asked first, and no wake (the Samsung answers in standby and takes `powerOn` from it). **`Accept: application/json`
    is required** - without it the television answers 400 even with a valid token. **So are the headers named exactly
    `Host` and `Content-Length`** - its server reads header names case-sensitively and answers reactor-netty's `host` or
    `content-length` (or a chunked body) with 400 too: the first real command of 0.12.0 on 2026-12-06 failed on
    `content-length`, the first of 0.12.1 on `host` (probed with a wrong token: the lower-case `user-agent`,
    `traceparent` and `accept-encoding` do not matter). `CapitalisedHeaders`, a Netty handler added to every connection
    in front of the HTTP encoder, renames those two, and a test pins both names on the wire. A client of the injected builder per
    television, a new connection per command, TLS pinned by the fingerprint (`PinnedTls`, shared with the LG; the
    certificate names `Samsung IP Control G2`), the connect and the response timeout both the timeout of the television.
    The answer carried out is `{"result":{"power":"<the command>"}}`, read as text whatever its content type. No connection
    is 503 `TELEVISION_UNAVAILABLE` at DEBUG (a Samsung without power - nothing sent); no answer in time 504
    `TELEVISION_TIMEOUT` with a WARN (it may have been carried out); `{"code":-32700,...}` (HTTP 200 - a wrong or revoked
    token) 502 `TELEVISION_PAIRING_LOST` with a WARN - pair again with `samsung-ip-control.js` of deployment-tools and
    replace the secret (a second pairing may revoke the first); anything else - another status, not JSON, `{}`, a
    JSON-RPC `error`, another `result.power`, a certificate not the pinned one - 502 `TELEVISION_REFUSED` with a WARN. A
    socket the television closes before its answer is a 502 where the close reaches the client; a TLS socket closed by
    the fake television of the test on Linux was never seen before the response timeout and was a 504 - so no test pins
    it (removed after the CI of the first push of HAS-578). **The token is never logged**:
    `logbook.obfuscate.json-body-fields: [AccessToken]` masks it in the Logbook bodies (pinned by `MediaServiceApplicationTest`), and no log line or error carries the request. The input
    stays 409 - IP Control has no input switch, and an application could not be launched over it (HAS-577).
- **The state tracking** (package `tracking`, HAS-534, `V1`):
  - **`TelevisionTracker`** - every 30 s (`initialDelay` 10 s) inside `ScheduledPass.bounded` with a limit of 25 s, "now"
    read when a reading came; every television of `media.televisions[]` read through the reader of its vendor, all at
    once, each with its own `onErrorResume` - one that hangs until its timeout never holds the other. **A timeout of a
    television must be below the limit of 25 s** (refused at the start, like a television without a reader or two
    readers of one vendor): an LG in standby is read off only once its timeout ran out, so a longer one would be cut
    every pass. **A `FAILED` reading changes nothing**, not even `last_checked_at`. A failed write is a WARN at the first
    failure of a television, an INFO when its writes work again. Session starts and ends are INFO lines.
  - **The database is the state** - nothing in memory, so a restart within the gap continues the open session.
    `television_state`: one row a television (by its `id` in the list), `powered` and `changed_at` moved only on a
    change, `last_checked_at` with every reading that answered. `television_session`: `started_at`, `last_seen_at`,
    `ended_at` (`NULL` while it lasts; a partial unique index keeps one open session a television).
  - **`TelevisionSessions`** decides, without a database: on starts a session or moves `last_seen_at`; off ends it at
    that reading; **a gap of more than 5 minutes** since `last_seen_at` ends the open session at its `last_seen_at` (and a
    television still on starts a new one).
  - What a reader of the sessions (HAS-535) has to know: **an open session whose `last_seen_at` is older than the gap is
    not known to go on** - a Samsung without power reads `FAILED` and its session stays open until it answers again;
    end it at `last_seen_at`. **One LG reading that timed out ends a session** (no connection is off) - a Wi-Fi hiccup
    splits it in two. The times are the local time of the house (`LocalDateTime`, the project convention), so a session
    across the change of the clocks is split (spring) or has times out of order (autumn) - no `CHECK` on their order.
  - `SchedulingConfig` under `@Profile("!test")`, Flyway off in `test`: a context test never reads a television nor
    writes a database.
- **The usage reads of the televisions** (HAS-535, `TelevisionUsageController` -> `TelevisionUsageService` ->
  `TelevisionUsageRepository`, package `tracking`; the commands stay in `TelevisionController`, same prefix):
  - `GET /televisions` - every television of the list in its order: `id`, `vendor` (`lg` / `samsung`), `room`, `state`
    (`on` / `off`), `since`, `checkedAt`, `input`, `todaySeconds`. **Missing is never off**: `state`, `since` and `input`
    are left out before the first reading that answered and while `last_checked_at` is older than `TelevisionSessions.GAP`
    (5 min); `checkedAt` only before the first. **`since` while on is the start of the open session** (joined in the
    state read), not `changed_at`: a gap ends a session and starts a new one without a change of `powered` (found by
    `/code-review`). `input` comes from `TelevisionInputs` - the tracker hands it every reading (an off reading, or on
    without an input, forgets it; `FAILED` changes nothing); in memory only, the one part of a reading not stored.
  - `GET /televisions/{id}/sessions?from=&to=` and `/days?from=&to=` - 404 `UNKNOWN_TELEVISION` first, then the period
    (`UsagePeriod`, now in package `usage`, shared with the treadmill: 400 `INVALID_PERIOD` of `UsageError`, pinned by
    `UsageErrorTest` - moved out of `TreadmillError` in HAS-535, the code answered unchanged). The sessions with time in
    the period (one that crossed into it included), `seconds` the whole session; `endedAt` left out while it lasts, an
    open session not seen for longer than the gap answered as ended at its last sight. **The days split a session at
    midnight** (unlike the treadmill), every day of the period, `sessions` the ones with time that day.
  - **The time is computed in SQL** (Jira): a session that has not ended counts up to `last_seen_at`; the lengths are
    taken `AT TIME ZONE` the zone of the clock bean (`Europe/Warsaw` of the image), so the hour skipped in spring is not
    counted, and a session out of order in autumn counts 0 (`GREATEST(0, ...)`) and is not counted on its day. The day
    parts go through a CTE joined `LEFT` to the days - `LEAST` / `GREATEST` skip a `NULL`, so an empty day computed on
    the bare `LEFT JOIN` read 86 400 s (found by `TelevisionUsageRepositoryTest`). PostgreSQL only - the test runs on
    Testcontainers.
  - The statements of a read run one after the other (`concatMap`, `zipWhen`) - the pool of 2 is shared.
- **The treadmill** (package `treadmill`, HAS-540, `V2`):
  - **`TreadmillTracker`** reads the plug every 10 s (`initialDelay` 5 s) inside `ScheduledPass.bounded` with a limit of
    8 s; a whole Shelly call (`shelly.client.connect-timeout` 2 s + `response-timeout` 4 s) must be below it - refused at
    the start. "Now" is read when the answer came. A reading without `apower` or `aenergy.total` is a failed one.
    **A failed reading is a WARN only once `media.treadmill.failures-before-warn` (3, at least 1 - pinned by
    `MediaServiceApplicationTest`) readings in a row failed** (HAS-582: about 10 single readings a night failed and the
    next answered, each a WARN); a failure below it is DEBUG, above it nothing; the INFO "answers again" only after that
    WARN. The count is in memory (`AtomicInteger`, the passes never overlap) and starts again at every answer.
  - **`TreadmillPlug`** keeps the latest reading in memory (`PlugReading.Answered` - output, draw, energy counter,
    working - or `PlugReading.Failed`), empty after a start until the first reading: **the bean the television rule of
    HAS-538 follows**, never a second read of the plug - but the one of the rule right before it switches the plug off
    (HAS-584). A failed reading is kept there too and changes nothing else. It also keeps `lastWorkingAt()`, the last
    reading of the tracker that saw the belt work (in memory, empty after a start).
  - **`TreadmillSessions`** decides without a database: the belt works (relay on and `apower` >=
    `media.treadmill.working-power`, 20 W) - a session starts, or its last sight moves and the steps of `aenergy.total`
    are added (a counter that went back adds nothing); the belt stopped or the plug off writes nothing; the first
    reading more than `media.treadmill.pause` (3 min) after the last sight ends the session **at its last sight** - a long
    pause and a gap in the readings alike (owner, 2026-12-03, the thresholds of HAS-532). So `ended_at` is always the last
    reading that saw the belt work, and the trailing standby is not in `energy_wh`.
  - `treadmill_session`: a row inserted only when a session starts, one open session (a partial unique index on a
    constant). A failed write is a WARN at the first failure, an INFO when the writes work again (not the threshold of
    the readings - HAS-582 left it as it was).
  - **The reads** (`TreadmillController` -> `TreadmillService`): `GET /treadmill` (`powered`, `working`, `power`,
    `readAt` only while the latest reading answered; `since` - the start of the session in progress; `todaySeconds`),
    `GET /treadmill/sessions?from=&to=` and `GET /treadmill/days?from=&to=` (dates of the house, both included, at most 92
    days - 400 `INVALID_PERIOD` of `UsageError` since HAS-535; every day of the period, an empty one
    too). **A session belongs to the day it started on.** An open session not seen for longer than the pause is read as
    ended at its last sight (the plug stopped answering - the tracker ends it at its next answer). `rule` (HAS-538) is
    the television rule and its switch.
- **The television rule** (HAS-538, `V3`, owner 2026-11-28 / 2026-12-03) - the LG of `media.treadmill.television` (an
  `lg` of the list, never the Samsung - refused at the start) follows the plug of the treadmill:
  - **`TreadmillRule`** - a pass every 15 s (`initialDelay` 8 s) inside `ScheduledPass.bounded` with a limit of 12 s
    (the timeout of the television must be below it - refused at the start); it takes the latest reading of
    `TreadmillPlug` (no read of its own but the one right before the plug is switched off) and the state from the
    database. **A failed reading, or none, holds the
    rule** - judged by the time of the reading, never the clock, so a plug that stops answering keeps the television on.
  - **`RuleDecision`** decides without a database: the switch-on of the plug (`last_output` false, then true - a first
    reading after a start of the pod is no switch-on) wakes the television through amx-service (`TelevisionWake`, told
    to `WakeWatch`); the next passes send `media.treadmill.input` (`HDMI_2`) until the television takes it, at most
    `INPUT_BOUND` (2 min) after the switch-on - then a WARN and `input failed`; the television is switched off once the
    belt has not worked (`working` of the reading) for `media.treadmill.off-after` (PT5M since HAS-584, the default of
    the jar - the manifest does not set it) without a break, **counted from
    the switch-on too**; switching the plug off is no trigger of its own. The plug switched on again starts the rule
    again. **A television already on is switched and switched off like a woken one; one switched on by hand without a
    switch-on of the plug is never touched** (owner, 2026-12-03). An off not reached (503) is "off already".
  - **One command a pass; a wake and an off are sent once**: their state is stored before the command, so neither a pass
    cut while it waits nor a failing write repeats them; only the input is stored after its outcome and sent again.
  - **The plug after its television** (HAS-584, `V4`, owner 2026-12-04): an off carried out - or "off already" - leads to
    the phase `switching plug off`, and the next pass (about 15 s later, no second timer) ends the rule and switches the
    relay off (`ShellyRpcClient.switchSet`, the switch `TreadmillTracker.SWITCH_ID`), also when the belt never started.
    **An off the television refused or did not answer in time (502 / 504) ends the rule with the plug left on** - a WARN.
    The off of the television is stored as the end of the rule first and as "the plug is next" only once it was carried
    out, so a pass cut in between never leads to the plug. With the switch off, or for a plug whose switch-on the rule
    did not follow, nothing is touched.
  - **The three checks before `Switch.Set`** (the owner's rule above): (1) `RuleDecision` - the latest reading of
    `TreadmillPlug` shows the relay on, not working and a draw below `media.treadmill.standby-power` (8 W; standby is
    3.8 - 4.6 W, a belt that starts or stops draws 12 - 55 W for 4 - 9 s, the slowest speed 34 - 47 W - HAS-532), else
    `KEEP_PLUG_ON`; (2) `TreadmillPlug.lastWorkingAt()` - no reading of the tracker saw the belt work within `off-after`
    (the tracker reads every 10 s, the rule passes every 15 s, so a pass does not meet every reading); (3) a read of the
    rule's own right before the command (`Switch.GetStatus`, cut after `PLUG_READ_LIMIT` 4 s) shows the relay on and a
    draw below `standby-power`. A failed, late or incomplete read sends nothing. The command is sent once; a plug that
    did not take it is a WARN and stays as it is. **A plug that took it is stored with `last_output` false** after the
    command, so switching it on again right away is a switch-on like any other; a reading that came within a whole
    Shelly call of the switch-off may have been taken before it and holds the rule (`plugSwitchedOffAt`, in memory -
    found by `/code-review`). Refused at the start: `standby-power` not below `working-power`, and
    `PLUG_READ_LIMIT` plus a whole Shelly call not below the limit of the pass.
  - What follows from "a failed reading holds the rule": a plug that stops answering in `switching plug off` keeps that
    phase until it answers again, and is judged then by the same three checks. `lastWorkingAt()` of `TreadmillPlug` is
    in memory - after a start of the pod the stored last sight of the rule decides alone. A rollback below 0.11.0 while
    the row holds `switching_plug_off` (15 s at a time) would not read the phase - set the row to `idle` first.
  - `treadmill_rule`: one row (`id` 1, inserted by V3) - `automation` (the switch, on by default), `last_output`,
    `phase` (`idle`, `waking`, `switching_input`, `following`, `input_failed`, `switching_plug_off` - V4 replaced the
    CHECK of the phase; answered as `idle`, `waking`, `switching input`, `following`, `input failed`,
    `switching plug off`), `started_at`, `last_working_at` (both `NULL` while idle - CHECKs).
    The pass never writes the switch and keeps its phase only while the switch is on (`CASE WHEN automation`), so a rule
    switched off between the read and the write of a pass stays ended. **A new phase is a new text in the dashboard**
    (`treadmill-rule-views.ts`; an unknown one is printed as it came).
  - `GET /treadmill` answers `rule` (`automation`, `phase`, `since` while the rule is in progress, `offAt` while a
    television follows - left out in `switching plug off`);
    `PUT /treadmill/automation` `{"enabled": true|false}` - 400 `INVALID_AUTOMATION` without it; switched off, a rule in
    progress ends and the television and the plug are left as they are; switched on, nothing starts before the next
    switch-on of the plug. Answers the rule. Both an INFO line.
- **Recreate, never rolled** (since HAS-534): the trackers and the rule write the database, so two pods would race on
  the open session and switch the television twice. The guard of one unlock lives in the pod.
- **`MediaServiceApplicationTest` pins the cluster ports, the probe groups and the exposure** - a 404 on the readiness
  path crash-loops the pod - the required address of the amplifier, the required password of the database, the pool of
  2, nothing scheduled under `test` and the full sampling of the traces.
- **Surefire activates the `test` profile for every class** (`spring.profiles.active` in the pom); the `includes`
  match only `**/*Test.java` and `**/*IT.java` - a class named `...Tests` silently stops running.
