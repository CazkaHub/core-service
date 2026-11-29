# CAZKA — Core Service Actual Implementation (v1.0)

## 1. Service Identity & Runtime Baseline
- **Service Name**: `core-service`
- **Root Package**: `com.cazka.core`
- **Default Port**: `8086` (configured in `Infrastructure/config/core-service.yml`)
- **Stack**: Java 25 (`-Dmaven.compiler.release=23` locally on JDK 23), Spring Boot `4.1.1`, Spring Cloud `2025.1.5`, Spring WebMVC + Spring Security (stateless RS256 JWT via Nimbus JOSE + JWT), Spotless Google Java Format AOSP (`3.11.0`).
- **Database**: **Stateless — ZERO owned PostgreSQL tables, NO JPA/Hibernate/DataSource dependency.** All domain state mutations go strictly through provider internal HTTP contracts.
- **Config Server Profiles**: `jwt`, `observability` (YAML list in `src/main/resources/application.yml`, importing `configserver:${CAZKA_CONFIG_SERVER_URI:http://localhost:8888}`).
- **Logging**: Dual-mode `logback-spring.xml` — plain text console for local (`!prod & !aws`) and JSON `LogstashEncoder` for deploy (`prod,aws`), with `X-Request-Id` MDC correlation (`RequestCorrelationConfiguration`) and `SensitiveDataMasker` for `cardUidHash` & `idempotencyKey`.

## 2. Implemented Public & Internal APIs

### Public REST APIs (JWT RS256: `OWNER` or `OPERATOR`)
| ID | Method & Path | Description | Response / Error Codes |
| :--- | :--- | :--- | :--- |
| `API-CORE-01` | `POST /api/v1/lockers/{lockerId}/manual-unlock` | Validates `reason` (>= 10 chars), resolves active device via `GET /internal/v1/lockers/{lockerId}/active-device`, optionally force-closes any active session via `session-service` (`FORCE_CLOSED_ADMIN`, Rp0 fee waiver, zero card charge), publishes MQTT-04 `ADMIN_UNLOCK` + MQTT-05 display, and logs structured audit record. | `200 MANUAL_UNLOCK_SENT`, `400 ERR_REASON_REQUIRED`, `401 ERR_UNAUTHORIZED`, `403 ERR_FORBIDDEN_ROLE`, `422 ERR_NO_ACTIVE_DEVICE`, `503 ERR_MQTT_PUBLISH_FAILED` |
| `API-CORE-02` | `PATCH /api/v1/lockers/{lockerId}/service-status` | Validates `ACTIVE` / `OUT_OF_SERVICE`. For `OUT_OF_SERVICE`, checks `INT-SES-01` and rejects with `409 ERR_LOCKER_CURRENTLY_OCCUPIED` if an active session exists. Persists status via `device-registry-service` (`PATCH /internal/v1/lockers/{lockerId}/service-status`) and publishes MQTT-04 `SET_OUT_OF_SERVICE` / `SET_ACTIVE` + MQTT-05 display. | `200 LOCKER_STATUS_CHANGED`, `400 ERR_VALIDATION`, `401 ERR_UNAUTHORIZED`, `403 ERR_FORBIDDEN_ROLE`, `404 ERR_LOCKER_NOT_FOUND`, `409 ERR_LOCKER_CURRENTLY_OCCUPIED` |

### Internal IoT Bridge APIs (`/internal/v1/iot/**`)
| Endpoint | Method & Path | Description |
| :--- | :--- | :--- |
| Tap Event Intake (MQTT-01) | `POST /internal/v1/iot/tap` | Idempotent Tap In / Tap Out orchestration across `device-registry-service`, `session-service`, `billing-service`, `card-service`, `analytics-service`, and MQTT-04/05. |
| Hardware State Intake (MQTT-02) | `POST /internal/v1/iot/hardware-state` | Validates device via `INT-REG-01` (rejecting unknown/`REVOKED`) and forwards physical door/lock/relay/initial-meter state to `session-service`. |
| Telemetry Intake (MQTT-03) | `POST /internal/v1/iot/telemetry` | Forwards periodic/baseline/final electrical telemetry to `telemetry-service` (`POST /internal/v1/telemetry/ingest`). |

## 3. Outbound Integrations (Zero Direct DB Access)
- `RegistryClientAdapter` (`device-registry-service`): `GET /internal/v1/devices/{deviceId}/context`, `GET /internal/v1/lockers/{lockerId}/active-device`, `PATCH /internal/v1/lockers/{lockerId}/service-status`.
- `SessionClientAdapter` (`session-service`): `GET /internal/v1/sessions/check-context`, `POST /internal/v1/sessions/start`, `POST /internal/v1/sessions/{sessionId}/complete`, `POST /internal/v1/sessions/{sessionId}/force-close`, `POST /internal/v1/locker-states/hardware-event`, `POST /internal/v1/tap-events`.
- `BillingClientAdapter` (`billing-service`): `GET /internal/v1/tariffs/active`, `POST /internal/v1/billing/calculate`.
- `CardClientAdapter` (`card-service`): `POST /internal/v1/cards/verify-for-tapin`, `POST /internal/v1/cards/charge` (handles `200`, `409` idempotent replay, and `422` insufficient balance).
- `TelemetryClientAdapter` (`telemetry-service`): `POST /internal/v1/telemetry/ingest`.
- `AnalyticsClientAdapter` (`analytics-service`): best-effort `POST /internal/v1/analytics/ingest-completed-session`.
- `StubDeviceMessagingAdapter` (`DeviceMessagingPort`): logs structured MQTT-04 (`chargelocker/v1/down/{deviceId}/command`) & MQTT-05 (`chargelocker/v1/down/{deviceId}/display`) publications cleanly without assuming actuator success.

## 4. Verification Summary
- **Maven & Spotless**: `mvnw.cmd -f core-service\pom.xml spotless:apply clean verify "-Dmaven.compiler.release=23"` -> **BUILD SUCCESS** (6/6 tests PASS, all files Spotless-clean).
- **Device Registry Update**: `mvnw.cmd -f device-registry-service\pom.xml spotless:apply package "-Dmaven.compiler.release=23"` -> **BUILD SUCCESS** (5/5 tests PASS, 1 Testcontainers skipped).
- **Hygiene Scan**: 0 hits for `System.out`, `public record `, `FULL_BATTERY`, `NO_LOAD`, `TOPUP`, `minCurrentThreshold`, `isBelowThreshold`.
