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
off, or failed); nothing calls the readings yet - the state tracking and the commands come with the next tasks of the
epic.

- No database and no broker - the service is stateless.
- Base path `/home/media`, routed by `api-gateway-service` (from HAS-516); the button is on the media page of the
  dashboard (HAS-517).
- Spring Boot 4.2.0, Java 21; `cholewa-commons` 2.0.0 (the error contract), `smart-home-sdk` 1.29.0 (the household
  profiles, the rooms).

## API

| Method | Path | Answer |
|---|---|---|
| `POST` | `/home/media/amplifier/unlock?source=dashboard&member=<name>` | `202` once the amplifier took the file |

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

## The Samsung television

One `GET http://<address>:8001/api/v2/` per reading (HAS-542), no pairing and no command - the Samsung is only read.
It answers in standby too, so a television that does not answer at all has no power or is off the network - unknown,
never off.

| Reading | When |
|---|---|
| `ON` | `device.PowerState` is `on` |
| `OFF` | `device.PowerState` is `standby` |
| `FAILED` (INFO) | no connection, or no answer within the timeout |
| `FAILED` (WARN) | a socket closed after connecting, another status, a body that is not JSON, no or another `PowerState` |

## Configuration

| Property | Default | Meaning |
|---|---|---|
| `media.amplifier.address` | none - `amplifier-address`, required | the host of the amplifier on the LAN, from the manifest |
| `media.amplifier.timeout` | `PT5S` | the wait for the connection and for the answer (a bare number is seconds, 1 - 30 s) |
| `media.televisions[]` | the LG of the bedroom, the Samsung of sanctum | the televisions: `id`, `vendor` (`lg`, `samsung`), `room`, `address`, `fingerprint` and `client-key` (an LG only), `timeout` |
| `media.televisions[0].address` | none - `television-bedroom-address`, required | the host of the LG on the LAN (optional port, 3001 when none) |
| `media.televisions[0].fingerprint` | none - `television-bedroom-fingerprint`, required | the SHA-256 of its certificate (hex, colons allowed) |
| `media.televisions[0].client-key` | none - `television-client-key`, required | the key of its pairing, from the secret `media` - never logged |
| `media.televisions[0].timeout` | `PT5S` | one reading, the connection included (a bare number is seconds, 1 - 30 s) |
| `media.televisions[1].address` | none - `television-sanctum-address`, required | the host of the Samsung on the LAN (optional port, 8001 when none) |
| `media.televisions[1].timeout` | `PT5S` | one reading, the connection included |
| `internal.service.database` | `http://database-service:6200` | database-service, for the household profiles |

The addresses, the fingerprint and the client key never appear in this repository; the service refuses to start without
them (`cholewa.required-properties`).

## Run locally

```
mvn verify
```

needs no Docker - the tests call a `MockWebServer`, never the amplifier or a television. The `local` Spring profile listens on port
`6018` (Actuator `8018`) and reads the profiles from database-service on `6005`; a local run needs `amplifier-address`,
`television-bedroom-address`, `television-bedroom-fingerprint`, `television-client-key` and `television-sanctum-address`, and **a local unlock reaches the real amplifier**:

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
